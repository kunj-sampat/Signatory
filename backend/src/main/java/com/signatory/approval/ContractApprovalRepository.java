package com.signatory.approval;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ContractApprovalRepository extends JpaRepository<ContractApproval, UUID> {

    Optional<ContractApproval> findByIdAndCompanyId(UUID id, UUID companyId);

    List<ContractApproval> findByCompanyIdAndContractIdOrderBySequenceOrderAscCreatedAtAsc(UUID companyId, UUID contractId);

    @Query("SELECT ca FROM ContractApproval ca WHERE ca.status = 'PENDING' AND ca.escalatedAt IS NULL AND (:companyId IS NULL OR ca.companyId = :companyId)")
    List<ContractApproval> findPendingUnescalatedForSlaSweep(@Param("companyId") UUID companyId);

    long countByCompanyIdAndContractIdAndStatus(UUID companyId, UUID contractId, String status);

    @Query(value = """
            SELECT ca.id AS id,
                   ca.contract_id AS contractId,
                   c.contract_number AS contractNumber,
                   c.title AS contractTitle,
                   COALESCE(cp.name, 'Unassigned') AS counterpartyName,
                   c.contract_value AS contractValue,
                   c.currency AS currency,
                   ca.approver_id AS approverId,
                   u_app.full_name AS approverName,
                   ca.assigned_by AS assignedBy,
                   u_asg.full_name AS assignedByName,
                   ca.sequence_order AS sequenceOrder,
                   ca.status AS status,
                   ca.due_date AS dueDate,
                   ca.sla_hours AS slaHours,
                   ca.escalated_at AS escalatedAt,
                   ca.escalated_to AS escalatedTo,
                   ca.decision_comment AS decisionComment,
                   ca.decided_at AS decidedAt,
                   ca.created_at AS createdAt
            FROM contract_approvals ca
            JOIN contracts c ON c.id = ca.contract_id AND c.company_id = ca.company_id AND c.deleted_at IS NULL
            LEFT JOIN counterparties cp ON cp.id = c.counterparty_id
            JOIN users u_app ON u_app.id = ca.approver_id
            JOIN users u_asg ON u_asg.id = ca.assigned_by
            WHERE ca.company_id = :companyId AND ca.id = :id
            """, nativeQuery = true)
    Optional<ApprovalQueueProjection> findProjectionById(@Param("companyId") UUID companyId, @Param("id") UUID id);

    @Query(value = """
            SELECT ca.id AS id,
                   ca.contract_id AS contractId,
                   c.contract_number AS contractNumber,
                   c.title AS contractTitle,
                   COALESCE(cp.name, 'Unassigned') AS counterpartyName,
                   c.contract_value AS contractValue,
                   c.currency AS currency,
                   ca.approver_id AS approverId,
                   u_app.full_name AS approverName,
                   ca.assigned_by AS assignedBy,
                   u_asg.full_name AS assignedByName,
                   ca.sequence_order AS sequenceOrder,
                   ca.status AS status,
                   ca.due_date AS dueDate,
                   ca.sla_hours AS slaHours,
                   ca.escalated_at AS escalatedAt,
                   ca.escalated_to AS escalatedTo,
                   ca.decision_comment AS decisionComment,
                   ca.decided_at AS decidedAt,
                   ca.created_at AS createdAt
            FROM contract_approvals ca
            JOIN contracts c ON c.id = ca.contract_id AND c.company_id = ca.company_id AND c.deleted_at IS NULL
            LEFT JOIN counterparties cp ON cp.id = c.counterparty_id
            JOIN users u_app ON u_app.id = ca.approver_id
            JOIN users u_asg ON u_asg.id = ca.assigned_by
            WHERE ca.company_id = :companyId
              AND (:status IS NULL OR ca.status = :status)
              AND (:approverId IS NULL OR ca.approver_id = :approverId)
              AND (:contractId IS NULL OR ca.contract_id = :contractId)
              AND (:query IS NULL OR c.title ILIKE '%' || :query || '%' OR c.contract_number ILIKE '%' || :query || '%' OR u_app.full_name ILIKE '%' || :query || '%')
            ORDER BY CASE WHEN ca.status = 'PENDING' THEN 0 ELSE 1 END,
                     COALESCE(ca.due_date, DATE '2999-12-31') ASC,
                     ca.created_at DESC
            """,
            countQuery = """
            SELECT COUNT(*)
            FROM contract_approvals ca
            JOIN contracts c ON c.id = ca.contract_id AND c.company_id = ca.company_id AND c.deleted_at IS NULL
            JOIN users u_app ON u_app.id = ca.approver_id
            WHERE ca.company_id = :companyId
              AND (:status IS NULL OR ca.status = :status)
              AND (:approverId IS NULL OR ca.approver_id = :approverId)
              AND (:contractId IS NULL OR ca.contract_id = :contractId)
              AND (:query IS NULL OR c.title ILIKE '%' || :query || '%' OR c.contract_number ILIKE '%' || :query || '%' OR u_app.full_name ILIKE '%' || :query || '%')
            """,
            nativeQuery = true)
    Page<ApprovalQueueProjection> searchQueue(
            @Param("companyId") UUID companyId,
            @Param("status") String status,
            @Param("approverId") UUID approverId,
            @Param("contractId") UUID contractId,
            @Param("query") String query,
            Pageable pageable
    );

    interface ApprovalQueueProjection {
        UUID getId();
        UUID getContractId();
        String getContractNumber();
        String getContractTitle();
        String getCounterpartyName();
        java.math.BigDecimal getContractValue();
        String getCurrency();
        UUID getApproverId();
        String getApproverName();
        UUID getAssignedBy();
        String getAssignedByName();
        int getSequenceOrder();
        String getStatus();
        LocalDate getDueDate();
        int getSlaHours();
        Instant getEscalatedAt();
        UUID getEscalatedTo();
        String getDecisionComment();
        Instant getDecidedAt();
        Instant getCreatedAt();
    }
}
