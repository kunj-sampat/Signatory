package com.signatory.renewal;

import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

@Entity
@Table(name = "renewal_reminder_logs")
public class RenewalReminderLog {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "company_id", nullable = false)
    private UUID companyId;

    @Column(name = "contract_id", nullable = false)
    private UUID contractId;

    @Column(name = "reminder_window_days", nullable = false)
    private int reminderWindowDays;

    @Column(name = "target_date", nullable = false)
    private LocalDate targetDate;

    @Column(name = "recipient_email", nullable = false)
    private String recipientEmail;

    @Column(name = "sent_at", nullable = false, updatable = false)
    private Instant sentAt = Instant.now();

    public UUID getId() { return id; }
    public UUID getCompanyId() { return companyId; }
    public void setCompanyId(UUID companyId) { this.companyId = companyId; }
    public UUID getContractId() { return contractId; }
    public void setContractId(UUID contractId) { this.contractId = contractId; }
    public int getReminderWindowDays() { return reminderWindowDays; }
    public void setReminderWindowDays(int reminderWindowDays) { this.reminderWindowDays = reminderWindowDays; }
    public LocalDate getTargetDate() { return targetDate; }
    public void setTargetDate(LocalDate targetDate) { this.targetDate = targetDate; }
    public String getRecipientEmail() { return recipientEmail; }
    public void setRecipientEmail(String recipientEmail) { this.recipientEmail = recipientEmail; }
    public Instant getSentAt() { return sentAt; }
}
