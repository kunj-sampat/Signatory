package com.signatory.renewal;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.UUID;

public interface RenewalReminderLogRepository extends JpaRepository<RenewalReminderLog, UUID> {
    boolean existsByContractIdAndReminderWindowDaysAndTargetDateAndRecipientEmail(
            UUID contractId, int reminderWindowDays, LocalDate targetDate, String recipientEmail
    );
}
