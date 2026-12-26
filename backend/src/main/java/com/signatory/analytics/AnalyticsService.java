package com.signatory.analytics;

import com.signatory.common.CsvUtils;
import com.signatory.common.WorkspaceCacheService;
import com.signatory.security.SecurityUtils;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@Service
public class AnalyticsService {

    private static final long CACHE_TTL_MS = 60_000L;

    @PersistenceContext
    private EntityManager em;

    private final WorkspaceCacheService cacheService;

    public AnalyticsService(WorkspaceCacheService cacheService) {
        this.cacheService = cacheService;
    }

    @Transactional(readOnly = true)
    @Cacheable(
            cacheNames = "analyticsReports",
            key = "T(com.signatory.security.SecurityUtils).currentCompanyId().toString() + ':analytics'"
    )
    public AnalyticsResponse getReport() {
        return computeReport(SecurityUtils.currentCompanyId());
    }

    @SuppressWarnings("unchecked")
    private AnalyticsResponse computeReport(UUID companyId) {

        List<CategoryStat> byStatus = em.createNativeQuery("""
                SELECT status, COUNT(*) AS cnt, COALESCE(SUM(contract_value), 0) AS total_val
                FROM contracts
                WHERE company_id = :companyId AND deleted_at IS NULL
                GROUP BY status
                ORDER BY cnt DESC
                """)
                .setParameter("companyId", companyId)
                .getResultList()
                .stream()
                .map(r -> toCategoryStat((Object[]) r))
                .toList();

        List<CategoryStat> byType = em.createNativeQuery("""
                SELECT contract_type, COUNT(*) AS cnt, COALESCE(SUM(contract_value), 0) AS total_val
                FROM contracts
                WHERE company_id = :companyId AND deleted_at IS NULL AND archived_at IS NULL
                GROUP BY contract_type
                ORDER BY total_val DESC, cnt DESC
                """)
                .setParameter("companyId", companyId)
                .getResultList()
                .stream()
                .map(r -> toCategoryStat((Object[]) r))
                .toList();

        List<CounterpartyValueStat> topCounterparties = em.createNativeQuery("""
                SELECT cp.name, cp.type, cp.risk_rating,
                       COUNT(c.id) AS contract_count,
                       COALESCE(SUM(c.contract_value), 0) AS total_value
                FROM counterparties cp
                JOIN contracts c ON c.counterparty_id = cp.id AND c.company_id = cp.company_id AND c.deleted_at IS NULL
                WHERE cp.company_id = :companyId AND c.archived_at IS NULL
                GROUP BY cp.id, cp.name, cp.type, cp.risk_rating
                ORDER BY total_value DESC
                LIMIT 8
                """)
                .setParameter("companyId", companyId)
                .getResultList()
                .stream()
                .map(r -> {
                    Object[] row = (Object[]) r;
                    return new CounterpartyValueStat(
                            (String) row[0], (String) row[1], (String) row[2],
                            ((Number) row[3]).longValue(), (BigDecimal) row[4]
                    );
                })
                .toList();

        List<MonthlyExpiryStat> expiryForecast = em.createNativeQuery("""
                SELECT TO_CHAR(m.month_start, 'Mon YYYY') AS month_label,
                       COUNT(c.id) AS contract_count,
                       COALESCE(SUM(c.contract_value), 0) AS total_value
                FROM generate_series(
                    DATE_TRUNC('month', CURRENT_DATE),
                    DATE_TRUNC('month', CURRENT_DATE) + INTERVAL '5 months',
                    INTERVAL '1 month'
                ) m(month_start)
                LEFT JOIN contracts c
                  ON c.company_id = :companyId
                 AND c.deleted_at IS NULL
                 AND c.archived_at IS NULL
                 AND COALESCE(c.renewal_date, c.expiry_date) IS NOT NULL
                 AND DATE_TRUNC('month', COALESCE(c.renewal_date, c.expiry_date)) = m.month_start
                GROUP BY m.month_start
                ORDER BY m.month_start ASC
                """)
                .setParameter("companyId", companyId)
                .getResultList()
                .stream()
                .map(r -> {
                    Object[] row = (Object[]) r;
                    return new MonthlyExpiryStat(
                            (String) row[0],
                            ((Number) row[1]).longValue(),
                            (BigDecimal) row[2]
                    );
                })
                .toList();

        List<ObligationHealthStat> obligationsByPriority = em.createNativeQuery("""
                SELECT priority,
                       COUNT(*) AS total_cnt,
                       COUNT(*) FILTER (WHERE status = 'COMPLETED') AS completed_cnt,
                       COUNT(*) FILTER (WHERE status = 'OVERDUE' OR (status IN ('OPEN', 'IN_PROGRESS') AND due_date < CURRENT_DATE)) AS overdue_cnt
                FROM obligations
                WHERE company_id = :companyId
                GROUP BY priority
                ORDER BY CASE priority
                    WHEN 'CRITICAL' THEN 1
                    WHEN 'HIGH' THEN 2
                    WHEN 'MEDIUM' THEN 3
                    ELSE 4 END
                """)
                .setParameter("companyId", companyId)
                .getResultList()
                .stream()
                .map(r -> {
                    Object[] row = (Object[]) r;
                    return new ObligationHealthStat(
                            (String) row[0],
                            ((Number) row[1]).longValue(),
                            ((Number) row[2]).longValue(),
                            ((Number) row[3]).longValue()
                    );
                })
                .toList();

        Object[] slaRow = (Object[]) em.createNativeQuery("""
                SELECT
                    COALESCE(ROUND(AVG(EXTRACT(EPOCH FROM (decided_at - created_at)) / 3600.0)
                        FILTER (WHERE decided_at IS NOT NULL), 1), 0) AS avg_hours,
                    COUNT(*) FILTER (WHERE status = 'APPROVED') AS approved_cnt,
                    COUNT(*) FILTER (WHERE status = 'APPROVED' AND (due_date IS NULL OR decided_at::date <= due_date)) AS on_time_cnt,
                    COUNT(*) FILTER (WHERE status = 'PENDING') AS pending_cnt
                FROM contract_approvals
                WHERE company_id = :companyId
                """)
                .setParameter("companyId", companyId)
                .getSingleResult();

        ApprovalSlaStat approvalSla = new ApprovalSlaStat(
                ((Number) slaRow[0]).doubleValue(),
                ((Number) slaRow[1]).longValue(),
                ((Number) slaRow[2]).longValue(),
                ((Number) slaRow[3]).longValue()
        );

        return new AnalyticsResponse(byStatus, byType, topCounterparties, expiryForecast, obligationsByPriority, approvalSla);
    }

    @Transactional(readOnly = true)
    @SuppressWarnings("unchecked")
    public List<java.util.Map<String, Object>> exportContractsJson() {
        UUID companyId = SecurityUtils.currentCompanyId();
        List<Object[]> rows = em.createNativeQuery("""
                SELECT c.id, c.contract_number, c.title, COALESCE(cp.name, 'Unassigned'),
                       u.full_name, c.contract_type, c.status,
                       c.contract_value, c.currency, c.effective_date,
                       c.expiry_date, c.renewal_date, c.renewal_type,
                       c.notice_period_days, c.department
                FROM contracts c
                LEFT JOIN counterparties cp ON cp.id = c.counterparty_id
                JOIN users u ON u.id = c.owner_id
                WHERE c.company_id = :companyId AND c.deleted_at IS NULL
                ORDER BY c.updated_at DESC
                """)
                .setParameter("companyId", companyId)
                .getResultList();

        return rows.stream().map(r -> {
            java.util.Map<String, Object> m = new java.util.LinkedHashMap<>();
            m.put("id", r[0]);
            m.put("contractNumber", r[1]);
            m.put("title", r[2]);
            m.put("counterparty", r[3]);
            m.put("owner", r[4]);
            m.put("type", r[5]);
            m.put("status", r[6]);
            m.put("value", r[7]);
            m.put("currency", r[8]);
            m.put("effectiveDate", r[9]);
            m.put("expiryDate", r[10]);
            m.put("renewalDate", r[11]);
            m.put("renewalType", r[12]);
            m.put("noticeDays", r[13]);
            m.put("department", r[14]);
            return m;
        }).toList();
    }

    @Transactional(readOnly = true)
    @SuppressWarnings("unchecked")
    public String exportContractsCsv() {
        UUID companyId = SecurityUtils.currentCompanyId();
        List<Object[]> rows = em.createNativeQuery("""
                SELECT c.contract_number, c.title, COALESCE(cp.name, 'Unassigned'),
                       u.full_name, c.contract_type, c.status,
                       c.contract_value, c.currency, c.effective_date,
                       c.expiry_date, c.renewal_date, c.renewal_type,
                       c.notice_period_days, c.department
                FROM contracts c
                LEFT JOIN counterparties cp ON cp.id = c.counterparty_id
                JOIN users u ON u.id = c.owner_id
                WHERE c.company_id = :companyId AND c.deleted_at IS NULL
                ORDER BY c.updated_at DESC
                """)
                .setParameter("companyId", companyId)
                .getResultList();

        StringBuilder sb = new StringBuilder();
        sb.append("Contract Number,Title,Counterparty,Owner,Type,Status,Value,Currency,Effective Date,Expiry Date,Renewal Date,Renewal Type,Notice Days,Department\n");
        for (Object[] r : rows) {
            for (int i = 0; i < r.length; i++) {
                if (i > 0) sb.append(',');
                sb.append(csvCell(r[i]));
            }
            sb.append('\n');
        }
        return sb.toString();
    }

    private String csvCell(Object val) {
        return CsvUtils.escapeCell(val);
    }

    /** Computes enterprise risk posture across expiring renewals, overdue obligations, pending signatures, approvals, and high-risk clauses. */
    @Transactional(readOnly = true)
    @Cacheable(
            cacheNames = "riskDashboard",
            key = "T(com.signatory.security.SecurityUtils).currentCompanyId().toString() + ':risk_dashboard'"
    )
    @SuppressWarnings("unchecked")
    public RiskDashboardDto getRiskDashboard() {
        UUID companyId = SecurityUtils.currentCompanyId();
        {
            List<Object[]> expRows = em.createNativeQuery("""
                    SELECT c.id, c.contract_number, c.title, COALESCE(cp.name, 'Unassigned'),
                           COALESCE(c.renewal_date, c.expiry_date) AS target_date,
                           c.contract_value, c.currency, c.renewal_type
                    FROM contracts c
                    LEFT JOIN counterparties cp ON cp.id = c.counterparty_id
                    WHERE c.company_id = :companyId
                      AND c.deleted_at IS NULL
                      AND c.archived_at IS NULL
                      AND c.status IN ('ACTIVE', 'EXPIRING_SOON')
                      AND COALESCE(c.renewal_date, c.expiry_date) IS NOT NULL
                      AND COALESCE(c.renewal_date, c.expiry_date) <= CURRENT_DATE + 60
                      AND c.renewal_type IN ('MANUAL', 'NONE')
                    ORDER BY COALESCE(c.renewal_date, c.expiry_date) ASC
                    LIMIT 8
                    """)
                    .setParameter("companyId", companyId)
                    .getResultList();

            List<RiskContractItem> expiringContracts = expRows.stream().map(r -> new RiskContractItem(
                    (UUID) r[0], (String) r[1], (String) r[2], (String) r[3],
                    r[4] != null ? ((java.sql.Date) r[4]).toLocalDate().toString() : null,
                    (BigDecimal) r[5], (String) r[6], (String) r[7]
            )).toList();

            List<Object[]> obRows = em.createNativeQuery("""
                    SELECT o.id, o.contract_id, c.contract_number, o.title, o.priority, o.due_date, u.full_name
                    FROM obligations o
                    JOIN contracts c ON c.id = o.contract_id AND c.company_id = o.company_id AND c.deleted_at IS NULL
                    JOIN users u ON u.id = o.assigned_to
                    WHERE o.company_id = :companyId
                      AND (o.status = 'OVERDUE' OR (o.status IN ('OPEN', 'IN_PROGRESS') AND o.due_date < CURRENT_DATE))
                    ORDER BY o.due_date ASC
                    LIMIT 8
                    """)
                    .setParameter("companyId", companyId)
                    .getResultList();

            List<RiskObligationItem> overdueObligations = obRows.stream().map(r -> new RiskObligationItem(
                    (UUID) r[0], (UUID) r[1], (String) r[2], (String) r[3], (String) r[4],
                    r[5] != null ? ((java.sql.Date) r[5]).toLocalDate().toString() : null,
                    (String) r[6]
            )).toList();

            List<Object[]> sigRows = em.createNativeQuery("""
                    SELECT sr.id, sr.contract_id, c.contract_number, c.title, sr.signer_name, sr.signer_email, sr.expires_at
                    FROM signature_requests sr
                    JOIN contracts c ON c.id = sr.contract_id AND c.company_id = sr.company_id AND c.deleted_at IS NULL
                    WHERE sr.company_id = :companyId
                      AND sr.status = 'PENDING'
                    ORDER BY sr.expires_at ASC
                    LIMIT 8
                    """)
                    .setParameter("companyId", companyId)
                    .getResultList();

            List<RiskSignatureItem> pendingSignatures = sigRows.stream().map(r -> new RiskSignatureItem(
                    (UUID) r[0], (UUID) r[1], (String) r[2], (String) r[3],
                    (String) r[4], (String) r[5], r[6] != null ? r[6].toString() : null
            )).toList();

            List<Object[]> clauseRows = em.createNativeQuery("""
                    SELECT id, title, category, risk_level, usage_count
                    FROM clause_library
                    WHERE company_id = :companyId AND risk_level IN ('HIGH', 'MEDIUM')
                    ORDER BY CASE WHEN risk_level = 'HIGH' THEN 0 ELSE 1 END, usage_count DESC
                    LIMIT 8
                    """)
                    .setParameter("companyId", companyId)
                    .getResultList();

            List<RiskClauseItem> flaggedClauses = clauseRows.stream().map(r -> new RiskClauseItem(
                    (UUID) r[0], (String) r[1], (String) r[2], (String) r[3], ((Number) r[4]).intValue()
            )).toList();

            long expCount = ((Number) em.createNativeQuery("""
                    SELECT COUNT(*) FROM contracts
                    WHERE company_id = :companyId AND deleted_at IS NULL AND archived_at IS NULL
                      AND status IN ('ACTIVE', 'EXPIRING_SOON')
                      AND COALESCE(renewal_date, expiry_date) <= CURRENT_DATE + 60
                      AND renewal_type IN ('MANUAL', 'NONE')
                    """).setParameter("companyId", companyId).getSingleResult()).longValue();

            long obCount = ((Number) em.createNativeQuery("""
                    SELECT COUNT(*) FROM obligations
                    WHERE company_id = :companyId
                      AND (status = 'OVERDUE' OR (status IN ('OPEN', 'IN_PROGRESS') AND due_date < CURRENT_DATE))
                    """).setParameter("companyId", companyId).getSingleResult()).longValue();

            long sigCount = ((Number) em.createNativeQuery("""
                    SELECT COUNT(*) FROM signature_requests WHERE company_id = :companyId AND status = 'PENDING'
                    """).setParameter("companyId", companyId).getSingleResult()).longValue();

            long highClauseCount = ((Number) em.createNativeQuery("""
                    SELECT COUNT(*) FROM clause_library WHERE company_id = :companyId AND risk_level = 'HIGH'
                    """).setParameter("companyId", companyId).getSingleResult()).longValue();

            long breachedApprovalsCount = ((Number) em.createNativeQuery("""
                    SELECT COUNT(*) FROM contract_approvals
                    WHERE company_id = :companyId AND status = 'PENDING'
                      AND (escalated_at IS NOT NULL OR created_at + (sla_hours || ' hours')::interval < NOW()
                           OR (due_date IS NOT NULL AND due_date < CURRENT_DATE))
                    """).setParameter("companyId", companyId).getSingleResult()).longValue();

            long highRiskCpCount = ((Number) em.createNativeQuery("""
                    SELECT COUNT(*) FROM counterparties WHERE company_id = :companyId AND risk_rating = 'HIGH' AND status = 'ACTIVE'
                    """).setParameter("companyId", companyId).getSingleResult()).longValue();

            long rawRiskScore = Math.min(100L,
                    expCount * 12 + obCount * 14 + sigCount * 6 + breachedApprovalsCount * 15 + highClauseCount * 8 + highRiskCpCount * 10);

            return new RiskDashboardDto(
                    rawRiskScore,
                    expCount,
                    obCount,
                    sigCount,
                    breachedApprovalsCount,
                    highClauseCount,
                    highRiskCpCount,
                    expiringContracts,
                    overdueObligations,
                    pendingSignatures,
                    flaggedClauses
            );
        }
    }

    public record RiskContractItem(UUID id, String contractNumber, String title, String counterpartyName, String targetDate, BigDecimal contractValue, String currency, String renewalType) {}
    public record RiskObligationItem(UUID id, UUID contractId, String contractNumber, String title, String priority, String dueDate, String assigneeName) {}
    public record RiskSignatureItem(UUID id, UUID contractId, String contractNumber, String contractTitle, String signerName, String signerEmail, String expiresAt) {}
    public record RiskClauseItem(UUID id, String title, String category, String riskLevel, int usageCount) {}
    public record RiskDashboardDto(
            long riskIndex,
            long expiringWithoutRenewalPlanCount,
            long overdueObligationsCount,
            long pendingSignaturesCount,
            long breachedApprovalsCount,
            long highRiskClausesCount,
            long highRiskCounterpartiesCount,
            List<RiskContractItem> expiringContracts,
            List<RiskObligationItem> overdueObligations,
            List<RiskSignatureItem> pendingSignatures,
            List<RiskClauseItem> flaggedClauses
    ) {}

    private CategoryStat toCategoryStat(Object[] row) {
        return new CategoryStat((String) row[0], ((Number) row[1]).longValue(), (BigDecimal) row[2]);
    }

    public record CategoryStat(String label, long count, BigDecimal totalValue) {}
    public record CounterpartyValueStat(String name, String type, String riskRating, long contractCount, BigDecimal totalValue) {}
    public record MonthlyExpiryStat(String monthLabel, long contractCount, BigDecimal totalValue) {}
    public record ObligationHealthStat(String priority, long totalCount, long completedCount, long overdueCount) {}
    public record ApprovalSlaStat(double avgCycleHours, long approvedCount, long onTimeCount, long pendingCount) {}

    public record AnalyticsResponse(
            List<CategoryStat> contractsByStatus,
            List<CategoryStat> contractsByType,
            List<CounterpartyValueStat> topCounterparties,
            List<MonthlyExpiryStat> expiryForecast,
            List<ObligationHealthStat> obligationsByPriority,
            ApprovalSlaStat approvalSla
    ) {}
}
