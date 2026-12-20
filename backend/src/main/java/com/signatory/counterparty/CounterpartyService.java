package com.signatory.counterparty;

import com.signatory.audit.AuditLogService;
import com.signatory.common.BusinessException;
import com.signatory.common.PageResponse;
import com.signatory.common.ResourceNotFoundException;
import com.signatory.common.WorkspaceCacheService;
import com.signatory.security.SecurityUtils;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class CounterpartyService {

    @PersistenceContext
    private EntityManager em;

    private static final Set<String> TYPES = Set.of("CLIENT", "SUPPLIER", "VENDOR", "PARTNER");
    private static final Set<String> RISKS = Set.of("LOW", "MEDIUM", "HIGH");
    private static final Set<String> STATUSES = Set.of("ACTIVE", "INACTIVE");

    private final CounterpartyRepository counterpartyRepository;
    private final AuditLogService auditLogService;
    private final WorkspaceCacheService cacheService;

    public CounterpartyService(
            CounterpartyRepository counterpartyRepository,
            AuditLogService auditLogService,
            WorkspaceCacheService cacheService
    ) {
        this.counterpartyRepository = counterpartyRepository;
        this.auditLogService = auditLogService;
        this.cacheService = cacheService;
    }

    @Transactional(readOnly = true)
    public PageResponse<CounterpartySummaryDto> list(String type, String status, String riskRating, String query, int page, int size) {
        int safeSize = Math.min(Math.max(size, 1), 100);
        var result = counterpartyRepository.searchWithStats(
                SecurityUtils.currentCompanyId(),
                blankToNull(type),
                blankToNull(status),
                blankToNull(riskRating),
                blankToNull(query),
                PageRequest.of(Math.max(page, 0), safeSize)
        ).map(p -> new CounterpartySummaryDto(
                p.getId(), p.getName(), p.getType(), p.getPrimaryContactName(),
                p.getPrimaryContactEmail(), p.getCountry(), p.getRiskRating(),
                p.getStatus(), p.getContractCount(), p.getTotalValue(), p.getUpdatedAt()
        ));
        return PageResponse.from(result);
    }

    @Transactional(readOnly = true)
    public List<CounterpartyOptionDto> options() {
        UUID companyId = SecurityUtils.currentCompanyId();
        return cacheService.getOrCompute(companyId, "counterpartyOptions", 60_000L, () ->
                counterpartyRepository.findByCompanyIdAndStatusOrderByNameAsc(companyId, "ACTIVE")
                        .stream()
                        .map(c -> new CounterpartyOptionDto(c.getId(), c.getName(), c.getType()))
                        .toList()
        );
    }

    @Transactional(readOnly = true)
    public CounterpartyDetailDto get(UUID id) {
        Counterparty cp = counterpartyRepository.findByIdAndCompanyId(id, SecurityUtils.currentCompanyId())
                .orElseThrow(() -> new ResourceNotFoundException("Counterparty not found."));
        return CounterpartyDetailDto.from(cp);
    }

    @Transactional(readOnly = true)
    @SuppressWarnings("unchecked")
    public CounterpartyWorkspaceDto getWorkspace(UUID id) {
        UUID companyId = SecurityUtils.currentCompanyId();
        Counterparty cp = counterpartyRepository.findByIdAndCompanyId(id, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Counterparty not found."));

        List<Object[]> currencyRows = em.createNativeQuery("""
                SELECT currency,
                       COUNT(*) AS cnt,
                       COALESCE(SUM(contract_value), 0) AS total_val,
                       COALESCE(SUM(contract_value) FILTER (WHERE status NOT IN ('EXPIRED','TERMINATED','ARCHIVED')), 0) AS active_val
                FROM contracts
                WHERE company_id = :cid AND counterparty_id = :cpId AND deleted_at IS NULL AND archived_at IS NULL
                GROUP BY currency
                ORDER BY total_val DESC
                """)
                .setParameter("cid", companyId)
                .setParameter("cpId", id)
                .getResultList();

        List<CurrencyTotalDto> totalsByCurrency = currencyRows.stream().map(r -> new CurrencyTotalDto(
                (String) r[0], ((Number) r[1]).longValue(), (BigDecimal) r[2], (BigDecimal) r[3]
        )).toList();

        List<Object[]> contractRows = em.createNativeQuery("""
                SELECT c.id, c.contract_number, c.title, c.contract_type, c.status,
                       c.contract_value, c.currency, c.effective_date, c.expiry_date,
                       c.renewal_date, c.renewal_type, c.notice_period_days,
                       (SELECT COUNT(*) FROM signature_requests sr
                        WHERE sr.contract_id = c.id AND sr.company_id = c.company_id AND sr.status = 'PENDING') AS unsigned_cnt
                FROM contracts c
                WHERE c.company_id = :cid AND c.counterparty_id = :cpId AND c.deleted_at IS NULL
                ORDER BY c.updated_at DESC
                """)
                .setParameter("cid", companyId)
                .setParameter("cpId", id)
                .getResultList();

        LocalDate today = LocalDate.now();
        List<CounterpartyContractDto> contracts = new ArrayList<>();
        List<CounterpartyContractDto> expiringSoon = new ArrayList<>();
        long unsignedPending = 0;
        long expiringWithoutPlan = 0;

        for (Object[] r : contractRows) {
            LocalDate eff = toLocalDate(r[7]);
            LocalDate exp = toLocalDate(r[8]);
            LocalDate ren = toLocalDate(r[9]);
            String renewalType = (String) r[10];
            String st = (String) r[4];
            long sigCnt = ((Number) r[12]).longValue();
            unsignedPending += sigCnt;

            CounterpartyContractDto dto = new CounterpartyContractDto(
                    (UUID) r[0], (String) r[1], (String) r[2], (String) r[3], st,
                    (BigDecimal) r[5], (String) r[6], eff, exp, ren, renewalType,
                    ((Number) r[11]).intValue(), sigCnt
            );
            contracts.add(dto);

            LocalDate target = ren != null ? ren : exp;
            if (target != null && !"ARCHIVED".equals(st) && !"TERMINATED".equals(st) && !"EXPIRED".equals(st)
                    && !target.isBefore(today) && !target.isAfter(today.plusDays(90))) {
                expiringSoon.add(dto);
                if ("NONE".equals(renewalType) || "DRAFT".equals(st)) {
                    expiringWithoutPlan++;
                }
            }
        }

        List<Object[]> obRows = em.createNativeQuery("""
                SELECT o.id, o.contract_id, c.contract_number, c.title,
                       o.title, o.obligation_type, u.full_name, o.due_date,
                       CASE WHEN o.status IN ('OPEN','IN_PROGRESS') AND o.due_date < CURRENT_DATE THEN 'OVERDUE' ELSE o.status END AS eff_status,
                       o.priority, o.progress_percent
                FROM obligations o
                JOIN contracts c ON c.id = o.contract_id AND c.company_id = o.company_id AND c.deleted_at IS NULL
                JOIN users u ON u.id = o.assigned_to
                WHERE o.company_id = :cid AND c.counterparty_id = :cpId
                  AND o.status IN ('OPEN', 'IN_PROGRESS', 'OVERDUE')
                ORDER BY o.due_date ASC
                """)
                .setParameter("cid", companyId)
                .setParameter("cpId", id)
                .getResultList();

        long overdueCount = 0;
        List<CounterpartyObligationDto> openObligations = new ArrayList<>();
        for (Object[] r : obRows) {
            String effStatus = (String) r[8];
            if ("OVERDUE".equals(effStatus)) overdueCount++;
            openObligations.add(new CounterpartyObligationDto(
                    (UUID) r[0], (UUID) r[1], (String) r[2], (String) r[3],
                    (String) r[4], (String) r[5], (String) r[6], toLocalDate(r[7]),
                    effStatus, (String) r[9], ((Number) r[10]).intValue()
            ));
        }

        List<String> riskAlerts = new ArrayList<>();
        if (overdueCount > 0) riskAlerts.add(overdueCount + " overdue obligation(s) require immediate follow-up.");
        if (unsignedPending > 0) riskAlerts.add(unsignedPending + " signature request(s) currently awaiting signature.");
        if (expiringWithoutPlan > 0) riskAlerts.add(expiringWithoutPlan + " expiring agreement(s) lack an active renewal plan.");
        if ("HIGH".equals(cp.getRiskRating())) riskAlerts.add("Counterparty risk rating is marked HIGH.");

        String computedRisk = (overdueCount > 0 || "HIGH".equals(cp.getRiskRating()) || expiringWithoutPlan > 0)
                ? "HIGH"
                : (unsignedPending > 0 || !expiringSoon.isEmpty() || "MEDIUM".equals(cp.getRiskRating())) ? "MEDIUM" : "LOW";

        List<Object[]> auditRows = em.createNativeQuery("""
                SELECT a.id, a.action, a.entity_type, a.entity_id, a.entity_label, a.actor_name, a.created_at
                FROM audit_logs a
                WHERE a.company_id = :cid
                  AND (
                       a.entity_id = :cpId
                       OR a.entity_id IN (
                           SELECT id FROM contracts WHERE company_id = :cid AND counterparty_id = :cpId AND deleted_at IS NULL
                       )
                  )
                ORDER BY a.created_at DESC
                LIMIT 30
                """)
                .setParameter("cid", companyId)
                .setParameter("cpId", id)
                .getResultList();

        List<CounterpartyActivityDto> timeline = auditRows.stream().map(r -> new CounterpartyActivityDto(
                (UUID) r[0], (String) r[1], (String) r[2], (UUID) r[3],
                (String) r[4], (String) r[5], toInstant(r[6])
        )).toList();

        return new CounterpartyWorkspaceDto(
                CounterpartyDetailDto.from(cp),
                totalsByCurrency,
                contracts,
                openObligations,
                expiringSoon,
                new CounterpartyRiskDto(overdueCount, unsignedPending, expiringWithoutPlan, computedRisk, riskAlerts),
                timeline
        );
    }

    private LocalDate toLocalDate(Object val) {
        if (val == null) return null;
        if (val instanceof LocalDate ld) return ld;
        if (val instanceof java.sql.Date sd) return sd.toLocalDate();
        return LocalDate.parse(val.toString());
    }

    private Instant toInstant(Object val) {
        if (val == null) return null;
        if (val instanceof Instant inst) return inst;
        if (val instanceof java.sql.Timestamp ts) return ts.toInstant();
        if (val instanceof java.time.OffsetDateTime odt) return odt.toInstant();
        return Instant.parse(val.toString());
    }

    @Transactional
    public CounterpartyDetailDto create(CounterpartyUpsertRequest req) {
        SecurityUtils.requireAnyRole("ADMIN", "LEGAL_MANAGER", "EMPLOYEE");
        validateEnums(req);
        UUID companyId = SecurityUtils.currentCompanyId();
        String trimmedName = req.name().trim();

        if (counterpartyRepository.existsByCompanyIdAndNameIgnoreCase(companyId, trimmedName)) {
            throw new BusinessException("A counterparty with this name already exists in your workspace.", HttpStatus.CONFLICT);
        }

        Counterparty cp = new Counterparty();
        cp.setCompanyId(companyId);
        cp.setCreatedBy(SecurityUtils.currentUserId());
        applyFields(cp, req, trimmedName);
        counterpartyRepository.save(cp);

        auditLogService.recordCurrent("COUNTERPARTY_CREATED", "COUNTERPARTY", cp.getId(), cp.getName(),
                Map.of("type", cp.getType(), "riskRating", cp.getRiskRating()));
        cacheService.evictCompany(companyId);

        return CounterpartyDetailDto.from(cp);
    }

    @Transactional
    public CounterpartyDetailDto update(UUID id, CounterpartyUpsertRequest req) {
        SecurityUtils.requireAnyRole("ADMIN", "LEGAL_MANAGER", "EMPLOYEE");
        validateEnums(req);
        UUID companyId = SecurityUtils.currentCompanyId();
        Counterparty cp = counterpartyRepository.findByIdAndCompanyId(id, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Counterparty not found."));

        String trimmedName = req.name().trim();
        if (!cp.getName().equalsIgnoreCase(trimmedName)
                && counterpartyRepository.existsByCompanyIdAndNameIgnoreCase(companyId, trimmedName)) {
            throw new BusinessException("Another counterparty with this name already exists.", HttpStatus.CONFLICT);
        }

        applyFields(cp, req, trimmedName);
        counterpartyRepository.save(cp);

        auditLogService.recordCurrent("COUNTERPARTY_UPDATED", "COUNTERPARTY", cp.getId(), cp.getName(),
                Map.of("type", cp.getType(), "status", cp.getStatus()));
        cacheService.evictCompany(companyId);

        return CounterpartyDetailDto.from(cp);
    }

    private void validateEnums(CounterpartyUpsertRequest req) {
        if (!TYPES.contains(req.type())) {
            throw new BusinessException("Invalid counterparty type.");
        }
        if (req.riskRating() != null && !RISKS.contains(req.riskRating())) {
            throw new BusinessException("Invalid risk rating.");
        }
        if (req.status() != null && !STATUSES.contains(req.status())) {
            throw new BusinessException("Invalid status.");
        }
    }

    private void applyFields(Counterparty cp, CounterpartyUpsertRequest req, String trimmedName) {
        cp.setName(trimmedName);
        cp.setType(req.type());
        cp.setRegistrationNumber(blankToNull(req.registrationNumber()));
        cp.setTaxId(blankToNull(req.taxId()));
        cp.setPrimaryContactName(blankToNull(req.primaryContactName()));
        cp.setPrimaryContactEmail(blankToNull(req.primaryContactEmail()));
        cp.setPrimaryContactPhone(blankToNull(req.primaryContactPhone()));
        cp.setAddress(blankToNull(req.address()));
        cp.setCountry(blankToNull(req.country()));
        cp.setWebsite(blankToNull(req.website()));
        cp.setRiskRating(req.riskRating() != null ? req.riskRating() : "LOW");
        cp.setStatus(req.status() != null ? req.status() : "ACTIVE");
        cp.setNotes(blankToNull(req.notes()));
    }

    private String blankToNull(String val) {
        return (val == null || val.isBlank()) ? null : val.trim();
    }

    public record CounterpartyOptionDto(UUID id, String name, String type) {}

    public record CounterpartySummaryDto(
            UUID id,
            String name,
            String type,
            String primaryContactName,
            String primaryContactEmail,
            String country,
            String riskRating,
            String status,
            long contractCount,
            BigDecimal totalValue,
            Instant updatedAt
    ) {}

    public record CounterpartyDetailDto(
            UUID id,
            String name,
            String type,
            String registrationNumber,
            String taxId,
            String primaryContactName,
            String primaryContactEmail,
            String primaryContactPhone,
            String address,
            String country,
            String website,
            String riskRating,
            String status,
            String notes,
            Instant createdAt,
            Instant updatedAt
    ) {
        static CounterpartyDetailDto from(Counterparty cp) {
            return new CounterpartyDetailDto(
                    cp.getId(), cp.getName(), cp.getType(), cp.getRegistrationNumber(),
                    cp.getTaxId(), cp.getPrimaryContactName(), cp.getPrimaryContactEmail(),
                    cp.getPrimaryContactPhone(), cp.getAddress(), cp.getCountry(), cp.getWebsite(),
                    cp.getRiskRating(), cp.getStatus(), cp.getNotes(), cp.getCreatedAt(), cp.getUpdatedAt()
            );
        }
    }

    public record CounterpartyUpsertRequest(
            @NotBlank @Size(max = 200) String name,
            @NotBlank String type,
            @Size(max = 100) String registrationNumber,
            @Size(max = 100) String taxId,
            @Size(max = 150) String primaryContactName,
            @Email @Size(max = 255) String primaryContactEmail,
            @Size(max = 50) String primaryContactPhone,
            @Size(max = 1000) String address,
            @Size(max = 100) String country,
            @Size(max = 255) String website,
            String riskRating,
            String status,
            @Size(max = 2000) String notes
    ) {}

    public record CurrencyTotalDto(String currency, long contractCount, BigDecimal totalValue, BigDecimal activeValue) {}
    public record CounterpartyContractDto(
            UUID id, String contractNumber, String title, String contractType, String status,
            BigDecimal contractValue, String currency, LocalDate effectiveDate, LocalDate expiryDate,
            LocalDate renewalDate, String renewalType, int noticePeriodDays, long pendingSignatureCount
    ) {}
    public record CounterpartyObligationDto(
            UUID id, UUID contractId, String contractNumber, String contractTitle,
            String title, String obligationType, String assignedToName, LocalDate dueDate,
            String status, String priority, int progressPercent
    ) {}
    public record CounterpartyRiskDto(
            long overdueObligationsCount, long unsignedPendingCount,
            long expiringWithoutRenewalPlanCount, String overallRiskLevel, List<String> alerts
    ) {}
    public record CounterpartyActivityDto(
            UUID id, String action, String entityType, UUID entityId,
            String entityLabel, String actorName, Instant createdAt
    ) {}
    public record CounterpartyWorkspaceDto(
            CounterpartyDetailDto counterparty,
            List<CurrencyTotalDto> totalsByCurrency,
            List<CounterpartyContractDto> contracts,
            List<CounterpartyObligationDto> openObligations,
            List<CounterpartyContractDto> expiringSoonContracts,
            CounterpartyRiskDto riskIndicators,
            List<CounterpartyActivityDto> activityTimeline
    ) {}
}
