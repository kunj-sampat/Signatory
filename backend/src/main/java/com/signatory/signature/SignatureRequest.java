package com.signatory.signature;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "signature_requests")
public class SignatureRequest {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "company_id", nullable = false)
    private UUID companyId;

    @Column(name = "contract_id", nullable = false)
    private UUID contractId;

    @Column(name = "version_id")
    private UUID versionId;

    @Column(name = "signer_name", nullable = false, length = 150)
    private String signerName;

    @Column(name = "signer_email", nullable = false)
    private String signerEmail;

    @Column(name = "signer_user_id")
    private UUID signerUserId;

    @Column(name = "requested_by", nullable = false)
    private UUID requestedBy;

    @Column(name = "token_hash", nullable = false, unique = true, length = 64)
    private String tokenHash;

    @Column(nullable = false, length = 20)
    private String status = "PENDING";

    @Column(name = "signed_name", length = 150)
    private String signedName;

    @Column(name = "signature_note", length = 500)
    private String signatureNote;

    @Column(name = "signer_ip", length = 64)
    private String signerIp;

    @Column(name = "signed_at")
    private Instant signedAt;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "reminder_sent_at")
    private Instant reminderSentAt;

    @Column(name = "reminder_count", nullable = false)
    private int reminderCount = 0;

    @Column(name = "signed_user_agent", length = 300)
    private String signedUserAgent;

    @Column(name = "document_sha256", length = 64)
    private String documentSha256;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    @PreUpdate
    void onUpdate() {
        this.updatedAt = Instant.now();
    }

    public UUID getId() { return id; }
    public UUID getCompanyId() { return companyId; }
    public void setCompanyId(UUID companyId) { this.companyId = companyId; }
    public UUID getContractId() { return contractId; }
    public void setContractId(UUID contractId) { this.contractId = contractId; }
    public UUID getVersionId() { return versionId; }
    public void setVersionId(UUID versionId) { this.versionId = versionId; }
    public String getSignerName() { return signerName; }
    public void setSignerName(String signerName) { this.signerName = signerName; }
    public String getSignerEmail() { return signerEmail; }
    public void setSignerEmail(String signerEmail) { this.signerEmail = signerEmail; }
    public UUID getSignerUserId() { return signerUserId; }
    public void setSignerUserId(UUID signerUserId) { this.signerUserId = signerUserId; }
    public UUID getRequestedBy() { return requestedBy; }
    public void setRequestedBy(UUID requestedBy) { this.requestedBy = requestedBy; }
    public String getTokenHash() { return tokenHash; }
    public void setTokenHash(String tokenHash) { this.tokenHash = tokenHash; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getSignedName() { return signedName; }
    public void setSignedName(String signedName) { this.signedName = signedName; }
    public String getSignatureNote() { return signatureNote; }
    public void setSignatureNote(String signatureNote) { this.signatureNote = signatureNote; }
    public String getSignerIp() { return signerIp; }
    public void setSignerIp(String signerIp) { this.signerIp = signerIp; }
    public Instant getSignedAt() { return signedAt; }
    public void setSignedAt(Instant signedAt) { this.signedAt = signedAt; }
    public Instant getExpiresAt() { return expiresAt; }
    public void setExpiresAt(Instant expiresAt) { this.expiresAt = expiresAt; }
    public Instant getReminderSentAt() { return reminderSentAt; }
    public void setReminderSentAt(Instant reminderSentAt) { this.reminderSentAt = reminderSentAt; }
    public int getReminderCount() { return reminderCount; }
    public void setReminderCount(int reminderCount) { this.reminderCount = reminderCount; }
    public String getSignedUserAgent() { return signedUserAgent; }
    public void setSignedUserAgent(String signedUserAgent) { this.signedUserAgent = signedUserAgent; }
    public String getDocumentSha256() { return documentSha256; }
    public void setDocumentSha256(String documentSha256) { this.documentSha256 = documentSha256; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
