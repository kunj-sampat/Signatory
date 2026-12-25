package com.signatory.obligation;

import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

@Entity
@Table(name = "obligations")
public class Obligation {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "company_id", nullable = false)
    private UUID companyId;

    @Column(name = "contract_id", nullable = false)
    private UUID contractId;

    @Column(nullable = false)
    private String title;

    private String description;

    @Column(name = "obligation_type", nullable = false, length = 40)
    private String obligationType = "DELIVERABLE";

    @Column(name = "assigned_to", nullable = false)
    private UUID assignedTo;

    @Column(name = "due_date", nullable = false)
    private LocalDate dueDate;

    @Column(nullable = false, length = 30)
    private String status = "OPEN";

    @Column(nullable = false, length = 20)
    private String priority = "MEDIUM";

    @Column(name = "progress_percent", nullable = false)
    private short progressPercent = 0;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Column(name = "completed_by")
    private UUID completedBy;

    @Column(name = "created_by", nullable = false)
    private UUID createdBy;

    @Column(name = "evidence_file_name")
    private String evidenceFileName;

    @Column(name = "evidence_file_path", length = 500)
    private String evidenceFilePath;

    @Column(name = "evidence_mime_type", length = 120)
    private String evidenceMimeType;

    @Column(name = "evidence_file_size_bytes")
    private Long evidenceFileSizeBytes;

    @Column(name = "evidence_sha256", length = 64)
    private String evidenceSha256;

    @Column(name = "evidence_uploaded_by")
    private UUID evidenceUploadedBy;

    @Column(name = "evidence_uploaded_at")
    private Instant evidenceUploadedAt;

    @Version
    @Column(nullable = false)
    private Long version;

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
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public String getObligationType() { return obligationType; }
    public void setObligationType(String obligationType) { this.obligationType = obligationType; }
    public UUID getAssignedTo() { return assignedTo; }
    public void setAssignedTo(UUID assignedTo) { this.assignedTo = assignedTo; }
    public LocalDate getDueDate() { return dueDate; }
    public void setDueDate(LocalDate dueDate) { this.dueDate = dueDate; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getPriority() { return priority; }
    public void setPriority(String priority) { this.priority = priority; }
    public short getProgressPercent() { return progressPercent; }
    public void setProgressPercent(short progressPercent) { this.progressPercent = progressPercent; }
    public Instant getCompletedAt() { return completedAt; }
    public void setCompletedAt(Instant completedAt) { this.completedAt = completedAt; }
    public UUID getCompletedBy() { return completedBy; }
    public void setCompletedBy(UUID completedBy) { this.completedBy = completedBy; }
    public UUID getCreatedBy() { return createdBy; }
    public void setCreatedBy(UUID createdBy) { this.createdBy = createdBy; }
    public String getEvidenceFileName() { return evidenceFileName; }
    public void setEvidenceFileName(String evidenceFileName) { this.evidenceFileName = evidenceFileName; }
    public String getEvidenceFilePath() { return evidenceFilePath; }
    public void setEvidenceFilePath(String evidenceFilePath) { this.evidenceFilePath = evidenceFilePath; }
    public String getEvidenceMimeType() { return evidenceMimeType; }
    public void setEvidenceMimeType(String evidenceMimeType) { this.evidenceMimeType = evidenceMimeType; }
    public Long getEvidenceFileSizeBytes() { return evidenceFileSizeBytes; }
    public void setEvidenceFileSizeBytes(Long evidenceFileSizeBytes) { this.evidenceFileSizeBytes = evidenceFileSizeBytes; }
    public String getEvidenceSha256() { return evidenceSha256; }
    public void setEvidenceSha256(String evidenceSha256) { this.evidenceSha256 = evidenceSha256; }
    public UUID getEvidenceUploadedBy() { return evidenceUploadedBy; }
    public void setEvidenceUploadedBy(UUID evidenceUploadedBy) { this.evidenceUploadedBy = evidenceUploadedBy; }
    public Instant getEvidenceUploadedAt() { return evidenceUploadedAt; }
    public void setEvidenceUploadedAt(Instant evidenceUploadedAt) { this.evidenceUploadedAt = evidenceUploadedAt; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
