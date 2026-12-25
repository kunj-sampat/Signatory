package com.signatory.obligation;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

public interface ObligationRepository extends JpaRepository<Obligation, UUID> {

    Optional<Obligation> findByIdAndCompanyId(UUID id, UUID companyId);

    @Query(value = """
            SELECT o.id AS id,
                   o.contract_id AS contractId,
                   c.contract_number AS contractNumber,
                   c.title AS contractTitle,
                   COALESCE(cp.name, 'Unassigned') AS counterpartyName,
                   o.title AS title,
                   o.description AS description,
                   o.obligation_type AS obligationType,
                   o.assigned_to AS assignedTo,
                   u.full_name AS assignedToName,
                   o.due_date AS dueDate,
                   CASE
                       WHEN o.status IN ('OPEN', 'IN_PROGRESS') AND o.due_date < CURRENT_DATE THEN 'OVERDUE'
                       ELSE o.status
                   END AS status,
                   o.priority AS priority,
                   o.progress_percent AS progressPercent,
                   o.completed_at AS completedAt,
                   o.evidence_file_name AS evidenceFileName,
                   o.evidence_mime_type AS evidenceMimeType,
                   o.evidence_file_size_bytes AS evidenceFileSizeBytes,
                   o.evidence_uploaded_at AS evidenceUploadedAt,
                   o.updated_at AS updatedAt
            FROM obligations o
            JOIN contracts c ON c.id = o.contract_id AND c.company_id = o.company_id AND c.deleted_at IS NULL
            LEFT JOIN counterparties cp ON cp.id = c.counterparty_id
            JOIN users u ON u.id = o.assigned_to
            WHERE o.company_id = :companyId AND o.id = :id
            """, nativeQuery = true)
    Optional<ObligationProjection> findProjectionById(@Param("companyId") UUID companyId, @Param("id") UUID id);

    @Modifying
    @Query("""
            UPDATE Obligation o
            SET o.status = 'OVERDUE', o.updatedAt = :now
            WHERE o.status IN ('OPEN', 'IN_PROGRESS')
              AND o.dueDate < :today
            """)
    int markOverdue(@Param("today") LocalDate today, @Param("now") Instant now);

    @Query(value = """
            SELECT o.id AS id,
                   o.contract_id AS contractId,
                   c.contract_number AS contractNumber,
                   c.title AS contractTitle,
                   COALESCE(cp.name, 'Unassigned') AS counterpartyName,
                   o.title AS title,
                   o.description AS description,
                   o.obligation_type AS obligationType,
                   o.assigned_to AS assignedTo,
                   u.full_name AS assignedToName,
                   o.due_date AS dueDate,
                   CASE
                       WHEN o.status IN ('OPEN', 'IN_PROGRESS') AND o.due_date < CURRENT_DATE THEN 'OVERDUE'
                       ELSE o.status
                   END AS status,
                   o.priority AS priority,
                   o.progress_percent AS progressPercent,
                   o.completed_at AS completedAt,
                   o.evidence_file_name AS evidenceFileName,
                   o.evidence_mime_type AS evidenceMimeType,
                   o.evidence_file_size_bytes AS evidenceFileSizeBytes,
                   o.evidence_uploaded_at AS evidenceUploadedAt,
                   o.updated_at AS updatedAt
            FROM obligations o
            JOIN contracts c ON c.id = o.contract_id AND c.company_id = o.company_id AND c.deleted_at IS NULL
            LEFT JOIN counterparties cp ON cp.id = c.counterparty_id
            JOIN users u ON u.id = o.assigned_to
            WHERE o.company_id = :companyId
              AND (:contractId IS NULL OR o.contract_id = :contractId)
              AND (:assignedTo IS NULL OR o.assigned_to = :assignedTo)
              AND (:priority IS NULL OR o.priority = :priority)
              AND (:status IS NULL
                   OR (:status = 'OVERDUE' AND (o.status = 'OVERDUE' OR (o.status IN ('OPEN', 'IN_PROGRESS') AND o.due_date < CURRENT_DATE)))
                   OR (:status <> 'OVERDUE' AND o.status = :status))
              AND (:query IS NULL OR o.title ILIKE '%' || :query || '%' OR c.title ILIKE '%' || :query || '%' OR u.full_name ILIKE '%' || :query || '%')
            ORDER BY CASE
                        WHEN o.status IN ('COMPLETED', 'WAIVED') THEN 2
                        WHEN o.status = 'OVERDUE' OR o.due_date < CURRENT_DATE THEN 0
                        ELSE 1
                     END,
                     o.due_date ASC
            """,
            countQuery = """
            SELECT COUNT(*)
            FROM obligations o
            JOIN contracts c ON c.id = o.contract_id AND c.company_id = o.company_id AND c.deleted_at IS NULL
            JOIN users u ON u.id = o.assigned_to
            WHERE o.company_id = :companyId
              AND (:contractId IS NULL OR o.contract_id = :contractId)
              AND (:assignedTo IS NULL OR o.assigned_to = :assignedTo)
              AND (:priority IS NULL OR o.priority = :priority)
              AND (:status IS NULL
                   OR (:status = 'OVERDUE' AND (o.status = 'OVERDUE' OR (o.status IN ('OPEN', 'IN_PROGRESS') AND o.due_date < CURRENT_DATE)))
                   OR (:status <> 'OVERDUE' AND o.status = :status))
              AND (:query IS NULL OR o.title ILIKE '%' || :query || '%' OR c.title ILIKE '%' || :query || '%' OR u.full_name ILIKE '%' || :query || '%')
            """,
            nativeQuery = true)
    Page<ObligationProjection> search(
            @Param("companyId") UUID companyId,
            @Param("contractId") UUID contractId,
            @Param("assignedTo") UUID assignedTo,
            @Param("status") String status,
            @Param("priority") String priority,
            @Param("query") String query,
            Pageable pageable
    );

    @Query(value = """
            SELECT
                COUNT(*) AS totalCount,
                COUNT(*) FILTER (WHERE status = 'COMPLETED') AS completedCount,
                COUNT(*) FILTER (WHERE status IN ('OPEN', 'IN_PROGRESS') AND due_date >= CURRENT_DATE) AS onTrackCount,
                COUNT(*) FILTER (WHERE status = 'OVERDUE' OR (status IN ('OPEN', 'IN_PROGRESS') AND due_date < CURRENT_DATE)) AS overdueCount,
                COUNT(*) FILTER (WHERE status IN ('OPEN', 'IN_PROGRESS') AND due_date BETWEEN CURRENT_DATE AND CURRENT_DATE + 7) AS dueThisWeekCount
            FROM obligations
            WHERE company_id = :companyId
            """, nativeQuery = true)
    ObligationStatsProjection getStats(@Param("companyId") UUID companyId);

    interface ObligationProjection {
        UUID getId();
        UUID getContractId();
        String getContractNumber();
        String getContractTitle();
        String getCounterpartyName();
        String getTitle();
        String getDescription();
        String getObligationType();
        UUID getAssignedTo();
        String getAssignedToName();
        LocalDate getDueDate();
        String getStatus();
        String getPriority();
        short getProgressPercent();
        Instant getCompletedAt();
        String getEvidenceFileName();
        String getEvidenceMimeType();
        Long getEvidenceFileSizeBytes();
        Instant getEvidenceUploadedAt();
        Instant getUpdatedAt();
    }

    interface ObligationStatsProjection {
        long getTotalCount();
        long getCompletedCount();
        long getOnTrackCount();
        long getOverdueCount();
        long getDueThisWeekCount();
    }
}
