package com.signatory.renewal;

import com.signatory.approval.ApprovalService;
import com.signatory.audit.AuditLogService;
import com.signatory.common.BusinessException;
import com.signatory.common.PageResponse;
import com.signatory.common.ResourceNotFoundException;
import com.signatory.common.WorkspaceCacheService;
import com.signatory.contract.Contract;
import com.signatory.contract.ContractRepository;
import com.signatory.email.EmailService;
import com.signatory.integration.AutomationWebhookService;
import com.signatory.notification.NotificationService;
import com.signatory.obligation.ObligationRepository;
import com.signatory.security.SecurityUtils;
import com.signatory.security.SystemRlsScope;
import com.signatory.workspace.UserAccount;
import com.signatory.workspace.UserAccountRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class RenewalService {

    private static final Logger log = LoggerFactory.getLogger(RenewalService.class);
    private static final List<Integer> REMINDER_WINDOWS = List.of(90, 60, 30, 7);

    @PersistenceContext
    private EntityManager em;

    private final ContractRepository contractRepository;
    private final ObligationRepository obligationRepository;
    private final RenewalReminderLogRepository reminderLogRepository;
    private final UserAccountRepository userRepository;
    private final NotificationService notificationService;
    private final EmailService emailService;
    private final AuditLogService auditLogService;
    private final WorkspaceCacheService cacheService;
    private final AutomationWebhookService webhookService;
    private final ApprovalService approvalService;

    public RenewalService(
            ContractRepository contractRepository,
            ObligationRepository obligationRepository,
            RenewalReminderLogRepository reminderLogRepository,
            UserAccountRepository userRepository,
            NotificationService notificationService,
            EmailService emailService,
            AuditLogService auditLogService,
            WorkspaceCacheService cacheService,
            AutomationWebhookService webhookService,
            ApprovalService approvalService
    ) {
        this.contractRepository = contractRepository;
        this.obligationRepository = obligationRepository;
        this.reminderLogRepository = reminderLogRepository;
        this.userRepository = userRepository;
        this.notificationService = notificationService;
        this.emailService = emailService;
        this.auditLogService = auditLogService;
        this.cacheService = cacheService;
        this.webhookService = webhookService;
        this.approvalService = approvalService;
    }

    @Transactional(readOnly = true)
    @SuppressWarnings("unchecked")
    public RenewalBundleDto listRenewals(String window, String query, int page, int size) {
        UUID companyId = SecurityUtils.currentCompanyId();
        int safeSize = Math.min(Math.max(size, 1), 100);
        int safePage = Math.max(page, 0);

        String windowFilter = switch (window != null ? window.toUpperCase() : "ALL") {
            case "30" -> "AND COALESCE(c.renewal_date, c.expiry_date) BETWEEN CURRENT_DATE AND CURRENT_DATE + 30";
            case "60" -> "AND COALESCE(c.renewal_date, c.expiry_date) BETWEEN CURRENT_DATE AND CURRENT_DATE + 60";
            case "90" -> "AND COALESCE(c.renewal_date, c.expiry_date) BETWEEN CURRENT_DATE AND CURRENT_DATE + 90";
            case "NOTICE" -> "AND (COALESCE(c.renewal_date, c.expiry_date) - c.notice_period_days) <= CURRENT_DATE AND COALESCE(c.renewal_date, c.expiry_date) >= CURRENT_DATE";
            case "EXPIRED" -> "AND COALESCE(c.expiry_date, c.renewal_date) < CURRENT_DATE";
            default -> "";
        };

        String searchClause = (query != null && !query.isBlank())
                ? "AND (c.title ILIKE :q OR c.contract_number ILIKE :q OR COALESCE(cp.name, '') ILIKE :q)"
                : "";

        String sql = """
                SELECT c.id,
                       c.contract_number,
                       c.title,
                       COALESCE(cp.name, 'Unassigned') AS counterparty_name,
                       u.full_name AS owner_name,
                       c.status,
                       c.renewal_type,
                       c.contract_value,
                       c.currency,
                       c.expiry_date,
                       c.renewal_date,
                       c.notice_period_days,
                       (COALESCE(c.renewal_date, c.expiry_date) - c.notice_period_days) AS notice_deadline,
                       (COALESCE(c.renewal_date, c.expiry_date) - CURRENT_DATE) AS days_remaining
                FROM contracts c
                LEFT JOIN counterparties cp ON cp.id = c.counterparty_id
                JOIN users u ON u.id = c.owner_id
                WHERE c.company_id = :companyId
                  AND c.deleted_at IS NULL
                  AND c.archived_at IS NULL
                  AND (c.expiry_date IS NOT NULL OR c.renewal_date IS NOT NULL)
                  %s
                  %s
                ORDER BY COALESCE(c.renewal_date, c.expiry_date) ASC
                """.formatted(windowFilter, searchClause);

        String countSql = """
                SELECT COUNT(*)
                FROM contracts c
                LEFT JOIN counterparties cp ON cp.id = c.counterparty_id
                WHERE c.company_id = :companyId
                  AND c.deleted_at IS NULL
                  AND c.archived_at IS NULL
                  AND (c.expiry_date IS NOT NULL OR c.renewal_date IS NOT NULL)
                  %s
                  %s
                """.formatted(windowFilter, searchClause);

        var dataQuery = em.createNativeQuery(sql)
                .setParameter("companyId", companyId)
                .setFirstResult(safePage * safeSize)
                .setMaxResults(safeSize);

        var countQuery = em.createNativeQuery(countSql)
                .setParameter("companyId", companyId);

        if (!searchClause.isEmpty()) {
            String q = "%" + query.trim() + "%";
            dataQuery.setParameter("q", q);
            countQuery.setParameter("q", q);
        }

        List<Object[]> rows = dataQuery.getResultList();
        long total = ((Number) countQuery.getSingleResult()).longValue();

        List<RenewalItemDto> items = rows.stream().map(r -> new RenewalItemDto(
                (UUID) r[0],
                (String) r[1],
                (String) r[2],
                (String) r[3],
                (String) r[4],
                (String) r[5],
                (String) r[6],
                (BigDecimal) r[7],
                (String) r[8],
                toLocalDate(r[9]),
                toLocalDate(r[10]),
                ((Number) r[11]).intValue(),
                toLocalDate(r[12]),
                ((Number) r[13]).intValue()
        )).toList();

        Object[] statsRow = (Object[]) em.createNativeQuery("""
                SELECT
                    COUNT(*) FILTER (WHERE COALESCE(renewal_date, expiry_date) BETWEEN CURRENT_DATE AND CURRENT_DATE + 30) AS within30,
                    COUNT(*) FILTER (WHERE COALESCE(renewal_date, expiry_date) BETWEEN CURRENT_DATE AND CURRENT_DATE + 90) AS within90,
                    COUNT(*) FILTER (WHERE (COALESCE(renewal_date, expiry_date) - notice_period_days) <= CURRENT_DATE AND COALESCE(renewal_date, expiry_date) >= CURRENT_DATE) AS inNotice,
                    COUNT(*) FILTER (WHERE COALESCE(expiry_date, renewal_date) < CURRENT_DATE) AS expiredCount,
                    COALESCE(SUM(contract_value) FILTER (WHERE COALESCE(renewal_date, expiry_date) BETWEEN CURRENT_DATE AND CURRENT_DATE + 90), 0) AS valueAtRenewal90
                FROM contracts
                WHERE company_id = :companyId
                  AND deleted_at IS NULL
                  AND archived_at IS NULL
                  AND (expiry_date IS NOT NULL OR renewal_date IS NOT NULL)
                """)
                .setParameter("companyId", companyId)
                .getSingleResult();

        RenewalStatsDto stats = new RenewalStatsDto(
                ((Number) statsRow[0]).longValue(),
                ((Number) statsRow[1]).longValue(),
                ((Number) statsRow[2]).longValue(),
                ((Number) statsRow[3]).longValue(),
                (BigDecimal) statsRow[4]
        );

        Page<RenewalItemDto> pageObj = new PageImpl<>(items, PageRequest.of(safePage, safeSize), total);
        return new RenewalBundleDto(stats, PageResponse.from(pageObj));
    }

    @Transactional
    public void renewContract(UUID contractId, RenewContractRequest req) {
        SecurityUtils.requireAnyRole("ADMIN", "LEGAL_MANAGER", "EMPLOYEE");
        UUID companyId = SecurityUtils.currentCompanyId();

        Contract contract = contractRepository.findByIdAndCompanyId(contractId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Contract not found."));

        if (req.newExpiryDate().isBefore(LocalDate.now())) {
            throw new BusinessException("New expiry date must be in the future.");
        }

        contract.setEffectiveDate(req.newEffectiveDate() != null ? req.newEffectiveDate() : LocalDate.now());
        contract.setExpiryDate(req.newExpiryDate());
        contract.setRenewalDate(req.newRenewalDate() != null ? req.newRenewalDate() : req.newExpiryDate());
        if (req.newContractValue() != null) {
            contract.setContractValue(req.newContractValue());
        }
        contract.setStatus("ACTIVE");
        contractRepository.save(contract);

        auditLogService.recordCurrent("CONTRACT_RENEWED", "CONTRACT", contract.getId(),
                contract.getContractNumber() + " — " + contract.getTitle(),
                Map.of("newExpiryDate", contract.getExpiryDate().toString()));
        cacheService.evictCompany(companyId);
    }

    @Scheduled(cron = "${app.renewal.reminder-cron:0 0 8 * * *}")
    @SystemRlsScope
    @Transactional
    public void processDailyLifecycleAndReminders() {
        LocalDate today = LocalDate.now();
        Instant now = Instant.now();

        int overdueObligations = obligationRepository.markOverdue(today, now);

        int expiredContracts = em.createNativeQuery("""
                UPDATE contracts
                SET status = 'EXPIRED', updated_at = NOW()
                WHERE deleted_at IS NULL
                  AND archived_at IS NULL
                  AND status IN ('ACTIVE', 'EXPIRING_SOON', 'APPROVED')
                  AND expiry_date IS NOT NULL
                  AND expiry_date < CURRENT_DATE
                """).executeUpdate();

        int expiringSoonContracts = em.createNativeQuery("""
                UPDATE contracts
                SET status = 'EXPIRING_SOON', updated_at = NOW()
                WHERE deleted_at IS NULL
                  AND archived_at IS NULL
                  AND status IN ('ACTIVE', 'APPROVED')
                  AND COALESCE(renewal_date, expiry_date) IS NOT NULL
                  AND COALESCE(renewal_date, expiry_date) >= CURRENT_DATE
                  AND (
                       COALESCE(renewal_date, expiry_date) <= CURRENT_DATE + 30
                       OR (COALESCE(renewal_date, expiry_date) - notice_period_days) <= CURRENT_DATE
                  )
                """).executeUpdate();

        int expiredSignatures = em.createNativeQuery("""
                UPDATE signature_requests
                SET status = 'EXPIRED', updated_at = NOW()
                WHERE status = 'PENDING' AND expires_at < NOW()
                """).executeUpdate();

        int expiredInvitations = em.createNativeQuery("""
                UPDATE workspace_invitations
                SET status = 'EXPIRED'
                WHERE status = 'PENDING' AND expires_at < NOW()
                """).executeUpdate();

        @SuppressWarnings("unchecked")
        List<Object[]> candidates = em.createNativeQuery("""
                SELECT c.id, c.company_id, c.contract_number, c.title,
                       COALESCE(cp.name, 'Unassigned') AS counterparty_name,
                       u.id AS owner_id, u.email AS owner_email, u.full_name AS owner_name,
                       COALESCE(c.renewal_date, c.expiry_date) AS target_date,
                       c.renewal_type
                FROM contracts c
                LEFT JOIN counterparties cp ON cp.id = c.counterparty_id
                JOIN users u ON u.id = c.owner_id
                WHERE c.deleted_at IS NULL
                  AND c.archived_at IS NULL
                  AND c.status IN ('ACTIVE', 'EXPIRING_SOON', 'APPROVED')
                  AND u.status = 'ACTIVE'
                  AND COALESCE(c.renewal_date, c.expiry_date) BETWEEN CURRENT_DATE AND CURRENT_DATE + 90
                """).getResultList();

        int remindersSent = 0;
        for (Object[] row : candidates) {
            UUID contractId = (UUID) row[0];
            UUID companyId = (UUID) row[1];
            String contractNumber = (String) row[2];
            String title = (String) row[3];
            String counterparty = (String) row[4];
            UUID ownerId = (UUID) row[5];
            String ownerEmail = (String) row[6];
            String ownerName = (String) row[7];
            LocalDate targetDate = toLocalDate(row[8]);
            String renewalType = (String) row[9];

            if (targetDate == null) continue;
            int daysRemaining = (int) ChronoUnit.DAYS.between(today, targetDate);

            Integer matchedWindow = REMINDER_WINDOWS.stream()
                    .filter(w -> daysRemaining <= w)
                    .min(Integer::compareTo)
                    .orElse(null);

            if (matchedWindow == null) continue;

            // Skip snoozed contracts unless this is the final 7-day unacknowledged window
            if (matchedWindow > 7 && reminderLogRepository.isCurrentlySnoozed(contractId, today)) {
                continue;
            }

            boolean priorUnack = reminderLogRepository.hasUnacknowledgedPriorAlert(contractId, matchedWindow);
            boolean escalate = matchedWindow <= 7 || priorUnack;
            short escLevel = (short) (matchedWindow <= 7 ? 2 : (priorUnack ? 1 : 0));

            String reminderType = "AUTO_RENEW".equals(renewalType) ? "Renewal" : "Expiry";

            if (dispatchReminderIfNew(companyId, contractId, matchedWindow, targetDate, ownerId,
                    ownerEmail, ownerName, contractNumber, title, counterparty, daysRemaining, reminderType, escLevel)) {
                remindersSent++;
            }

            // Escalate to all active company Admins at 7-day cutoff or when prior alerts were ignored
            if (escalate) {
                List<UserAccount> admins = userRepository.findByCompanyIdAndRoleAndStatus(companyId, "ADMIN", "ACTIVE");
                for (UserAccount admin : admins) {
                    if (admin.getId().equals(ownerId)) continue;
                    if (dispatchReminderIfNew(companyId, contractId, matchedWindow, targetDate, admin.getId(),
                            admin.getEmail(), admin.getFullName(), contractNumber, title, counterparty,
                            daysRemaining, reminderType + " [ESCALATION]", escLevel)) {
                        remindersSent++;
                    }
                }
            }
        }

        if (overdueObligations > 0 || expiredContracts > 0 || expiringSoonContracts > 0 || remindersSent > 0 || expiredSignatures > 0 || expiredInvitations > 0) {
            log.info("Lifecycle sweep: overdueObligations={}, expired={}, expiringSoon={}, expiredSigs={}, expiredInvites={}, remindersSent={}",
                    overdueObligations, expiredContracts, expiringSoonContracts, expiredSignatures, expiredInvitations, remindersSent);
        }

        approvalService.sweepBreachedSlas(null);

        // Purge expired auth tokens so auth tables and indexes stay compact
        em.createNativeQuery("DELETE FROM refresh_tokens WHERE expires_at < NOW() - INTERVAL '1 day'").executeUpdate();
        em.createNativeQuery("DELETE FROM email_verification_tokens WHERE expires_at < NOW() - INTERVAL '1 day'").executeUpdate();
        em.createNativeQuery("DELETE FROM password_reset_tokens WHERE expires_at < NOW() - INTERVAL '1 day'").executeUpdate();
    }

    private boolean dispatchReminderIfNew(
            UUID companyId,
            UUID contractId,
            int matchedWindow,
            LocalDate targetDate,
            UUID recipientUserId,
            String recipientEmail,
            String recipientName,
            String contractNumber,
            String title,
            String counterparty,
            int daysRemaining,
            String reminderType,
            short escalationLevel
    ) {
        boolean alreadySent = reminderLogRepository
                .existsByContractIdAndReminderWindowDaysAndTargetDateAndRecipientEmail(
                        contractId, matchedWindow, targetDate, recipientEmail
                );
        if (alreadySent) {
            return false;
        }

        RenewalReminderLog logEntry = new RenewalReminderLog();
        logEntry.setCompanyId(companyId);
        logEntry.setContractId(contractId);
        logEntry.setReminderWindowDays(matchedWindow);
        logEntry.setTargetDate(targetDate);
        logEntry.setRecipientEmail(recipientEmail);
        logEntry.setEscalationLevel(escalationLevel);
        logEntry.setChannel("BOTH");
        logEntry.setStatus("SENT");
        reminderLogRepository.save(logEntry);

        String prefix = escalationLevel > 0 ? "ESCALATION (" + matchedWindow + "d): " : matchedWindow + "-day ";
        notificationService.notifyUser(
                companyId, recipientUserId, "RENEWAL",
                prefix + reminderType + " · " + contractNumber,
                "\"" + title + "\" reaches its " + reminderType.toLowerCase() + " date on " + targetDate + " (" + daysRemaining + " days).",
                "CONTRACT", contractId
        );

        emailService.sendRenewalOrExpiryReminder(
                recipientEmail, recipientName, contractNumber, title, counterparty, targetDate, daysRemaining, reminderType
        );
        webhookService.emitEvent(companyId, "contract.expiring", Map.of(
                "contractId", contractId.toString(),
                "contractNumber", contractNumber,
                "title", title,
                "targetDate", targetDate.toString(),
                "daysRemaining", daysRemaining,
                "reminderType", reminderType,
                "escalationLevel", escalationLevel
        ));
        return true;
    }

    @Transactional(readOnly = true)
    @SuppressWarnings("unchecked")
    public List<RenewalAlertDto> listAlerts(UUID contractId) {
        UUID companyId = SecurityUtils.currentCompanyId();
        List<RenewalReminderLog> logs = contractId != null
                ? reminderLogRepository.findByCompanyIdAndContractIdOrderBySentAtDesc(companyId, contractId)
                : reminderLogRepository.findTop100ByCompanyIdOrderBySentAtDesc(companyId);

        if (logs.isEmpty()) return List.of();

        List<Object[]> cRows = em.createNativeQuery("""
                SELECT id, contract_number, title FROM contracts
                WHERE company_id = :cid AND deleted_at IS NULL
                """).setParameter("cid", companyId).getResultList();
        java.util.Map<UUID, String[]> cMap = new java.util.HashMap<>();
        for (Object[] r : cRows) {
            cMap.put((UUID) r[0], new String[]{(String) r[1], (String) r[2]});
        }

        return logs.stream().map(l -> {
            String[] info = cMap.getOrDefault(l.getContractId(), new String[]{"CTR", "Contract"});
            return new RenewalAlertDto(
                    l.getId(), l.getContractId(), info[0], info[1],
                    l.getReminderWindowDays(), l.getTargetDate(), l.getRecipientEmail(),
                    l.getEscalationLevel(), l.getChannel(), l.getStatus(),
                    l.getSnoozedUntil(), l.getAckNote(), l.getAcknowledgedAt(), l.getSentAt()
            );
        }).toList();
    }

    @Transactional
    public RenewalAlertDto acknowledgeAlert(UUID alertId, String note) {
        SecurityUtils.requireAnyRole("ADMIN", "LEGAL_MANAGER", "EMPLOYEE", "APPROVER");
        UUID companyId = SecurityUtils.currentCompanyId();
        RenewalReminderLog alert = reminderLogRepository.findByIdAndCompanyId(alertId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Renewal alert not found."));
        alert.setStatus("ACKNOWLEDGED");
        alert.setAcknowledgedBy(SecurityUtils.currentUserId());
        alert.setAcknowledgedAt(Instant.now());
        alert.setAckNote(note != null && !note.isBlank() ? note.trim() : null);
        reminderLogRepository.save(alert);

        auditLogService.recordCurrent("RENEWAL_ALERT_ACKNOWLEDGED", "CONTRACT", alert.getContractId(),
                alert.getReminderWindowDays() + "d alert -> " + alert.getRecipientEmail(),
                Map.of("alertId", alert.getId().toString(), "note", alert.getAckNote() != null ? alert.getAckNote() : ""));
        return listAlerts(alert.getContractId()).stream()
                .filter(a -> a.id().equals(alertId)).findFirst().orElseThrow();
    }

    @Transactional
    public RenewalAlertDto snoozeAlert(UUID alertId, int snoozeDays, String note) {
        SecurityUtils.requireAnyRole("ADMIN", "LEGAL_MANAGER", "EMPLOYEE");
        UUID companyId = SecurityUtils.currentCompanyId();
        RenewalReminderLog alert = reminderLogRepository.findByIdAndCompanyId(alertId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Renewal alert not found."));
        int clampedDays = Math.max(1, Math.min(snoozeDays, 30));
        LocalDate until = LocalDate.now().plusDays(clampedDays);
        alert.setStatus("SNOOZED");
        alert.setSnoozedUntil(until);
        alert.setAcknowledgedBy(SecurityUtils.currentUserId());
        alert.setAcknowledgedAt(Instant.now());
        alert.setAckNote(note != null && !note.isBlank() ? note.trim() : "Snoozed " + clampedDays + " days");
        reminderLogRepository.save(alert);

        auditLogService.recordCurrent("RENEWAL_ALERT_SNOOZED", "CONTRACT", alert.getContractId(),
                alert.getReminderWindowDays() + "d alert snoozed until " + until,
                Map.of("alertId", alert.getId().toString(), "snoozeDays", clampedDays));
        return listAlerts(alert.getContractId()).stream()
                .filter(a -> a.id().equals(alertId)).findFirst().orElseThrow();
    }

    private LocalDate toLocalDate(Object val) {
        if (val == null) return null;
        if (val instanceof LocalDate ld) return ld;
        if (val instanceof java.sql.Date sd) return sd.toLocalDate();
        return LocalDate.parse(val.toString());
    }

    public record RenewContractRequest(
            LocalDate newEffectiveDate,
            @NotNull LocalDate newExpiryDate,
            LocalDate newRenewalDate,
            BigDecimal newContractValue
    ) {}

    public record RenewalStatsDto(
            long within30Days,
            long within90Days,
            long inNoticePeriod,
            long expiredCount,
            BigDecimal valueAtRenewal90
    ) {}

    public record RenewalItemDto(
            UUID contractId,
            String contractNumber,
            String title,
            String counterpartyName,
            String ownerName,
            String status,
            String renewalType,
            BigDecimal contractValue,
            String currency,
            LocalDate expiryDate,
            LocalDate renewalDate,
            int noticePeriodDays,
            LocalDate noticeDeadline,
            int daysRemaining
    ) {}

    public record RenewalBundleDto(RenewalStatsDto stats, PageResponse<RenewalItemDto> renewals) {}

    public record AcknowledgeAlertRequest(@Size(max = 500) String note) {}
    public record SnoozeAlertRequest(@Min(1) @Max(30) int snoozeDays, @Size(max = 500) String note) {}
    public record RenewalAlertDto(
            UUID id, UUID contractId, String contractNumber, String contractTitle,
            int reminderWindowDays, LocalDate targetDate, String recipientEmail,
            short escalationLevel, String channel, String status,
            LocalDate snoozedUntil, String ackNote, Instant acknowledgedAt, Instant sentAt
    ) {}
}
