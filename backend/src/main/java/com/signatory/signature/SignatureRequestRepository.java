package com.signatory.signature;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SignatureRequestRepository extends JpaRepository<SignatureRequest, UUID> {

    Optional<SignatureRequest> findByTokenHash(String tokenHash);

    Optional<SignatureRequest> findByIdAndCompanyId(UUID id, UUID companyId);

    boolean existsByCompanyId(UUID companyId);

    @Query(value = """
            SELECT sr.id AS id,
                   sr.contract_id AS contractId,
                   c.contract_number AS contractNumber,
                   c.title AS contractTitle,
                   COALESCE(cp.name, 'Unassigned') AS counterpartyName,
                   sr.version_id AS versionId,
                   sr.signer_name AS signerName,
                   sr.signer_email AS signerEmail,
                   sr.requested_by AS requestedBy,
                   u.full_name AS requestedByName,
                   sr.status AS status,
                   sr.signed_name AS signedName,
                   sr.signature_note AS signatureNote,
                   sr.signed_at AS signedAt,
                   sr.expires_at AS expiresAt,
                   sr.reminder_sent_at AS reminderSentAt,
                   sr.reminder_count AS reminderCount,
                   sr.document_sha256 AS documentSha256,
                   sr.created_at AS createdAt
            FROM signature_requests sr
            JOIN contracts c ON c.id = sr.contract_id AND c.company_id = sr.company_id AND c.deleted_at IS NULL
            LEFT JOIN counterparties cp ON cp.id = c.counterparty_id
            JOIN users u ON u.id = sr.requested_by
            WHERE sr.company_id = :companyId
              AND (:status IS NULL OR sr.status = :status)
              AND (:contractId IS NULL OR sr.contract_id = :contractId)
              AND (:query IS NULL OR c.title ILIKE '%' || :query || '%'
                   OR c.contract_number ILIKE '%' || :query || '%'
                   OR sr.signer_name ILIKE '%' || :query || '%'
                   OR sr.signer_email ILIKE '%' || :query || '%')
            ORDER BY CASE WHEN sr.status = 'PENDING' THEN 0 ELSE 1 END, sr.created_at DESC
            """,
            countQuery = """
            SELECT COUNT(*)
            FROM signature_requests sr
            JOIN contracts c ON c.id = sr.contract_id AND c.company_id = sr.company_id AND c.deleted_at IS NULL
            WHERE sr.company_id = :companyId
              AND (:status IS NULL OR sr.status = :status)
              AND (:contractId IS NULL OR sr.contract_id = :contractId)
              AND (:query IS NULL OR c.title ILIKE '%' || :query || '%'
                   OR c.contract_number ILIKE '%' || :query || '%'
                   OR sr.signer_name ILIKE '%' || :query || '%'
                   OR sr.signer_email ILIKE '%' || :query || '%')
            """,
            nativeQuery = true)
    Page<SignatureProjection> search(
            @Param("companyId") UUID companyId,
            @Param("status") String status,
            @Param("contractId") UUID contractId,
            @Param("query") String query,
            Pageable pageable
    );

    @Query(value = """
            SELECT sr.id AS id,
                   sr.contract_id AS contractId,
                   c.contract_number AS contractNumber,
                   c.title AS contractTitle,
                   COALESCE(cp.name, 'Unassigned') AS counterpartyName,
                   sr.version_id AS versionId,
                   sr.signer_name AS signerName,
                   sr.signer_email AS signerEmail,
                   sr.requested_by AS requestedBy,
                   u.full_name AS requestedByName,
                   sr.status AS status,
                   sr.signed_name AS signedName,
                   sr.signature_note AS signatureNote,
                   sr.signed_at AS signedAt,
                   sr.expires_at AS expiresAt,
                   sr.reminder_sent_at AS reminderSentAt,
                   sr.reminder_count AS reminderCount,
                   sr.document_sha256 AS documentSha256,
                   sr.created_at AS createdAt
            FROM signature_requests sr
            JOIN contracts c ON c.id = sr.contract_id AND c.company_id = sr.company_id AND c.deleted_at IS NULL
            LEFT JOIN counterparties cp ON cp.id = c.counterparty_id
            JOIN users u ON u.id = sr.requested_by
            WHERE sr.company_id = :companyId AND sr.contract_id = :contractId AND c.deleted_at IS NULL
            ORDER BY sr.created_at DESC
            """, nativeQuery = true)
    List<SignatureProjection> findByContract(@Param("companyId") UUID companyId, @Param("contractId") UUID contractId);

    interface SignatureProjection {
        UUID getId();
        UUID getContractId();
        String getContractNumber();
        String getContractTitle();
        String getCounterpartyName();
        UUID getVersionId();
        String getSignerName();
        String getSignerEmail();
        UUID getRequestedBy();
        String getRequestedByName();
        String getStatus();
        String getSignedName();
        String getSignatureNote();
        Instant getSignedAt();
        Instant getExpiresAt();
        Instant getReminderSentAt();
        int getReminderCount();
        String getDocumentSha256();
        Instant getCreatedAt();
    }
}
