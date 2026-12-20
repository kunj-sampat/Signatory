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

    @Column(name = "escalation_level", nullable = false)
    private short escalationLevel = 0;

    @Column(nullable = false, length = 30)
    private String channel = "BOTH";

    @Column(nullable = false, length = 30)
    private String status = "SENT";

    @Column(name = "acknowledged_by")
    private UUID acknowledgedBy;

    @Column(name = "acknowledged_at")
    private Instant acknowledgedAt;

    @Column(name = "snoozed_until")
    private LocalDate snoozedUntil;

    @Column(name = "ack_note", length = 500)
    private String ackNote;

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
    public short getEscalationLevel() { return escalationLevel; }
    public void setEscalationLevel(short escalationLevel) { this.escalationLevel = escalationLevel; }
    public String getChannel() { return channel; }
    public void setChannel(String channel) { this.channel = channel; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public UUID getAcknowledgedBy() { return acknowledgedBy; }
    public void setAcknowledgedBy(UUID acknowledgedBy) { this.acknowledgedBy = acknowledgedBy; }
    public Instant getAcknowledgedAt() { return acknowledgedAt; }
    public void setAcknowledgedAt(Instant acknowledgedAt) { this.acknowledgedAt = acknowledgedAt; }
    public LocalDate getSnoozedUntil() { return snoozedUntil; }
    public void setSnoozedUntil(LocalDate snoozedUntil) { this.snoozedUntil = snoozedUntil; }
    public String getAckNote() { return ackNote; }
    public void setAckNote(String ackNote) { this.ackNote = ackNote; }
    public Instant getSentAt() { return sentAt; }
}
