package com.signatory.contract;

import com.signatory.audit.AuditLogService;
import com.signatory.common.BusinessException;
import com.signatory.common.CursorUtils;
import com.signatory.common.ForbiddenException;
import com.signatory.common.PageResponse;
import com.signatory.common.ResourceNotFoundException;
import com.signatory.common.WorkspaceCacheService;
import com.signatory.counterparty.Counterparty;
import com.signatory.counterparty.CounterpartyRepository;
import com.signatory.integration.AutomationWebhookService;
import com.signatory.security.SecurityUtils;
import com.signatory.security.UserPrincipal;
import com.signatory.storage.FileStorageService;
import com.signatory.workspace.UserAccount;
import com.signatory.workspace.UserAccountRepository;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.core.io.Resource;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;

@Service
public class ContractService {

    private static final Set<String> TYPES = Set.of(
            "MSA", "NDA", "SLA", "SOW", "VENDOR_AGREEMENT", "EMPLOYMENT", "LEASE", "PARTNERSHIP", "OTHER"
    );
    private static final Set<String> STATUSES = Set.of(
            "DRAFT", "PENDING_APPROVAL", "APPROVED", "ACTIVE", "EXPIRING_SOON", "EXPIRED", "TERMINATED", "ARCHIVED"
    );
    private static final Set<String> RENEWAL_TYPES = Set.of("AUTO_RENEW", "MANUAL", "EVERGREEN", "NONE");

    private static final Map<String, String> SORT_COLUMN_MAP = Map.of(
            "updatedAt", "updated_at",
            "title", "title",
            "contractValue", "contract_value",
            "expiryDate", "expiry_date",
            "signedDate", "signed_date",
            "renewalDate", "renewal_date"
    );

    private final ContractRepository contractRepository;
    private final ContractVersionRepository versionRepository;
    private final CounterpartyRepository counterpartyRepository;
    private final UserAccountRepository userRepository;
    private final FileStorageService storageService;
    private final AuditLogService auditLogService;
    private final WorkspaceCacheService cacheService;
    private final AutomationWebhookService webhookService;

    public ContractService(
            ContractRepository contractRepository,
            ContractVersionRepository versionRepository,
            CounterpartyRepository counterpartyRepository,
            UserAccountRepository userRepository,
            FileStorageService storageService,
            AuditLogService auditLogService,
            WorkspaceCacheService cacheService,
            AutomationWebhookService webhookService
    ) {
        this.contractRepository = contractRepository;
        this.versionRepository = versionRepository;
        this.counterpartyRepository = counterpartyRepository;
        this.userRepository = userRepository;
        this.storageService = storageService;
        this.auditLogService = auditLogService;
        this.cacheService = cacheService;
        this.webhookService = webhookService;
    }

    @Transactional(readOnly = true)
    public ContractListBundle list(
            String status,
            String contractType,
            UUID counterpartyId,
            UUID ownerId,
            boolean includeArchived,
            boolean missingData,
            String query,
            String sortBy,
            String sortDir,
            int page,
            int size
    ) {
        return list(status, contractType, counterpartyId, ownerId, includeArchived, missingData, null, query, sortBy, sortDir, page, size);
    }

    @Transactional(readOnly = true)
    public ContractListBundle list(
            String status,
            String contractType,
            UUID counterpartyId,
            UUID ownerId,
            boolean includeArchived,
            boolean missingData,
            String tag,
            String query,
            String sortBy,
            String sortDir,
            int page,
            int size
    ) {
        return list(status, contractType, counterpartyId, ownerId, includeArchived, missingData, tag, query, sortBy, sortDir, null, page, size);
    }

    @Transactional(readOnly = true)
    public ContractListBundle list(
            String status,
            String contractType,
            UUID counterpartyId,
            UUID ownerId,
            boolean includeArchived,
            boolean missingData,
            String tag,
            String query,
            String sortBy,
            String sortDir,
            String cursor,
            int page,
            int size
    ) {
        UUID companyId = SecurityUtils.currentCompanyId();
        int safeSize = Math.min(Math.max(size, 1), 100);
        String st = blankToNull(status);
        String ct = blankToNull(contractType);
        String tg = blankToNull(tag);
        String q = blankToNull(query);
        boolean incArch = includeArchived || "ARCHIVED".equals(st);

        PageResponse<ContractSummaryDto> pageResponse;
        boolean useCursorMode = (cursor != null && !cursor.isBlank())
                || (page == 0 && "updatedAt".equals(sortBy) && "desc".equalsIgnoreCase(sortDir));

        if (useCursorMode) {
            CursorUtils.CursorPoint cp = CursorUtils.decode(cursor);
            List<ContractSummaryDto> fetched = contractRepository.searchContractsCursor(
                    companyId, incArch, st, ct, counterpartyId, ownerId, missingData, tg, q,
                    cp != null ? cp.timestamp() : null,
                    cp != null ? cp.id() : null,
                    safeSize + 1
            ).stream().map(ContractSummaryDto::from).toList();

            boolean hasNext = fetched.size() > safeSize;
            List<ContractSummaryDto> trimmed = hasNext ? fetched.subList(0, safeSize) : fetched;
            String nextCursor = hasNext && !trimmed.isEmpty()
                    ? CursorUtils.encode(trimmed.get(trimmed.size() - 1).updatedAt(), trimmed.get(trimmed.size() - 1).id())
                    : null;
            long totalElements = contractRepository.countFilteredContracts(
                    companyId, incArch, st, ct, counterpartyId, ownerId, missingData, tg, q
            );
            pageResponse = PageResponse.cursor(trimmed, page, safeSize, totalElements, hasNext, cp != null, nextCursor);
        } else {
            String sortColumn = SORT_COLUMN_MAP.getOrDefault(sortBy, "updated_at");
            Sort.Direction direction = "asc".equalsIgnoreCase(sortDir) ? Sort.Direction.ASC : Sort.Direction.DESC;
            var pageable = PageRequest.of(Math.max(page, 0), safeSize, Sort.by(direction, sortColumn));
            var pageData = contractRepository.searchContracts(
                    companyId, incArch, st, ct, counterpartyId, ownerId, missingData, tg, q, pageable
            ).map(ContractSummaryDto::from);
            pageResponse = PageResponse.from(pageData);
        }

        var stats = contractRepository.getRegisterStats(companyId);
        return new ContractListBundle(
                new RegisterStatsDto(
                        stats.getTotalActivePortfolio(),
                        stats.getActiveCount(),
                        stats.getPendingApprovalCount(),
                        stats.getExpiringSoonCount(),
                        stats.getExpiredCount(),
                        stats.getDraftCount(),
                        stats.getArchivedCount(),
                        stats.getMissingDataCount(),
                        stats.getLivePortfolioValue()
                ),
                pageResponse
        );
    }

    @Transactional(readOnly = true)
    @Cacheable(
            cacheNames = "contractDetails",
            key = "T(com.signatory.security.SecurityUtils).currentCompanyId().toString() + ':contract:' + #id.toString()"
    )
    public ContractDetailDto get(UUID id) {
        UUID companyId = SecurityUtils.currentCompanyId();
        Contract c = contractRepository.findByIdAndCompanyId(id, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Contract not found."));

        Counterparty counterparty = c.getCounterpartyId() != null
                ? counterpartyRepository.findByIdAndCompanyId(c.getCounterpartyId(), companyId).orElse(null)
                : null;
        UserAccount owner = userRepository.findByIdAndCompanyId(c.getOwnerId(), companyId).orElse(null);

        List<VersionDto> versions = versionRepository.findSummariesByContract(companyId, c.getId())
                .stream()
                .map(VersionDto::from)
                .toList();

        return new ContractDetailDto(
                c.getId(),
                c.getContractNumber(),
                c.getTitle(),
                c.getCounterpartyId(),
                counterparty != null ? counterparty.getName() : "Unassigned",
                c.getOwnerId(),
                owner != null ? owner.getFullName() : "Unknown",
                c.getContractType(),
                c.getStatus(),
                c.getContractValue(),
                c.getCurrency(),
                c.getEffectiveDate(),
                c.getExpiryDate(),
                c.getSignedDate(),
                c.getRenewalType(),
                c.getRenewalDate(),
                c.getNoticePeriodDays(),
                c.getAutoRenewalTermMonths(),
                c.getDepartment(),
                c.getSummary(),
                c.getCurrentVersionId(),
                c.getCurrentVersionNumber(),
                c.getVersion(),
                c.getTags(),
                c.getRiskScore(),
                c.getRiskLevel(),
                c.getArchivedAt(),
                c.getCreatedAt(),
                c.getUpdatedAt(),
                versions
        );
    }

    @Transactional
    public ContractDetailDto create(ContractUpsertRequest req, MultipartFile initialFile) {
        SecurityUtils.requireAnyRole("ADMIN", "LEGAL_MANAGER", "EMPLOYEE");
        UserPrincipal current = SecurityUtils.currentUser();
        UUID companyId = current.companyId();

        validateContractRequest(req);

        String contractNumber = req.contractNumber() != null && !req.contractNumber().isBlank()
                ? req.contractNumber().trim().toUpperCase()
                : generateContractNumber();

        if (contractRepository.existsByCompanyIdAndContractNumberIgnoreCase(companyId, contractNumber)) {
            throw new BusinessException("Contract number already exists in your workspace.", HttpStatus.CONFLICT);
        }

        UUID ownerId = req.ownerId() != null ? req.ownerId() : current.userId();
        validateCompanyOwner(companyId, ownerId);
        validateCompanyCounterparty(companyId, req.counterpartyId());

        Contract contract = new Contract();
        contract.setCompanyId(companyId);
        contract.setContractNumber(contractNumber);
        contract.setCreatedBy(current.userId());
        applyFields(contract, req, ownerId);
        contract = contractRepository.save(contract);

        if (initialFile != null && !initialFile.isEmpty()) {
            attachNewVersion(contract, initialFile, "Initial contract document", current.userId());
        }

        auditLogService.recordCurrent("CONTRACT_CREATED", "CONTRACT", contract.getId(),
                contract.getContractNumber() + " — " + contract.getTitle(),
                Map.of("status", contract.getStatus(), "value", contract.getContractValue()));
        cacheService.evictCompany(companyId);
        webhookService.emitEvent(companyId, "contract.created", Map.of(
                "contractId", contract.getId().toString(),
                "contractNumber", contract.getContractNumber(),
                "title", contract.getTitle(),
                "status", contract.getStatus(),
                "value", contract.getContractValue()
        ));

        return get(contract.getId());
    }

    @Transactional
    public ContractDetailDto update(UUID id, ContractUpsertRequest req) {
        SecurityUtils.requireAnyRole("ADMIN", "LEGAL_MANAGER", "EMPLOYEE");
        UserPrincipal current = SecurityUtils.currentUser();
        UUID companyId = current.companyId();

        Contract contract = contractRepository.findByIdAndCompanyId(id, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Contract not found."));

        if ("EMPLOYEE".equals(current.role()) && !contract.getOwnerId().equals(current.userId()) && !contract.getCreatedBy().equals(current.userId())) {
            throw new ForbiddenException("Employees can only edit contracts they own or created.");
        }
        if (req.version() != null && !Objects.equals(req.version(), contract.getVersion())) {
            throw new BusinessException("This contract was updated by another user. Please reload and try again.", HttpStatus.CONFLICT);
        }

        validateContractRequest(req);
        UUID ownerId = req.ownerId() != null ? req.ownerId() : contract.getOwnerId();
        validateCompanyOwner(companyId, ownerId);
        validateCompanyCounterparty(companyId, req.counterpartyId());

        applyFields(contract, req, ownerId);
        contractRepository.save(contract);

        auditLogService.recordCurrent("CONTRACT_UPDATED", "CONTRACT", contract.getId(),
                contract.getContractNumber() + " — " + contract.getTitle(),
                Map.of("status", contract.getStatus(), "value", contract.getContractValue()));
        cacheService.evictCompany(companyId);

        return get(contract.getId());
    }

    @Transactional
    public VersionDto uploadNewVersion(UUID contractId, MultipartFile file, String changeSummary) {
        SecurityUtils.requireAnyRole("ADMIN", "LEGAL_MANAGER", "EMPLOYEE");
        UserPrincipal current = SecurityUtils.currentUser();
        Contract contract = contractRepository.findByIdAndCompanyId(contractId, current.companyId())
                .orElseThrow(() -> new ResourceNotFoundException("Contract not found."));

        if ("EMPLOYEE".equals(current.role()) && !contract.getOwnerId().equals(current.userId()) && !contract.getCreatedBy().equals(current.userId())) {
            throw new ForbiddenException("Employees can only upload versions for contracts they own or created.");
        }

        ContractVersion version = attachNewVersion(contract, file, changeSummary, current.userId());
        auditLogService.recordCurrent("CONTRACT_VERSION_UPLOADED", "CONTRACT", contract.getId(),
                contract.getContractNumber() + " v" + version.getVersionNumber(),
                Map.of("versionNumber", version.getVersionNumber(), "fileName", version.getFileName()));
        cacheService.evictCompany(current.companyId());

        UserAccount uploader = userRepository.findById(current.userId()).orElse(null);
        return new VersionDto(
                version.getId(),
                version.getContractId(),
                version.getVersionNumber(),
                version.getFileName(),
                version.getMimeType(),
                version.getFileSizeBytes(),
                version.getFileChecksumSha256(),
                version.getChangeSummary(),
                version.getUploadedBy(),
                uploader != null ? uploader.getFullName() : current.fullName(),
                version.getCreatedAt()
        );
    }

    @Transactional
    public void archive(UUID id) {
        SecurityUtils.requireAnyRole("ADMIN", "LEGAL_MANAGER");
        UUID companyId = SecurityUtils.currentCompanyId();
        Contract contract = contractRepository.findByIdAndCompanyId(id, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Contract not found."));
        contract.setArchivedAt(Instant.now());
        contract.setArchivedBy(SecurityUtils.currentUserId());
        contract.setStatus("ARCHIVED");
        contractRepository.save(contract);

        auditLogService.recordCurrent("CONTRACT_ARCHIVED", "CONTRACT", contract.getId(),
                contract.getContractNumber() + " — " + contract.getTitle(), Map.of());
        cacheService.evictCompany(companyId);
    }

    @Transactional
    public void restore(UUID id) {
        SecurityUtils.requireAnyRole("ADMIN", "LEGAL_MANAGER");
        UUID companyId = SecurityUtils.currentCompanyId();
        Contract contract = contractRepository.findByIdAndCompanyId(id, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Contract not found."));
        contract.setArchivedAt(null);
        contract.setArchivedBy(null);
        contract.setStatus("DRAFT");
        contractRepository.save(contract);

        auditLogService.recordCurrent("CONTRACT_RESTORED", "CONTRACT", contract.getId(),
                contract.getContractNumber() + " — " + contract.getTitle(), Map.of());
        cacheService.evictCompany(companyId);
    }

    @Transactional
    public void terminate(UUID id, String reason) {
        SecurityUtils.requireAnyRole("ADMIN", "LEGAL_MANAGER");
        UUID companyId = SecurityUtils.currentCompanyId();
        Contract contract = contractRepository.findByIdAndCompanyId(id, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Contract not found."));
        contract.setStatus("TERMINATED");
        contractRepository.save(contract);

        auditLogService.recordCurrent("CONTRACT_TERMINATED", "CONTRACT", contract.getId(),
                contract.getContractNumber() + " — " + contract.getTitle(),
                Map.of("reason", reason != null ? reason.trim() : ""));
        cacheService.evictCompany(companyId);
        webhookService.emitEvent(companyId, "contract.terminated", Map.of(
                "contractId", contract.getId().toString(),
                "contractNumber", contract.getContractNumber(),
                "reason", reason != null ? reason.trim() : ""
        ));
    }

    @Transactional
    public void softDelete(UUID id) {
        SecurityUtils.requireAnyRole("ADMIN", "LEGAL_MANAGER");
        UUID companyId = SecurityUtils.currentCompanyId();
        Contract contract = contractRepository.findByIdAndCompanyId(id, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Contract not found."));
        contract.setDeletedAt(Instant.now());
        contract.setDeletedBy(SecurityUtils.currentUserId());
        contractRepository.save(contract);

        auditLogService.recordCurrent("CONTRACT_DELETED", "CONTRACT", contract.getId(),
                contract.getContractNumber() + " — " + contract.getTitle(), Map.of());
        cacheService.evictCompany(companyId);
    }

    @Transactional
    public BulkImportResult importContractsCsv(MultipartFile file) {
        SecurityUtils.requireAnyRole("ADMIN", "LEGAL_MANAGER", "EMPLOYEE");
        if (file == null || file.isEmpty()) {
            throw new BusinessException("CSV file is required.");
        }
        UserPrincipal current = SecurityUtils.currentUser();
        UUID companyId = current.companyId();
        int created = 0;
        List<String> createdIds = new ArrayList<>();

        try (BufferedReader reader = new BufferedReader(new InputStreamReader(file.getInputStream(), StandardCharsets.UTF_8))) {
            String headerLine = reader.readLine();
            if (headerLine == null || headerLine.isBlank()) {
                throw new BusinessException("CSV file is empty.");
            }
            if (headerLine.startsWith("\uFEFF")) {
                headerLine = headerLine.substring(1);
            }
            List<String> headers = parseCsvRow(headerLine).stream().map(h -> h.trim().toLowerCase()).toList();
            int idxTitle = headers.indexOf("title");
            int idxType = headers.indexOf("contracttype");
            if (idxTitle < 0) {
                throw new BusinessException("CSV header must include 'title' column.");
            }
            int idxValue = headers.indexOf("contractvalue");
            int idxCurrency = headers.indexOf("currency");
            int idxStatus = headers.indexOf("status");
            int idxDept = headers.indexOf("department");
            int idxNotice = headers.indexOf("noticeperioddays");
            int idxExpiry = headers.indexOf("expirydate");

            String line;
            int rowNum = 1;
            while ((line = reader.readLine()) != null) {
                if (line.isBlank()) continue;
                rowNum++;
                if (rowNum > 201) {
                    throw new BusinessException("Bulk CSV import supports up to 200 rows per batch.");
                }
                List<String> cols = parseCsvRow(line);
                String title = cell(cols, idxTitle);
                if (title == null || title.isBlank()) {
                    throw new BusinessException("Row " + rowNum + ": title is required.");
                }
                String type = cell(cols, idxType);
                if (type == null || !TYPES.contains(type.toUpperCase())) type = "OTHER";
                else type = type.toUpperCase();

                String status = cell(cols, idxStatus);
                if (status == null || !STATUSES.contains(status.toUpperCase())) status = "DRAFT";
                else status = status.toUpperCase();

                BigDecimal val = BigDecimal.ZERO;
                String rawVal = cell(cols, idxValue);
                if (rawVal != null && !rawVal.isBlank()) {
                    val = new BigDecimal(rawVal.trim());
                }

                String currency = cell(cols, idxCurrency);
                currency = (currency != null && currency.matches("^[A-Za-z]{3}$")) ? currency.toUpperCase() : "USD";

                int notice = 30;
                String rawNotice = cell(cols, idxNotice);
                if (rawNotice != null && !rawNotice.isBlank()) {
                    notice = Math.max(0, Math.min(365, Integer.parseInt(rawNotice.trim())));
                }

                LocalDate expiry = null;
                String rawExpiry = cell(cols, idxExpiry);
                if (rawExpiry != null && !rawExpiry.isBlank()) {
                    expiry = LocalDate.parse(rawExpiry.trim());
                }

                Contract c = new Contract();
                c.setCompanyId(companyId);
                c.setContractNumber(generateContractNumber());
                c.setCreatedBy(current.userId());
                c.setOwnerId(current.userId());
                c.setTitle(title.trim());
                c.setContractType(type);
                c.setStatus(status);
                c.setContractValue(val);
                c.setCurrency(currency);
                c.setNoticePeriodDays(notice);
                c.setExpiryDate(expiry);
                c.setRenewalDate(expiry);
                c.setDepartment(blankToNull(cell(cols, idxDept)));
                contractRepository.save(c);
                created++;
                createdIds.add(c.getId().toString());
            }
        } catch (BusinessException be) {
            throw be;
        } catch (Exception ex) {
            throw new BusinessException("Invalid CSV format: " + ex.getMessage());
        }

        auditLogService.recordCurrent("CONTRACTS_BULK_IMPORTED", "CONTRACT", null,
                created + " contracts", Map.of("importedCount", created));
        cacheService.evictCompany(companyId);
        return new BulkImportResult(created, createdIds);
    }

    private List<String> parseCsvRow(String line) {
        List<String> cells = new ArrayList<>();
        StringBuilder sb = new StringBuilder();
        boolean inQuotes = false;
        for (int i = 0; i < line.length(); i++) {
            char ch = line.charAt(i);
            if (ch == '"') {
                if (inQuotes && i + 1 < line.length() && line.charAt(i + 1) == '"') {
                    sb.append('"');
                    i++;
                } else {
                    inQuotes = !inQuotes;
                }
            } else if (ch == ',' && !inQuotes) {
                cells.add(sb.toString());
                sb.setLength(0);
            } else {
                sb.append(ch);
            }
        }
        cells.add(sb.toString());
        return cells;
    }

    private String cell(List<String> cols, int idx) {
        return (idx >= 0 && idx < cols.size()) ? cols.get(idx) : null;
    }

    @Transactional(readOnly = true)
    public List<VersionDto> listVersions(UUID contractId) {
        UUID companyId = SecurityUtils.currentCompanyId();
        contractRepository.findByIdAndCompanyId(contractId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Contract not found."));
        return versionRepository.findSummariesByContract(companyId, contractId)
                .stream()
                .map(VersionDto::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public DownloadPayload downloadVersion(UUID contractId, UUID versionId) {
        return loadVersionPayload(contractId, versionId, true);
    }

    @Transactional(readOnly = true)
    public PreviewPayload previewVersion(UUID contractId, UUID versionId) {
        UUID companyId = SecurityUtils.currentCompanyId();
        Contract contract = contractRepository.findByIdAndCompanyId(contractId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Contract not found."));

        UUID targetVersionId = versionId != null ? versionId : contract.getCurrentVersionId();
        if (targetVersionId == null) {
            throw new ResourceNotFoundException("No document has been uploaded for this contract.");
        }

        ContractVersion version = versionRepository.findByIdAndCompanyId(targetVersionId, companyId)
                .filter(v -> v.getContractId().equals(contract.getId()))
                .orElseThrow(() -> new ResourceNotFoundException("Contract document version not found."));

        Resource resource = storageService.loadAsResource(version.getStoredFilePath());
        return new PreviewPayload(resource, version.getFileName(), version.getMimeType(), version.getExtractedText());
    }

    private DownloadPayload loadVersionPayload(UUID contractId, UUID versionId, boolean auditDownload) {
        UUID companyId = SecurityUtils.currentCompanyId();
        Contract contract = contractRepository.findByIdAndCompanyId(contractId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Contract not found."));

        UUID targetVersionId = versionId != null ? versionId : contract.getCurrentVersionId();
        if (targetVersionId == null) {
            throw new ResourceNotFoundException("No document has been uploaded for this contract.");
        }

        ContractVersion version = versionRepository.findByIdAndCompanyId(targetVersionId, companyId)
                .filter(v -> v.getContractId().equals(contract.getId()))
                .orElseThrow(() -> new ResourceNotFoundException("Contract document version not found."));

        Resource resource = storageService.loadAsResource(version.getStoredFilePath());
        if (auditDownload) {
            auditLogService.recordCurrent("CONTRACT_DOCUMENT_DOWNLOADED", "CONTRACT", contract.getId(),
                    contract.getContractNumber() + " v" + version.getVersionNumber(),
                    Map.of("versionId", version.getId().toString(), "fileName", version.getFileName()));
        }

        return new DownloadPayload(resource, version.getFileName(), version.getMimeType());
    }

    @Transactional(readOnly = true)
    public List<ContractCompareOptionDto> comparableOptions() {
        return contractRepository.findComparableOptions(SecurityUtils.currentCompanyId())
                .stream()
                .map(p -> new ContractCompareOptionDto(
                        p.getId(), p.getContractNumber(), p.getTitle(),
                        p.getCurrentVersionId(), p.getCurrentVersionNumber(), p.getCounterpartyName()
                ))
                .toList();
    }

    private ContractVersion attachNewVersion(Contract contract, MultipartFile file, String changeSummary, UUID userId) {
        int nextVersion = contract.getCurrentVersionNumber() + 1;
        FileStorageService.StoredFileResult stored = storageService.storeContractDocument(
                contract.getCompanyId(), contract.getId(), nextVersion, file
        );

        ContractVersion version = new ContractVersion();
        version.setCompanyId(contract.getCompanyId());
        version.setContractId(contract.getId());
        version.setVersionNumber(nextVersion);
        version.setFileName(stored.fileName());
        version.setStoredFilePath(stored.storedRelativePath());
        version.setMimeType(stored.mimeType());
        version.setFileSizeBytes(stored.fileSizeBytes());
        version.setFileChecksumSha256(stored.sha256());
        version.setExtractedText(stored.extractedText());
        version.setChangeSummary(blankToNull(changeSummary));
        version.setUploadedBy(userId);
        versionRepository.save(version);

        contract.setCurrentVersionId(version.getId());
        contract.setCurrentVersionNumber(nextVersion);
        contractRepository.save(contract);
        return version;
    }

    private void validateContractRequest(ContractUpsertRequest req) {
        if (!TYPES.contains(req.contractType())) {
            throw new BusinessException("Invalid contract type.");
        }
        if (req.status() != null && !STATUSES.contains(req.status())) {
            throw new BusinessException("Invalid contract status.");
        }
        if (req.renewalType() != null && !RENEWAL_TYPES.contains(req.renewalType())) {
            throw new BusinessException("Invalid renewal type.");
        }
        if (req.effectiveDate() != null && req.expiryDate() != null && req.expiryDate().isBefore(req.effectiveDate())) {
            throw new BusinessException("Expiry date cannot be earlier than the effective date.");
        }
    }

    private void validateCompanyOwner(UUID companyId, UUID ownerId) {
        userRepository.findByIdAndCompanyId(ownerId, companyId)
                .orElseThrow(() -> new BusinessException("Selected contract owner does not belong to this workspace."));
    }

    private void validateCompanyCounterparty(UUID companyId, UUID counterpartyId) {
        if (counterpartyId != null) {
            counterpartyRepository.findByIdAndCompanyId(counterpartyId, companyId)
                    .orElseThrow(() -> new BusinessException("Selected counterparty does not belong to this workspace."));
        }
    }

    private void applyFields(Contract c, ContractUpsertRequest req, UUID ownerId) {
        c.setTitle(req.title().trim());
        c.setCounterpartyId(req.counterpartyId());
        c.setOwnerId(ownerId);
        c.setContractType(req.contractType());
        c.setStatus(req.status() != null ? req.status() : (c.getStatus() != null ? c.getStatus() : "DRAFT"));
        c.setContractValue(req.contractValue() != null ? req.contractValue() : BigDecimal.ZERO);
        c.setCurrency(req.currency() != null && !req.currency().isBlank() ? req.currency().toUpperCase() : "USD");
        c.setEffectiveDate(req.effectiveDate());
        c.setExpiryDate(req.expiryDate());
        c.setSignedDate(req.signedDate());
        c.setRenewalType(req.renewalType() != null ? req.renewalType() : "MANUAL");
        c.setRenewalDate(req.renewalDate() != null ? req.renewalDate() : req.expiryDate());
        c.setNoticePeriodDays(req.noticePeriodDays() != null ? req.noticePeriodDays() : 30);
        c.setAutoRenewalTermMonths(req.autoRenewalTermMonths());
        c.setDepartment(blankToNull(req.department()));
        c.setSummary(blankToNull(req.summary()));
        if (req.tags() != null) {
            List<String> cleaned = req.tags().stream()
                    .filter(Objects::nonNull)
                    .map(String::trim)
                    .filter(s -> !s.isEmpty() && s.length() <= 40)
                    .distinct()
                    .limit(20)
                    .toList();
            c.setTags(new ArrayList<>(cleaned));
        }
    }

    private String generateContractNumber() {
        return "CTR-" + LocalDate.now().getYear() + "-" + UUID.randomUUID().toString().substring(0, 6).toUpperCase();
    }

    private String blankToNull(String val) {
        return (val == null || val.isBlank()) ? null : val.trim();
    }

    public record DownloadPayload(Resource resource, String fileName, String mimeType) {}
    public record PreviewPayload(Resource resource, String fileName, String mimeType, String extractedText) {}

    public record ContractCompareOptionDto(
            UUID id,
            String contractNumber,
            String title,
            UUID currentVersionId,
            int currentVersionNumber,
            String counterpartyName
    ) {}

    public record RegisterStatsDto(
            long totalActivePortfolio,
            long activeCount,
            long pendingApprovalCount,
            long expiringSoonCount,
            long expiredCount,
            long draftCount,
            long archivedCount,
            long missingDataCount,
            BigDecimal livePortfolioValue
    ) {}

    public record ContractSummaryDto(
            UUID id,
            String contractNumber,
            String title,
            UUID counterpartyId,
            String counterpartyName,
            UUID ownerId,
            String ownerName,
            String contractType,
            String status,
            BigDecimal contractValue,
            String currency,
            LocalDate effectiveDate,
            LocalDate expiryDate,
            LocalDate signedDate,
            LocalDate renewalDate,
            String renewalType,
            int noticePeriodDays,
            String department,
            int currentVersionNumber,
            UUID currentVersionId,
            Instant updatedAt
    ) {
        static ContractSummaryDto from(ContractRepository.ContractListProjection p) {
            return new ContractSummaryDto(
                    p.getId(), p.getContractNumber(), p.getTitle(), p.getCounterpartyId(),
                    p.getCounterpartyName(), p.getOwnerId(), p.getOwnerName(), p.getContractType(),
                    p.getStatus(), p.getContractValue(), p.getCurrency(), p.getEffectiveDate(),
                    p.getExpiryDate(), p.getSignedDate(), p.getRenewalDate(), p.getRenewalType(),
                    p.getNoticePeriodDays(), p.getDepartment(), p.getCurrentVersionNumber(),
                    p.getCurrentVersionId(), p.getUpdatedAt()
            );
        }
    }

    public record ContractListBundle(RegisterStatsDto stats, PageResponse<ContractSummaryDto> contracts) {}

    public record VersionDto(
            UUID id,
            UUID contractId,
            int versionNumber,
            String fileName,
            String mimeType,
            long fileSizeBytes,
            String sha256,
            String changeSummary,
            UUID uploadedBy,
            String uploadedByName,
            Instant createdAt
    ) {
        static VersionDto from(ContractVersionRepository.VersionSummaryProjection p) {
            return new VersionDto(
                    p.getId(), p.getContractId(), p.getVersionNumber(), p.getFileName(),
                    p.getMimeType(), p.getFileSizeBytes(), p.getFileChecksumSha256(),
                    p.getChangeSummary(), p.getUploadedBy(), p.getUploadedByName(), p.getCreatedAt()
            );
        }
    }

    public record ContractDetailDto(
            UUID id,
            String contractNumber,
            String title,
            UUID counterpartyId,
            String counterpartyName,
            UUID ownerId,
            String ownerName,
            String contractType,
            String status,
            BigDecimal contractValue,
            String currency,
            LocalDate effectiveDate,
            LocalDate expiryDate,
            LocalDate signedDate,
            String renewalType,
            LocalDate renewalDate,
            int noticePeriodDays,
            Integer autoRenewalTermMonths,
            String department,
            String summary,
            UUID currentVersionId,
            int currentVersionNumber,
            Long version,
            List<String> tags,
            Short riskScore,
            String riskLevel,
            Instant archivedAt,
            Instant createdAt,
            Instant updatedAt,
            List<VersionDto> versions
    ) {}

    public record BulkImportResult(int importedCount, List<String> contractIds) {}

    public record ContractUpsertRequest(
            @Size(max = 60) String contractNumber,
            @NotBlank @Size(max = 255) String title,
            UUID counterpartyId,
            UUID ownerId,
            @NotBlank String contractType,
            String status,
            @NotNull @DecimalMin("0.00") BigDecimal contractValue,
            @Pattern(regexp = "^[A-Za-z]{3}$") String currency,
            LocalDate effectiveDate,
            LocalDate expiryDate,
            LocalDate signedDate,
            String renewalType,
            LocalDate renewalDate,
            @Min(0) @Max(365) Integer noticePeriodDays,
            @Min(1) @Max(120) Integer autoRenewalTermMonths,
            @Size(max = 100) String department,
            @Size(max = 4000) String summary,
            List<String> tags,
            Long version
    ) {}
}
