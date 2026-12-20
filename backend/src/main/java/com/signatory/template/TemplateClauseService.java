package com.signatory.template;

import com.signatory.audit.AuditLogService;
import com.signatory.common.BusinessException;
import com.signatory.common.PageResponse;
import com.signatory.common.ResourceNotFoundException;
import com.signatory.common.WorkspaceCacheService;
import com.signatory.contract.*;
import com.signatory.counterparty.Counterparty;
import com.signatory.counterparty.CounterpartyRepository;
import com.signatory.security.SecurityUtils;
import com.signatory.security.UserPrincipal;
import com.signatory.storage.FileStorageService;
import com.signatory.workspace.UserAccount;
import com.signatory.workspace.UserAccountRepository;
import jakarta.persistence.criteria.Predicate;
import jakarta.validation.constraints.*;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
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
    private final UserAccountRepository userRepository;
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
            UserAccountRepository userRepository,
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
        this.userRepository = userRepository;
        this.storageService = storageService;
        this.auditLogService = auditLogService;
        this.cacheService = cacheService;
        this.contractService = contractService;
    }

    @Transactional(readOnly = true)
    public PageResponse<TemplateDto> listTemplates(String contractType, String query, int page, int size) {
        UUID companyId = SecurityUtils.currentCompanyId();
        int safeSize = Math.min(Math.max(size, 1), 100);
        String typeFilter = blankToNull(contractType);
        String qFilter = blankToNull(query);

        Specification<ContractTemplate> spec = (root, cq, cb) -> {
            List<Predicate> p = new ArrayList<>();
            p.add(cb.equal(root.get("companyId"), companyId));
            p.add(cb.isTrue(root.get("active")));
            if (typeFilter != null) {
                p.add(cb.equal(root.get("contractType"), typeFilter));
            }
            if (qFilter != null) {
                String pattern = "%" + qFilter.toLowerCase() + "%";
                p.add(cb.or(
                        cb.like(cb.lower(root.get("name")), pattern),
                        cb.like(cb.lower(cb.coalesce(root.get("description"), "")), pattern)
                ));
            }
            return cb.and(p.toArray(Predicate[]::new));
        };

        return PageResponse.from(templateRepository.findAll(
                spec, PageRequest.of(Math.max(page, 0), safeSize, Sort.by(Sort.Direction.DESC, "updatedAt"))
        ).map(TemplateDto::from));
    }

    @Transactional(readOnly = true)
    public TemplateDto getTemplate(UUID id) {
        ContractTemplate t = templateRepository.findByIdAndCompanyIdAndActiveTrue(id, SecurityUtils.currentCompanyId())
                .orElseThrow(() -> new ResourceNotFoundException("Template not found."));
        return TemplateDto.from(t);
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
        t.setDefaultValue(req.defaultValue() != null ? req.defaultValue() : BigDecimal.ZERO);
        t.setDefaultCurrency(req.defaultCurrency() != null && !req.defaultCurrency().isBlank()
                ? req.defaultCurrency().toUpperCase() : "USD");
        t.setBodyTemplate(req.bodyTemplate());
        t.setVariables(extractVariables(req.bodyTemplate(), req.variables()));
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
        UUID companyId = SecurityUtils.currentCompanyId();
        ContractTemplate t = templateRepository.findByIdAndCompanyIdAndActiveTrue(id, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Template not found."));
        String trimmedName = req.name().trim();
        if (!t.getName().equalsIgnoreCase(trimmedName)
                && templateRepository.existsByCompanyIdAndNameIgnoreCaseAndActiveTrue(companyId, trimmedName)) {
            throw new BusinessException("Another active template already uses this name.", HttpStatus.CONFLICT);
        }
        t.setName(trimmedName);
        t.setContractType(req.contractType());
        t.setDescription(blankToNull(req.description()));
        t.setDefaultNoticeDays(req.defaultNoticeDays() != null ? req.defaultNoticeDays() : 30);
        if (req.defaultValue() != null) t.setDefaultValue(req.defaultValue());
        if (req.defaultCurrency() != null && !req.defaultCurrency().isBlank()) {
            t.setDefaultCurrency(req.defaultCurrency().toUpperCase());
        }
        t.setBodyTemplate(req.bodyTemplate());
        t.setVariables(extractVariables(req.bodyTemplate(), req.variables()));
        templateRepository.save(t);

        auditLogService.recordCurrent("TEMPLATE_UPDATED", "TEMPLATE", t.getId(), t.getName(), Map.of("version", t.getVersion()));
        return TemplateDto.from(t);
    }

    @Transactional
    public TemplateDto duplicateTemplate(UUID id) {
        SecurityUtils.requireAnyRole("ADMIN", "LEGAL_MANAGER");
        UserPrincipal current = SecurityUtils.currentUser();
        UUID companyId = current.companyId();
        ContractTemplate src = templateRepository.findByIdAndCompanyIdAndActiveTrue(id, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Template not found."));

        String candidate = "Copy of " + src.getName();
        int idx = 2;
        while (templateRepository.existsByCompanyIdAndNameIgnoreCaseAndActiveTrue(companyId, candidate)) {
            candidate = "Copy (" + idx++ + ") of " + src.getName();
        }
        if (candidate.length() > 160) candidate = candidate.substring(0, 160);

        ContractTemplate copy = new ContractTemplate();
        copy.setCompanyId(companyId);
        copy.setName(candidate);
        copy.setContractType(src.getContractType());
        copy.setDescription(src.getDescription());
        copy.setDefaultNoticeDays(src.getDefaultNoticeDays());
        copy.setDefaultValue(src.getDefaultValue());
        copy.setDefaultCurrency(src.getDefaultCurrency());
        copy.setSourceContractId(src.getSourceContractId());
        copy.setBodyTemplate(src.getBodyTemplate());
        copy.setVariables(new ArrayList<>(src.getVariables() != null ? src.getVariables() : List.of()));
        copy.setCreatedBy(current.userId());
        templateRepository.save(copy);

        auditLogService.recordCurrent("TEMPLATE_DUPLICATED", "TEMPLATE", copy.getId(), copy.getName(),
                Map.of("sourceTemplateId", src.getId().toString()));
        return TemplateDto.from(copy);
    }

    @Transactional
    public TemplateDto saveFromContract(UUID contractId, SaveFromContractRequest req) {
        SecurityUtils.requireAnyRole("ADMIN", "LEGAL_MANAGER");
        UserPrincipal current = SecurityUtils.currentUser();
        UUID companyId = current.companyId();

        Contract c = contractRepository.findByIdAndCompanyId(contractId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Contract not found."));

        String name = (req.name() != null && !req.name().isBlank())
                ? req.name().trim()
                : c.getTitle() + " Template";
        if (name.length() > 160) name = name.substring(0, 160);
        if (templateRepository.existsByCompanyIdAndNameIgnoreCaseAndActiveTrue(companyId, name)) {
            throw new BusinessException("An active template with this name already exists.", HttpStatus.CONFLICT);
        }

        String extracted = null;
        if (c.getCurrentVersionId() != null) {
            extracted = versionRepository.findByIdAndCompanyId(c.getCurrentVersionId(), companyId)
                    .map(ContractVersion::getExtractedText)
                    .orElse(null);
        }
        String body = (extracted != null && !extracted.isBlank())
                ? extracted
                : buildStarterBodyFromContract(c);

        ContractTemplate t = new ContractTemplate();
        t.setCompanyId(companyId);
        t.setName(name);
        t.setContractType(c.getContractType());
        t.setDescription(blankToNull(req.description()) != null
                ? blankToNull(req.description())
                : "Saved from " + c.getContractNumber());
        t.setDefaultNoticeDays(c.getNoticePeriodDays());
        t.setDefaultValue(c.getContractValue());
        t.setDefaultCurrency(c.getCurrency());
        t.setSourceContractId(c.getId());
        t.setBodyTemplate(body);
        t.setVariables(extractVariables(body, req.variables()));
        t.setCreatedBy(current.userId());
        templateRepository.save(t);

        auditLogService.recordCurrent("TEMPLATE_SAVED_FROM_CONTRACT", "TEMPLATE", t.getId(), t.getName(),
                Map.of("sourceContractId", c.getId().toString(), "contractNumber", c.getContractNumber()));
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

        Counterparty counterparty = null;
        if (req.counterpartyId() != null) {
            counterparty = counterpartyRepository.findByIdAndCompanyId(req.counterpartyId(), companyId)
                    .orElseThrow(() -> new BusinessException("Counterparty does not belong to this workspace."));
        }

        UUID ownerId = req.ownerId() != null ? req.ownerId() : current.userId();
        UserAccount owner = userRepository.findByIdAndCompanyId(ownerId, companyId)
                .orElseThrow(() -> new BusinessException("Selected owner does not belong to this workspace."));

        BigDecimal value = req.contractValue() != null ? req.contractValue() : t.getDefaultValue();
        String currency = req.currency() != null && !req.currency().isBlank()
                ? req.currency().toUpperCase()
                : t.getDefaultCurrency();
        String partyLabel = blankToNull(req.partyName()) != null
                ? blankToNull(req.partyName())
                : (counterparty != null ? counterparty.getName() : "Counterparty");

        Map<String, String> mergedVars = new LinkedHashMap<>();
        mergedVars.put("partyName", partyLabel);
        mergedVars.put("counterparty", partyLabel);
        mergedVars.put("partner", partyLabel);
        mergedVars.put("value", value != null ? value.toPlainString() : "0");
        mergedVars.put("currency", currency);
        mergedVars.put("startDate", req.effectiveDate() != null ? req.effectiveDate().toString() : LocalDate.now().toString());
        mergedVars.put("endDate", req.expiryDate() != null ? req.expiryDate().toString() : "");
        mergedVars.put("owner", owner.getFullName());
        if (req.variableValues() != null) {
            mergedVars.putAll(req.variableValues());
        }

        String rendered = t.getBodyTemplate();
        for (Map.Entry<String, String> e : mergedVars.entrySet()) {
            String token = "{{" + e.getKey() + "}}";
            rendered = rendered.replace(token, e.getValue() != null ? e.getValue() : "");
        }

        if (req.effectiveDate() != null && req.expiryDate() != null && req.expiryDate().isBefore(req.effectiveDate())) {
            throw new BusinessException("Expiry date cannot be earlier than start date.");
        }

        Contract c = new Contract();
        c.setCompanyId(companyId);
        c.setContractNumber("CTR-" + LocalDate.now().getYear() + "-" + UUID.randomUUID().toString().substring(0, 6).toUpperCase());
        c.setTitle(req.title().trim());
        c.setCounterpartyId(req.counterpartyId());
        c.setOwnerId(owner.getId());
        c.setCreatedBy(current.userId());
        c.setContractType(t.getContractType());
        c.setStatus("DRAFT");
        c.setContractValue(value != null ? value : BigDecimal.ZERO);
        c.setCurrency(currency);
        c.setEffectiveDate(req.effectiveDate());
        c.setExpiryDate(req.expiryDate());
        c.setRenewalDate(req.expiryDate());
        c.setNoticePeriodDays(t.getDefaultNoticeDays());
        c.setSummary("Created from template: " + t.getName());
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
        UUID companyId = SecurityUtils.currentCompanyId();
        int safeSize = Math.min(Math.max(size, 1), 100);
        String catFilter = blankToNull(category);
        String riskFilter = blankToNull(riskLevel);
        String qFilter = blankToNull(query);

        Map<UUID, String> names = new HashMap<>();
        for (UserAccount u : userRepository.findByCompanyIdAndStatusOrderByFullNameAsc(companyId, "ACTIVE")) {
            names.put(u.getId(), u.getFullName());
        }

        Specification<ClauseLibraryItem> spec = (root, cq, cb) -> {
            List<Predicate> p = new ArrayList<>();
            p.add(cb.equal(root.get("companyId"), companyId));
            if (catFilter != null) {
                p.add(cb.equal(cb.lower(root.get("category")), catFilter.toLowerCase()));
            }
            if (riskFilter != null) {
                p.add(cb.equal(root.get("riskLevel"), riskFilter));
            }
            if (qFilter != null) {
                String pattern = "%" + qFilter.toLowerCase() + "%";
                p.add(cb.or(
                        cb.like(cb.lower(root.get("title")), pattern),
                        cb.like(cb.lower(root.get("standardText")), pattern)
                ));
            }
            return cb.and(p.toArray(Predicate[]::new));
        };

        return PageResponse.from(clauseRepository.findAll(
                spec, PageRequest.of(Math.max(page, 0), safeSize, Sort.by(Sort.Direction.DESC, "updatedAt"))
        ).map(c -> ClauseDto.from(c, c.getApprovedBy() != null ? names.getOrDefault(c.getApprovedBy(), "Legal Admin") : null)));
    }

    @Transactional
    public ClauseDto createClause(ClauseUpsertRequest req) {
        SecurityUtils.requireAnyRole("ADMIN", "LEGAL_MANAGER");
        UserPrincipal current = SecurityUtils.currentUser();
        String risk = req.riskLevel() != null ? req.riskLevel().toUpperCase() : "LOW";
        if (!RISK_LEVELS.contains(risk)) {
            throw new BusinessException("Risk level must be LOW, MEDIUM, or HIGH.");
        }
        ClauseLibraryItem item = new ClauseLibraryItem();
        item.setCompanyId(current.companyId());
        item.setTitle(req.title().trim());
        item.setCategory(req.category().trim());
        item.setRiskLevel(risk);
        item.setStandardText(req.standardText());
        item.setFallbackText(blankToNull(req.fallbackText()));
        item.setGuidance(blankToNull(req.guidance()));
        item.setCreatedBy(current.userId());
        item.setApprovedBy(current.userId());
        item.setApprovedAt(Instant.now());
        clauseRepository.save(item);

        auditLogService.recordCurrent("CLAUSE_CREATED", "CLAUSE", item.getId(), item.getTitle(),
                Map.of("category", item.getCategory(), "approvedBy", current.fullName()));
        return ClauseDto.from(item, current.fullName());
    }

    @Transactional
    public ClauseDto updateClause(UUID id, ClauseUpsertRequest req) {
        SecurityUtils.requireAnyRole("ADMIN", "LEGAL_MANAGER");
        UserPrincipal current = SecurityUtils.currentUser();
        String risk = req.riskLevel() != null ? req.riskLevel().toUpperCase() : "LOW";
        if (!RISK_LEVELS.contains(risk)) {
            throw new BusinessException("Risk level must be LOW, MEDIUM, or HIGH.");
        }
        ClauseLibraryItem item = clauseRepository.findByIdAndCompanyId(id, current.companyId())
                .orElseThrow(() -> new ResourceNotFoundException("Clause not found."));
        item.setTitle(req.title().trim());
        item.setCategory(req.category().trim());
        item.setRiskLevel(risk);
        item.setStandardText(req.standardText());
        item.setFallbackText(blankToNull(req.fallbackText()));
        item.setGuidance(blankToNull(req.guidance()));
        item.setApprovedBy(current.userId());
        item.setApprovedAt(Instant.now());
        clauseRepository.save(item);

        auditLogService.recordCurrent("CLAUSE_UPDATED", "CLAUSE", item.getId(), item.getTitle(),
                Map.of("approvedBy", current.fullName()));
        return ClauseDto.from(item, current.fullName());
    }

    @Transactional
    public ClauseDto recordClauseUse(UUID id, UUID contractId, UUID templateId) {
        SecurityUtils.requireAnyRole("ADMIN", "LEGAL_MANAGER", "EMPLOYEE");
        UUID companyId = SecurityUtils.currentCompanyId();
        ClauseLibraryItem item = clauseRepository.findByIdAndCompanyId(id, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Clause not found."));
        item.setUsageCount(item.getUsageCount() + 1);
        clauseRepository.save(item);

        auditLogService.recordCurrent("CLAUSE_INSERTED", "CLAUSE", item.getId(), item.getTitle(),
                Map.of(
                        "usageCount", item.getUsageCount(),
                        "contractId", contractId != null ? contractId.toString() : "",
                        "templateId", templateId != null ? templateId.toString() : ""
                ));
        String approverName = item.getApprovedBy() != null
                ? userRepository.findByIdAndCompanyId(item.getApprovedBy(), companyId).map(UserAccount::getFullName).orElse(null)
                : null;
        return ClauseDto.from(item, approverName);
    }

    @Transactional
    public void deleteClause(UUID id) {
        SecurityUtils.requireAnyRole("ADMIN", "LEGAL_MANAGER");
        ClauseLibraryItem item = clauseRepository.findByIdAndCompanyId(id, SecurityUtils.currentCompanyId())
                .orElseThrow(() -> new ResourceNotFoundException("Clause not found."));
        clauseRepository.delete(item);
        auditLogService.recordCurrent("CLAUSE_DELETED", "CLAUSE", id, item.getTitle(), Map.of());
    }

    private List<String> extractVariables(String body, List<String> explicit) {
        Set<String> vars = new LinkedHashSet<>();
        if (explicit != null) {
            explicit.stream().filter(Objects::nonNull).map(String::trim).filter(s -> !s.isEmpty()).forEach(vars::add);
        }
        if (body != null) {
            var matcher = java.util.regex.Pattern.compile("\\{\\{([a-zA-Z0-9_.-]+)\\}\\}").matcher(body);
            while (matcher.find()) {
                vars.add(matcher.group(1));
            }
        }
        return new ArrayList<>(vars);
    }

    private String buildStarterBodyFromContract(Contract c) {
        return """
                {{partyName}} & Signatory Agreement
                Type: %s | Currency: {{currency}} | Value: {{value}}
                Effective Date: {{startDate}} | Expiry Date: {{endDate}}
                Owner: {{owner}}

                SUMMARY & KEY TERMS:
                %s
                """.formatted(
                c.getContractType(),
                c.getSummary() != null && !c.getSummary().isBlank() ? c.getSummary() : "Standard commercial terms apply."
        );
    }

    private String blankToNull(String val) {
        return (val == null || val.isBlank()) ? null : val.trim();
    }

    public record TemplateUpsertRequest(
            @NotBlank @Size(max = 160) String name,
            @NotBlank String contractType,
            @Size(max = 500) String description,
            @Min(0) @Max(365) Integer defaultNoticeDays,
            @DecimalMin("0.00") BigDecimal defaultValue,
            @Pattern(regexp = "^[A-Za-z]{3}$") String defaultCurrency,
            @NotBlank String bodyTemplate,
            List<String> variables
    ) {}

    public record SaveFromContractRequest(
            @Size(max = 160) String name,
            @Size(max = 500) String description,
            List<String> variables
    ) {}

    public record InstantiateTemplateRequest(
            @NotBlank @Size(max = 255) String title,
            UUID counterpartyId,
            String partyName,
            UUID ownerId,
            @DecimalMin("0.00") BigDecimal contractValue,
            @Pattern(regexp = "^[A-Za-z]{3}$") String currency,
            LocalDate effectiveDate,
            LocalDate expiryDate,
            Map<String, String> variableValues
    ) {}

    public record TemplateDto(
            UUID id, String name, String contractType, String description,
            int defaultNoticeDays, BigDecimal defaultValue, String defaultCurrency,
            UUID sourceContractId, String bodyTemplate, List<String> variables,
            Long version, Instant updatedAt
    ) {
        static TemplateDto from(ContractTemplate t) {
            return new TemplateDto(
                    t.getId(), t.getName(), t.getContractType(), t.getDescription(),
                    t.getDefaultNoticeDays(), t.getDefaultValue(), t.getDefaultCurrency(),
                    t.getSourceContractId(), t.getBodyTemplate(), t.getVariables(),
                    t.getVersion(), t.getUpdatedAt()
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
            String standardText, String fallbackText, String guidance,
            int usageCount, UUID approvedBy, String approvedByName,
            Instant approvedAt, Long version, Instant updatedAt
    ) {
        static ClauseDto from(ClauseLibraryItem c, String approvedByName) {
            return new ClauseDto(
                    c.getId(), c.getTitle(), c.getCategory(), c.getRiskLevel(),
                    c.getStandardText(), c.getFallbackText(), c.getGuidance(),
                    c.getUsageCount(), c.getApprovedBy(), approvedByName,
                    c.getApprovedAt(), c.getVersion(), c.getUpdatedAt()
            );
        }
    }
}
