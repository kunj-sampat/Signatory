package com.signatory.template;

import com.signatory.audit.AuditLogService;
import com.signatory.common.BusinessException;
import com.signatory.common.PageResponse;
import com.signatory.common.ResourceNotFoundException;
import com.signatory.common.WorkspaceCacheService;
import com.signatory.contract.*;
import com.signatory.counterparty.CounterpartyRepository;
import com.signatory.security.SecurityUtils;
import com.signatory.security.UserPrincipal;
import com.signatory.storage.FileStorageService;
import jakarta.validation.constraints.*;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;

@Service
public class TemplateClauseService {

    private static final Set<String> VALID_TYPES = Set.of(
            "MSA", "NDA", "SLA", "SOW", "VENDOR_AGREEMENT", "EMPLOYMENT", "LEASE", "PARTNERSHIP", "OTHER"
    );
    private static final Set<String> RISK_LEVELS = Set.of("LOW", "MEDIUM", "HIGH");

    private final ContractTemplateRepository templateRepository;
    private final ClauseLibraryRepository clauseRepository;
    private final ContractRepository contractRepository;
    private final ContractVersionRepository versionRepository;
    private final CounterpartyRepository counterpartyRepository;
    private final FileStorageService storageService;
    private final AuditLogService auditLogService;
    private final WorkspaceCacheService cacheService;
    private final ContractService contractService;

    public TemplateClauseService(
            ContractTemplateRepository templateRepository,
            ClauseLibraryRepository clauseRepository,
            ContractRepository contractRepository,
            ContractVersionRepository versionRepository,
            CounterpartyRepository counterpartyRepository,
            FileStorageService storageService,
            AuditLogService auditLogService,
            WorkspaceCacheService cacheService,
            ContractService contractService
    ) {
        this.templateRepository = templateRepository;
        this.clauseRepository = clauseRepository;
        this.contractRepository = contractRepository;
        this.versionRepository = versionRepository;
        this.counterpartyRepository = counterpartyRepository;
        this.storageService = storageService;
        this.auditLogService = auditLogService;
        this.cacheService = cacheService;
        this.contractService = contractService;
    }

    @Transactional(readOnly = true)
    public PageResponse<TemplateDto> listTemplates(String contractType, String query, int page, int size) {
        int safeSize = Math.min(Math.max(size, 1), 100);
        return PageResponse.from(templateRepository.search(
                SecurityUtils.currentCompanyId(),
                blankToNull(contractType),
                blankToNull(query),
                PageRequest.of(Math.max(page, 0), safeSize)
        ).map(TemplateDto::from));
    }

    @Transactional
    public TemplateDto createTemplate(TemplateUpsertRequest req) {
        SecurityUtils.requireAnyRole("ADMIN", "LEGAL_MANAGER");
        UserPrincipal current = SecurityUtils.currentUser();
        if (!VALID_TYPES.contains(req.contractType())) {
            throw new BusinessException("Invalid contract type.");
        }
        String name = req.name().trim();
        if (templateRepository.existsByCompanyIdAndNameIgnoreCaseAndActiveTrue(current.companyId(), name)) {
            throw new BusinessException("An active template with this name already exists.", HttpStatus.CONFLICT);
        }

        ContractTemplate t = new ContractTemplate();
        t.setCompanyId(current.companyId());
        t.setName(name);
        t.setContractType(req.contractType());
        t.setDescription(blankToNull(req.description()));
        t.setDefaultNoticeDays(req.defaultNoticeDays() != null ? req.defaultNoticeDays() : 30);
        t.setBodyTemplate(req.bodyTemplate());
        t.setVariables(req.variables() != null ? req.variables() : List.of());
        t.setCreatedBy(current.userId());
        templateRepository.save(t);

        auditLogService.recordCurrent("TEMPLATE_CREATED", "TEMPLATE", t.getId(), t.getName(), Map.of("type", t.getContractType()));
        return TemplateDto.from(t);
    }

    @Transactional
    public TemplateDto updateTemplate(UUID id, TemplateUpsertRequest req) {
        SecurityUtils.requireAnyRole("ADMIN", "LEGAL_MANAGER");
        if (!VALID_TYPES.contains(req.contractType())) {
            throw new BusinessException("Invalid contract type.");
        }
        ContractTemplate t = templateRepository.findByIdAndCompanyIdAndActiveTrue(id, SecurityUtils.currentCompanyId())
                .orElseThrow(() -> new ResourceNotFoundException("Template not found."));
        t.setName(req.name().trim());
        t.setContractType(req.contractType());
        t.setDescription(blankToNull(req.description()));
        t.setDefaultNoticeDays(req.defaultNoticeDays() != null ? req.defaultNoticeDays() : 30);
        t.setBodyTemplate(req.bodyTemplate());
        t.setVariables(req.variables() != null ? req.variables() : List.of());
        templateRepository.save(t);

        auditLogService.recordCurrent("TEMPLATE_UPDATED", "TEMPLATE", t.getId(), t.getName(), Map.of());
        return TemplateDto.from(t);
    }

    @Transactional
    public void deleteTemplate(UUID id) {
        SecurityUtils.requireAnyRole("ADMIN", "LEGAL_MANAGER");
        ContractTemplate t = templateRepository.findByIdAndCompanyIdAndActiveTrue(id, SecurityUtils.currentCompanyId())
                .orElseThrow(() -> new ResourceNotFoundException("Template not found."));
        t.setActive(false);
        templateRepository.save(t);
        auditLogService.recordCurrent("TEMPLATE_ARCHIVED", "TEMPLATE", t.getId(), t.getName(), Map.of());
    }

    @Transactional
    public ContractService.ContractDetailDto instantiateTemplate(UUID templateId, InstantiateTemplateRequest req) {
        SecurityUtils.requireAnyRole("ADMIN", "LEGAL_MANAGER", "EMPLOYEE");
        UserPrincipal current = SecurityUtils.currentUser();
        UUID companyId = current.companyId();

        ContractTemplate t = templateRepository.findByIdAndCompanyIdAndActiveTrue(templateId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Template not found."));

        if (req.counterpartyId() != null) {
            counterpartyRepository.findByIdAndCompanyId(req.counterpartyId(), companyId)
                    .orElseThrow(() -> new BusinessException("Counterparty does not belong to this workspace."));
        }

        String rendered = t.getBodyTemplate();
        if (req.variableValues() != null) {
            for (Map.Entry<String, String> e : req.variableValues().entrySet()) {
                String token = "{{" + e.getKey() + "}}";
                rendered = rendered.replace(token, e.getValue() != null ? e.getValue() : "");
            }
        }

        Contract c = new Contract();
        c.setCompanyId(companyId);
        c.setContractNumber("CTR-" + LocalDate.now().getYear() + "-" + UUID.randomUUID().toString().substring(0, 6).toUpperCase());
        c.setTitle(req.title().trim());
        c.setCounterpartyId(req.counterpartyId());
        c.setOwnerId(current.userId());
        c.setCreatedBy(current.userId());
        c.setContractType(t.getContractType());
        c.setStatus("DRAFT");
        c.setContractValue(req.contractValue() != null ? req.contractValue() : BigDecimal.ZERO);
        c.setCurrency(req.currency() != null ? req.currency().toUpperCase() : "USD");
        c.setEffectiveDate(req.effectiveDate());
        c.setExpiryDate(req.expiryDate());
        c.setRenewalDate(req.expiryDate());
        c.setNoticePeriodDays(t.getDefaultNoticeDays());
        c = contractRepository.save(c);

        var stored = storageService.storeTextDocument(
                companyId, c.getId(), 1, c.getContractNumber() + "-draft.txt", rendered
        );
        ContractVersion v = new ContractVersion();
        v.setCompanyId(companyId);
        v.setContractId(c.getId());
        v.setVersionNumber(1);
        v.setFileName(stored.fileName());
        v.setStoredFilePath(stored.storedRelativePath());
        v.setMimeType(stored.mimeType());
        v.setFileSizeBytes(stored.fileSizeBytes());
        v.setFileChecksumSha256(stored.sha256());
        v.setExtractedText(stored.extractedText());
        v.setChangeSummary("Generated from template: " + t.getName());
        v.setUploadedBy(current.userId());
        versionRepository.save(v);

        c.setCurrentVersionId(v.getId());
        c.setCurrentVersionNumber(1);
        contractRepository.save(c);

        auditLogService.recordCurrent("CONTRACT_CREATED_FROM_TEMPLATE", "CONTRACT", c.getId(),
                c.getContractNumber() + " — " + c.getTitle(), Map.of("templateId", t.getId().toString()));
        cacheService.evictCompany(companyId);

        return contractService.get(c.getId());
    }

    @Transactional(readOnly = true)
    public PageResponse<ClauseDto> listClauses(String category, String riskLevel, String query, int page, int size) {
        int safeSize = Math.min(Math.max(size, 1), 100);
        return PageResponse.from(clauseRepository.search(
                SecurityUtils.currentCompanyId(),
                blankToNull(category),
                blankToNull(riskLevel),
                blankToNull(query),
                PageRequest.of(Math.max(page, 0), safeSize)
        ).map(ClauseDto::from));
    }

    @Transactional
    public ClauseDto createClause(ClauseUpsertRequest req) {
        SecurityUtils.requireAnyRole("ADMIN", "LEGAL_MANAGER");
        String risk = req.riskLevel() != null ? req.riskLevel().toUpperCase() : "LOW";
        if (!RISK_LEVELS.contains(risk)) {
            throw new BusinessException("Risk level must be LOW, MEDIUM, or HIGH.");
        }
        ClauseLibraryItem item = new ClauseLibraryItem();
        item.setCompanyId(SecurityUtils.currentCompanyId());
        item.setTitle(req.title().trim());
        item.setCategory(req.category().trim());
        item.setRiskLevel(risk);
        item.setStandardText(req.standardText());
        item.setFallbackText(blankToNull(req.fallbackText()));
        item.setGuidance(blankToNull(req.guidance()));
        item.setCreatedBy(SecurityUtils.currentUserId());
        clauseRepository.save(item);

        auditLogService.recordCurrent("CLAUSE_CREATED", "CLAUSE", item.getId(), item.getTitle(), Map.of("category", item.getCategory()));
        return ClauseDto.from(item);
    }

    @Transactional
    public ClauseDto updateClause(UUID id, ClauseUpsertRequest req) {
        SecurityUtils.requireAnyRole("ADMIN", "LEGAL_MANAGER");
        String risk = req.riskLevel() != null ? req.riskLevel().toUpperCase() : "LOW";
        if (!RISK_LEVELS.contains(risk)) {
            throw new BusinessException("Risk level must be LOW, MEDIUM, or HIGH.");
        }
        ClauseLibraryItem item = clauseRepository.findByIdAndCompanyId(id, SecurityUtils.currentCompanyId())
                .orElseThrow(() -> new ResourceNotFoundException("Clause not found."));
        item.setTitle(req.title().trim());
        item.setCategory(req.category().trim());
        item.setRiskLevel(risk);
        item.setStandardText(req.standardText());
        item.setFallbackText(blankToNull(req.fallbackText()));
        item.setGuidance(blankToNull(req.guidance()));
        clauseRepository.save(item);

        auditLogService.recordCurrent("CLAUSE_UPDATED", "CLAUSE", item.getId(), item.getTitle(), Map.of());
        return ClauseDto.from(item);
    }

    @Transactional
    public void deleteClause(UUID id) {
        SecurityUtils.requireAnyRole("ADMIN", "LEGAL_MANAGER");
        ClauseLibraryItem item = clauseRepository.findByIdAndCompanyId(id, SecurityUtils.currentCompanyId())
                .orElseThrow(() -> new ResourceNotFoundException("Clause not found."));
        clauseRepository.delete(item);
        auditLogService.recordCurrent("CLAUSE_DELETED", "CLAUSE", id, item.getTitle(), Map.of());
    }

    private String blankToNull(String val) {
        return (val == null || val.isBlank()) ? null : val.trim();
    }

    public record TemplateUpsertRequest(
            @NotBlank @Size(max = 160) String name,
            @NotBlank String contractType,
            @Size(max = 500) String description,
            @Min(0) @Max(365) Integer defaultNoticeDays,
            @NotBlank String bodyTemplate,
            List<String> variables
    ) {}

    public record InstantiateTemplateRequest(
            @NotBlank @Size(max = 255) String title,
            UUID counterpartyId,
            @DecimalMin("0.00") BigDecimal contractValue,
            @Pattern(regexp = "^[A-Za-z]{3}$") String currency,
            LocalDate effectiveDate,
            LocalDate expiryDate,
            Map<String, String> variableValues
    ) {}

    public record TemplateDto(
            UUID id, String name, String contractType, String description,
            int defaultNoticeDays, String bodyTemplate, List<String> variables, Instant updatedAt
    ) {
        static TemplateDto from(ContractTemplate t) {
            return new TemplateDto(
                    t.getId(), t.getName(), t.getContractType(), t.getDescription(),
                    t.getDefaultNoticeDays(), t.getBodyTemplate(), t.getVariables(), t.getUpdatedAt()
            );
        }
    }

    public record ClauseUpsertRequest(
            @NotBlank @Size(max = 180) String title,
            @NotBlank @Size(max = 80) String category,
            String riskLevel,
            @NotBlank String standardText,
            String fallbackText,
            @Size(max = 600) String guidance
    ) {}

    public record ClauseDto(
            UUID id, String title, String category, String riskLevel,
            String standardText, String fallbackText, String guidance, Instant updatedAt
    ) {
        static ClauseDto from(ClauseLibraryItem c) {
            return new ClauseDto(
                    c.getId(), c.getTitle(), c.getCategory(), c.getRiskLevel(),
                    c.getStandardText(), c.getFallbackText(), c.getGuidance(), c.getUpdatedAt()
            );
        }
    }
}
