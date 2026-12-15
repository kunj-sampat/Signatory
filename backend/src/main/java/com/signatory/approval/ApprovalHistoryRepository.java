package com.signatory.approval;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface ApprovalHistoryRepository extends JpaRepository<ApprovalHistory, UUID> {

    @Query("""
            SELECT h.id AS id,
                   h.contractId AS contractId,
                   h.approvalId AS approvalId,
                   h.actorId AS actorId,
                   u.fullName AS actorName,
                   h.action AS action,
                   h.comment AS comment,
                   h.createdAt AS createdAt
            FROM ApprovalHistory h
            JOIN com.signatory.workspace.UserAccount u ON u.id = h.actorId
            WHERE h.companyId = :companyId AND h.contractId = :contractId
            ORDER BY h.createdAt DESC
            """)
    List<ApprovalHistoryProjection> findByContract(@Param("companyId") UUID companyId, @Param("contractId") UUID contractId);

    interface ApprovalHistoryProjection {
        UUID getId();
        UUID getContractId();
        UUID getApprovalId();
        UUID getActorId();
        String getActorName();
        String getAction();
        String getComment();
        Instant getCreatedAt();
    }
}
