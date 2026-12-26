package com.signatory.dashboard;

import com.signatory.common.WorkspaceCacheService;
import com.signatory.security.SecurityUtils;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.*;

@Service
public class DashboardService {

    private static final DateTimeFormatter SHORT_DAY_FMT = DateTimeFormatter.ofPattern("d MMM");
    private static final DateTimeFormatter DOW_FMT = DateTimeFormatter.ofPattern("EEE d");
    private static final long CACHE_TTL_MS = 30_000L;

    @PersistenceContext
    private EntityManager em;

    private final WorkspaceCacheService cacheService;

    public DashboardService(WorkspaceCacheService cacheService) {
        this.cacheService = cacheService;
    }

    @Transactional(readOnly = true)
    @Cacheable(
            cacheNames = "dashboardSummary",
            key = "T(com.signatory.security.SecurityUtils).currentCompanyId().toString() + ':dashboard'"
    )
    public DashboardResponse getDashboard() {
        return computeDashboard(SecurityUtils.currentCompanyId());
    }

    @SuppressWarnings("unchecked")
    private DashboardResponse computeDashboard(UUID companyId) {
        LocalDate today = LocalDate.now();

        // Single-roundtrip CTE aggregating contracts, approvals, and obligations KPIs
        Object[] kpiRow = (Object[]) em.createNativeQuery("""
                WITH cs AS (
                    SELECT
                        COUNT(*) FILTER (WHERE archived_at IS NULL) AS total_live,
                        COUNT(*) FILTER (WHERE status = 'ACTIVE') AS active_count,
                        COUNT(*) FILTER (WHERE status = 'PENDING_APPROVAL') AS pending_approval_count,
                        COUNT(*) FILTER (WHERE status = 'EXPIRING_SOON') AS expiring_soon_count,
                        COUNT(*) FILTER (WHERE status = 'EXPIRED') AS expired_count,
                        COALESCE(SUM(contract_value) FILTER (WHERE archived_at IS NULL AND status NOT IN ('EXPIRED', 'TERMINATED', 'ARCHIVED')), 0) AS active_value,
                        COUNT(*) FILTER (WHERE archived_at IS NULL AND COALESCE(renewal_date, expiry_date) BETWEEN CURRENT_DATE AND CURRENT_DATE + 7) AS renewals_week
                    FROM contracts
                    WHERE company_id = :companyId AND deleted_at IS NULL
                ),
                aps AS (
                    SELECT
                        COUNT(*) FILTER (WHERE status = 'APPROVED') AS approved_count,
                        COUNT(*) FILTER (WHERE status = 'PENDING') AS pending_count,
                        COUNT(*) FILTER (WHERE status = 'PENDING' AND due_date IS NOT NULL AND due_date < CURRENT_DATE) AS overdue_approvals,
                        COUNT(*) FILTER (WHERE status = 'PENDING' AND due_date BETWEEN CURRENT_DATE AND CURRENT_DATE + 7) AS due_week_approvals,
                        COUNT(*) FILTER (WHERE status = 'APPROVED' AND (due_date IS NULL OR decided_at::date <= due_date)) AS on_time_approved
                    FROM contract_approvals
                    WHERE company_id = :companyId
                ),
                obs AS (
                    SELECT
                        COUNT(*) AS total_ob,
                        COUNT(*) FILTER (WHERE status = 'COMPLETED') AS completed_ob,
                        COUNT(*) FILTER (WHERE status IN ('OPEN', 'IN_PROGRESS', 'OVERDUE')) AS open_ob,
                        COUNT(*) FILTER (WHERE status = 'OVERDUE' OR (status IN ('OPEN', 'IN_PROGRESS') AND due_date < CURRENT_DATE)) AS overdue_ob,
                        COUNT(*) FILTER (WHERE status IN ('OPEN', 'IN_PROGRESS') AND due_date BETWEEN CURRENT_DATE AND CURRENT_DATE + 7) AS due_week_ob,
                        COUNT(*) FILTER (WHERE status = 'COMPLETED' AND completed_at >= CURRENT_DATE - INTERVAL '7 days') AS completed_week,
                        MIN(due_date) FILTER (WHERE status = 'OVERDUE' OR (status IN ('OPEN', 'IN_PROGRESS') AND due_date < CURRENT_DATE)) AS oldest_overdue_date
                    FROM obligations
                    WHERE company_id = :companyId
                )
                SELECT
                    cs.total_live, cs.active_count, cs.pending_approval_count, cs.expiring_soon_count, cs.expired_count, cs.active_value, cs.renewals_week,
                    aps.approved_count, aps.pending_count, aps.overdue_approvals, aps.due_week_approvals, aps.on_time_approved,
                    obs.total_ob, obs.completed_ob, obs.open_ob, obs.overdue_ob, obs.due_week_ob, obs.completed_week, obs.oldest_overdue_date
                FROM cs, aps, obs
                """)
                .setParameter("companyId", companyId)
                .getSingleResult();

        long totalContracts = num(kpiRow[0]);
        long activeContracts = num(kpiRow[1]);
        long expiringSoon = num(kpiRow[3]);
        long expiredContracts = num(kpiRow[4]);
        BigDecimal activeValue = (BigDecimal) kpiRow[5];
        long renewalsWeek = num(kpiRow[6]);

        long approvedTotal = num(kpiRow[7]);
        long pendingApprovals = num(kpiRow[8]);
        long overdueApprovals = num(kpiRow[9]);
        long dueWeekApprovals = num(kpiRow[10]);
        long onTimeApproved = num(kpiRow[11]);
        int approvalOnTimePct = approvedTotal > 0 ? (int) Math.round((onTimeApproved * 100.0) / approvedTotal) : 100;

        long totalObligations = num(kpiRow[12]);
        long completedObligations = num(kpiRow[13]);
        long openObligations = num(kpiRow[14]);
        long overdueObligations = num(kpiRow[15]);
        long dueWeekObligations = num(kpiRow[16]);
        long completedThisWeek = num(kpiRow[17]);
        LocalDate oldestOverdueDate = toLocalDate(kpiRow[18]);
        int oldestOverdueDays = oldestOverdueDate != null ? (int) Math.max(0, ChronoUnit.DAYS.between(oldestOverdueDate, today)) : 0;

        long dueThisWeekOnTrack = renewalsWeek + dueWeekApprovals + dueWeekObligations;
        long dueThisWeekOverdue = overdueApprovals + overdueObligations;
        long dueThisWeekTotal = dueThisWeekOnTrack + dueThisWeekOverdue;
        long attentionCount = expiredContracts + overdueObligations + overdueApprovals;

        LocalDate chartStart = today.minusDays(4);
        LocalDate chartEnd = today.plusDays(3);

        List<Object[]> completedByDayRows = em.createNativeQuery("""
                SELECT d::date AS day_date,
                       COALESCE(ob_done.cnt, 0) + COALESCE(app_done.cnt, 0) AS completed_cnt,
                       COALESCE(ob_due.cnt, 0) + COALESCE(ren_due.cnt, 0) AS due_cnt
                FROM generate_series(CAST(:startDate AS date), CAST(:endDate AS date), INTERVAL '1 day') d
                LEFT JOIN (
                    SELECT completed_at::date AS dt, COUNT(*) AS cnt
                    FROM obligations
                    WHERE company_id = :companyId AND status = 'COMPLETED' AND completed_at IS NOT NULL
                    GROUP BY completed_at::date
                ) ob_done ON ob_done.dt = d::date
                LEFT JOIN (
                    SELECT decided_at::date AS dt, COUNT(*) AS cnt
                    FROM contract_approvals
                    WHERE company_id = :companyId AND status = 'APPROVED' AND decided_at IS NOT NULL
                    GROUP BY decided_at::date
                ) app_done ON app_done.dt = d::date
                LEFT JOIN (
                    SELECT due_date AS dt, COUNT(*) AS cnt
                    FROM obligations
                    WHERE company_id = :companyId
                    GROUP BY due_date
                ) ob_due ON ob_due.dt = d::date
                LEFT JOIN (
                    SELECT COALESCE(renewal_date, expiry_date) AS dt, COUNT(*) AS cnt
                    FROM contracts
                    WHERE company_id = :companyId AND deleted_at IS NULL AND archived_at IS NULL
                    GROUP BY COALESCE(renewal_date, expiry_date)
                ) ren_due ON ren_due.dt = d::date
                ORDER BY d::date ASC
                """)
                .setParameter("startDate", chartStart)
                .setParameter("endDate", chartEnd)
                .setParameter("companyId", companyId)
                .getResultList();

        List<ActivityPoint> activitySeries = completedByDayRows.stream().map(r -> {
            LocalDate dt = toLocalDate(r[0]);
            return new ActivityPoint(
                    dt != null ? dt.format(SHORT_DAY_FMT) : "",
                    dt != null && dt.equals(today),
                    num(r[2]),
                    num(r[1])
            );
        }).toList();

        List<Object[]> deadlineRows = em.createNativeQuery("""
                SELECT item_type, item_title, owner_name, due_date, item_status, entity_id, contract_id
                FROM (
                    SELECT 'APPROVAL' AS item_type,
                           'Approve · ' || c.title AS item_title,
                           u.full_name AS owner_name,
                           COALESCE(ca.due_date, CURRENT_DATE + 3) AS due_date,
                           'Waiting approval' AS item_status,
                           ca.id AS entity_id,
                           c.id AS contract_id
                    FROM contract_approvals ca
                    JOIN contracts c ON c.id = ca.contract_id AND c.deleted_at IS NULL
                    JOIN users u ON u.id = ca.approver_id
                    WHERE ca.company_id = :companyId AND ca.status = 'PENDING'

                    UNION ALL

                    SELECT 'OBLIGATION' AS item_type,
                           o.title || ' · ' || c.contract_number AS item_title,
                           u.full_name AS owner_name,
                           o.due_date AS due_date,
                           CASE WHEN o.due_date < CURRENT_DATE THEN 'Overdue'
                                WHEN o.status = 'IN_PROGRESS' THEN 'In progress'
                                ELSE 'Open' END AS item_status,
                           o.id AS entity_id,
                           c.id AS contract_id
                    FROM obligations o
                    JOIN contracts c ON c.id = o.contract_id AND c.deleted_at IS NULL
                    JOIN users u ON u.id = o.assigned_to
                    WHERE o.company_id = :companyId AND o.status IN ('OPEN', 'IN_PROGRESS', 'OVERDUE')

                    UNION ALL

                    SELECT 'RENEWAL' AS item_type,
                           'Renewal · ' || c.title AS item_title,
                           u.full_name AS owner_name,
                           COALESCE(c.renewal_date, c.expiry_date) AS due_date,
                           CASE WHEN COALESCE(c.renewal_date, c.expiry_date) < CURRENT_DATE THEN 'Expired'
                                ELSE 'Renewal due' END AS item_status,
                           c.id AS entity_id,
                           c.id AS contract_id
                    FROM contracts c
                    JOIN users u ON u.id = c.owner_id
                    WHERE c.company_id = :companyId
                      AND c.deleted_at IS NULL
                      AND c.archived_at IS NULL
                      AND c.status NOT IN ('EXPIRED', 'TERMINATED', 'ARCHIVED')
                      AND COALESCE(c.renewal_date, c.expiry_date) IS NOT NULL
                      AND COALESCE(c.renewal_date, c.expiry_date) <= CURRENT_DATE + 45
                ) combined
                ORDER BY due_date ASC
                LIMIT 10
                """)
                .setParameter("companyId", companyId)
                .getResultList();

        List<DeadlineItem> deadlines = deadlineRows.stream().map(r -> {
            LocalDate due = toLocalDate(r[3]);
            int delta = due != null ? (int) ChronoUnit.DAYS.between(today, due) : 0;
            return new DeadlineItem(
                    (String) r[0],
                    (String) r[1],
                    (String) r[2],
                    due,
                    (String) r[4],
                    (UUID) r[5],
                    (UUID) r[6],
                    delta
            );
        }).toList();

        List<Object[]> ownerRows = em.createNativeQuery("""
                SELECT u.full_name, COUNT(*) AS cnt
                FROM obligations o
                JOIN users u ON u.id = o.assigned_to
                WHERE o.company_id = :companyId AND o.status IN ('OPEN', 'IN_PROGRESS', 'OVERDUE')
                GROUP BY u.id, u.full_name
                ORDER BY cnt DESC
                LIMIT 3
                """)
                .setParameter("companyId", companyId)
                .getResultList();

        List<AssigneeCount> topAssignees = ownerRows.stream()
                .map(r -> new AssigneeCount((String) r[0], num(r[1])))
                .toList();

        List<DailyBar> dailyProgress = new ArrayList<>();
        for (int offset = 3; offset >= 0; offset--) {
            LocalDate d = today.minusDays(offset);
            String label = offset == 0 ? "Today" : d.format(DOW_FMT);
            long countForDay = activitySeries.stream()
                    .filter(p -> p.dateLabel().equals(d.format(SHORT_DAY_FMT)))
                    .mapToLong(ActivityPoint::completedCount)
                    .findFirst().orElse(0L);
            dailyProgress.add(new DailyBar(label, countForDay, offset == 0));
        }

        double completionPct = totalObligations > 0
                ? Math.round((completedObligations * 1000.0) / totalObligations) / 10.0
                : 100.0;

        String operationalNote = buildOperationalNote(overdueObligations, expiringSoon, pendingApprovals, totalContracts);

        UrgentCallout callout = deadlines.isEmpty() ? null : new UrgentCallout(
                deadlines.get(0).itemType(),
                deadlines.get(0).dueDate() != null && deadlines.get(0).dueDate().isBefore(today)
                        ? "Action overdue!"
                        : "Upcoming deadline",
                deadlines.get(0).title() + " · " + deadlines.get(0).ownerName(),
                deadlines.get(0).contractId()
        );

        return new DashboardResponse(
                new KpiSummary(
                        dueThisWeekTotal, dueThisWeekOverdue, dueThisWeekOnTrack,
                        approvalOnTimePct, approvedTotal, pendingApprovals,
                        activeContracts, totalContracts, activeValue,
                        openObligations, totalObligations, completedObligations,
                        attentionCount, expiredContracts, overdueObligations, oldestOverdueDays, expiringSoon
                ),
                activitySeries,
                operationalNote,
                deadlines.stream().limit(6).toList(),
                new ObligationsBreakdown(completionPct, completedThisWeek, completedObligations, openObligations, topAssignees, dailyProgress),
                deadlines,
                callout
        );
    }

    private String buildOperationalNote(long overdueOb, long expiringSoon, long pendingApprovals, long totalContracts) {
        if (totalContracts == 0) {
            return "Add your first contract or counterparty to populate live lifecycle tracking, deadlines, and obligation metrics.";
        }
        if (overdueOb > 0 || expiringSoon > 0) {
            return String.format("%d obligation(s) are currently overdue, %d agreement(s) are within their renewal/expiry window, and %d approval(s) await sign-off.",
                    overdueOb, expiringSoon, pendingApprovals);
        }
        return String.format("All obligations are on schedule across %d active portfolio agreements, with %d approval(s) in queue.",
                totalContracts, pendingApprovals);
    }

    private long num(Object val) {
        return val == null ? 0L : ((Number) val).longValue();
    }

    private LocalDate toLocalDate(Object val) {
        if (val == null) return null;
        if (val instanceof LocalDate ld) return ld;
        if (val instanceof java.sql.Date sd) return sd.toLocalDate();
        return LocalDate.parse(val.toString());
    }

    public record KpiSummary(
            long dueThisWeekTotal,
            long dueThisWeekOverdue,
            long dueThisWeekOnTrack,
            int approvalOnTimePercent,
            long approvedCount,
            long pendingApprovalCount,
            long activeContractsCount,
            long totalContractsCount,
            BigDecimal activePortfolioValue,
            long openObligationsCount,
            long totalObligationsCount,
            long completedObligationsCount,
            long attentionCount,
            long expiredCount,
            long overdueObligationsCount,
            int oldestOverdueDays,
            long expiringSoonCount
    ) {}

    public record ActivityPoint(String dateLabel, boolean isToday, long dueCount, long completedCount) {}
    public record DeadlineItem(String itemType, String title, String ownerName, LocalDate dueDate, String status, UUID entityId, UUID contractId, int daysDelta) {}
    public record AssigneeCount(String fullName, long count) {}
    public record DailyBar(String label, long count, boolean isToday) {}

    public record ObligationsBreakdown(
            double completionPercent,
            long completedThisWeek,
            long completedCount,
            long outstandingCount,
            List<AssigneeCount> topAssignees,
            List<DailyBar> dailyProgress
    ) {}

    public record UrgentCallout(String itemType, String heading, String description, UUID contractId) {}

    public record DashboardResponse(
            KpiSummary kpis,
            List<ActivityPoint> activitySeries,
            String operationalNote,
            List<DeadlineItem> dueThisWeek,
            ObligationsBreakdown obligations,
            List<DeadlineItem> deadlines,
            UrgentCallout urgentCallout
    ) {}
}
