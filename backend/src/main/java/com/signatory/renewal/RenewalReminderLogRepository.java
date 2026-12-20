package com.signatory.renewal;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RenewalReminderLogRepository extends JpaRepository<RenewalReminderLog, UUID> {

    boolean existsByContractIdAndReminderWindowDaysAndTargetDateAndRecipientEmail(
            UUID contractId, int reminderWindowDays, LocalDate targetDate, String recipientEmail
    );

    Optional<RenewalReminderLog> findByIdAndCompanyId(UUID id, UUID companyId);

    @Query("""
            SELECT COUNT(r) > 0 FROM RenewalReminderLog r
            WHERE r.contractId = :contractId
              AND r.status = 'SNOOZED'
              AND r.snoozedUntil >= :today
            """)
    boolean isCurrentlySnoozed(@Param("contractId") UUID contractId, @Param("today") LocalDate today);

    @Query("""
            SELECT COUNT(r) > 0 FROM RenewalReminderLog r
            WHERE r.contractId = :contractId
              AND r.status = 'SENT'
              AND r.reminderWindowDays > :currentWindow
            """)
    boolean hasUnacknowledgedPriorAlert(@Param("contractId") UUID contractId, @Param("currentWindow") int currentWindow);

    List<RenewalReminderLog> findByCompanyIdAndContractIdOrderBySentAtDesc(UUID companyId, UUID contractId);

    List<RenewalReminderLog> findTop100ByCompanyIdOrderBySentAtDesc(UUID companyId);
}
