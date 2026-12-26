package com.signatory.contract;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ContractRepository extends JpaRepository<Contract, UUID> {

    @Query("SELECT c FROM Contract c WHERE c.id = :id AND c.companyId = :companyId AND c.deletedAt IS NULL")
    Optional<Contract> findByIdAndCompanyId(@Param("id") UUID id, @Param("companyId") UUID companyId);

    List<Contract> findByCompanyIdAndDeletedAtIsNull(UUID companyId);

    @Query("SELECT COUNT(c) > 0 FROM Contract c WHERE c.companyId = :companyId AND LOWER(c.contractNumber) = LOWER(:contractNumber) AND c.deletedAt IS NULL")
    boolean existsByCompanyIdAndContractNumberIgnoreCase(@Param("companyId") UUID companyId, @Param("contractNumber") String contractNumber);

    @Query(value = """
            SELECT c.id AS id,
                   c.contract_number AS contractNumber,
                   c.title AS title,
                   c.counterparty_id AS counterpartyId,
                   COALESCE(cp.name, 'Unassigned') AS counterpartyName,
                   c.owner_id AS ownerId,
                   u.full_name AS ownerName,
                   c.contract_type AS contractType,
                   c.status AS status,
                   c.contract_value AS contractValue,
                   c.currency AS currency,
                   c.effective_date AS effectiveDate,
                   c.expiry_date AS expiryDate,
                   c.signed_date AS signedDate,
                   c.renewal_date AS renewalDate,
                   c.renewal_type AS renewalType,
                   c.notice_period_days AS noticePeriodDays,
                   c.department AS department,
                   c.current_version_number AS currentVersionNumber,
                   c.current_version_id AS currentVersionId,
                   c.updated_at AS updatedAt
            FROM contracts c
            LEFT JOIN counterparties cp ON cp.id = c.counterparty_id AND cp.company_id = c.company_id
            JOIN users u ON u.id = c.owner_id
            WHERE c.company_id = :companyId
              AND c.deleted_at IS NULL
              AND (:includeArchived = true OR c.archived_at IS NULL)
              AND (:status IS NULL OR c.status = :status)
              AND (:contractType IS NULL OR c.contract_type = :contractType)
              AND (:counterpartyId IS NULL OR c.counterparty_id = :counterpartyId)
              AND (:ownerId IS NULL OR c.owner_id = :ownerId)
              AND (:missingData = false OR (c.expiry_date IS NULL OR c.counterparty_id IS NULL OR c.contract_value = 0))
              AND (:tag IS NULL OR c.tags @> jsonb_build_array(CAST(:tag AS text)))
              AND (:query IS NULL OR (
                   c.search_vector @@ plainto_tsquery('english', :query)
                   OR c.title ILIKE '%' || :query || '%'
                   OR c.contract_number ILIKE '%' || :query || '%'
                   OR COALESCE(cp.name, '') ILIKE '%' || :query || '%'
                   OR EXISTS (
                       SELECT 1 FROM contract_versions cv
                       WHERE cv.contract_id = c.id
                         AND cv.company_id = c.company_id
                         AND cv.search_vector @@ plainto_tsquery('english', :query)
                   )
              ))
            """,
            countQuery = """
            SELECT COUNT(*)
            FROM contracts c
            LEFT JOIN counterparties cp ON cp.id = c.counterparty_id AND cp.company_id = c.company_id
            WHERE c.company_id = :companyId
              AND c.deleted_at IS NULL
              AND (:includeArchived = true OR c.archived_at IS NULL)
              AND (:status IS NULL OR c.status = :status)
              AND (:contractType IS NULL OR c.contract_type = :contractType)
              AND (:counterpartyId IS NULL OR c.counterparty_id = :counterpartyId)
              AND (:ownerId IS NULL OR c.owner_id = :ownerId)
              AND (:missingData = false OR (c.expiry_date IS NULL OR c.counterparty_id IS NULL OR c.contract_value = 0))
              AND (:tag IS NULL OR c.tags @> jsonb_build_array(CAST(:tag AS text)))
              AND (:query IS NULL OR (
                   c.search_vector @@ plainto_tsquery('english', :query)
                   OR c.title ILIKE '%' || :query || '%'
                   OR c.contract_number ILIKE '%' || :query || '%'
                   OR COALESCE(cp.name, '') ILIKE '%' || :query || '%'
                   OR EXISTS (
                       SELECT 1 FROM contract_versions cv
                       WHERE cv.contract_id = c.id
                         AND cv.company_id = c.company_id
                         AND cv.search_vector @@ plainto_tsquery('english', :query)
                   )
              ))
            """,
            nativeQuery = true)
    Page<ContractListProjection> searchContracts(
            @Param("companyId") UUID companyId,
            @Param("includeArchived") boolean includeArchived,
            @Param("status") String status,
            @Param("contractType") String contractType,
            @Param("counterpartyId") UUID counterpartyId,
            @Param("ownerId") UUID ownerId,
            @Param("missingData") boolean missingData,
            @Param("tag") String tag,
            @Param("query") String query,
            Pageable pageable
    );

    @Query(value = """
            SELECT
                COUNT(*) FILTER (WHERE archived_at IS NULL) AS totalActivePortfolio,
                COUNT(*) FILTER (WHERE status = 'ACTIVE') AS activeCount,
                COUNT(*) FILTER (WHERE status = 'PENDING_APPROVAL') AS pendingApprovalCount,
                COUNT(*) FILTER (WHERE status = 'EXPIRING_SOON') AS expiringSoonCount,
                COUNT(*) FILTER (WHERE status = 'EXPIRED') AS expiredCount,
                COUNT(*) FILTER (WHERE status = 'DRAFT') AS draftCount,
                COUNT(*) FILTER (WHERE status = 'ARCHIVED') AS archivedCount,
                COUNT(*) FILTER (WHERE archived_at IS NULL AND (expiry_date IS NULL OR counterparty_id IS NULL OR contract_value = 0)) AS missingDataCount,
                COALESCE(SUM(contract_value) FILTER (WHERE archived_at IS NULL AND status NOT IN ('EXPIRED', 'TERMINATED', 'ARCHIVED')), 0) AS livePortfolioValue
            FROM contracts
            WHERE company_id = :companyId AND deleted_at IS NULL
            """, nativeQuery = true)
    ContractRegisterStatsProjection getRegisterStats(@Param("companyId") UUID companyId);

    @Query(value = """
            SELECT c.id AS id, c.contract_number AS contractNumber, c.title AS title,
                   c.current_version_id AS currentVersionId, c.current_version_number AS currentVersionNumber,
                   COALESCE(cp.name, 'Unassigned') AS counterpartyName
            FROM contracts c
            LEFT JOIN counterparties cp ON cp.id = c.counterparty_id
            WHERE c.company_id = :companyId AND c.deleted_at IS NULL AND c.archived_at IS NULL AND c.current_version_id IS NOT NULL
            ORDER BY c.updated_at DESC
            LIMIT 200
            """, nativeQuery = true)
    List<ContractCompareOptionProjection> findComparableOptions(@Param("companyId") UUID companyId);

    @Query(value = """
            SELECT c.id AS id,
                   c.contract_number AS contractNumber,
                   c.title AS title,
                   c.counterparty_id AS counterpartyId,
                   COALESCE(cp.name, 'Unassigned') AS counterpartyName,
                   c.owner_id AS ownerId,
                   u.full_name AS ownerName,
                   c.contract_type AS contractType,
                   c.status AS status,
                   c.contract_value AS contractValue,
                   c.currency AS currency,
                   c.effective_date AS effectiveDate,
                   c.expiry_date AS expiryDate,
                   c.signed_date AS signedDate,
                   c.renewal_date AS renewalDate,
                   c.renewal_type AS renewalType,
                   c.notice_period_days AS noticePeriodDays,
                   c.department AS department,
                   c.current_version_number AS currentVersionNumber,
                   c.current_version_id AS currentVersionId,
                   c.updated_at AS updatedAt
            FROM contracts c
            LEFT JOIN counterparties cp ON cp.id = c.counterparty_id AND cp.company_id = c.company_id
            JOIN users u ON u.id = c.owner_id
            WHERE c.company_id = :companyId
              AND c.deleted_at IS NULL
              AND (:includeArchived = true OR c.archived_at IS NULL)
              AND (:status IS NULL OR c.status = :status)
              AND (:contractType IS NULL OR c.contract_type = :contractType)
              AND (:counterpartyId IS NULL OR c.counterparty_id = :counterpartyId)
              AND (:ownerId IS NULL OR c.owner_id = :ownerId)
              AND (:missingData = false OR (c.expiry_date IS NULL OR c.counterparty_id IS NULL OR c.contract_value = 0))
              AND (:tag IS NULL OR c.tags @> jsonb_build_array(CAST(:tag AS text)))
              AND (:query IS NULL OR (
                   c.search_vector @@ plainto_tsquery('english', :query)
                   OR c.title ILIKE '%' || :query || '%'
                   OR c.contract_number ILIKE '%' || :query || '%'
                   OR COALESCE(cp.name, '') ILIKE '%' || :query || '%'
                   OR EXISTS (
                       SELECT 1 FROM contract_versions cv
                       WHERE cv.contract_id = c.id
                         AND cv.company_id = c.company_id
                         AND cv.search_vector @@ plainto_tsquery('english', :query)
                   )
              ))
              AND (CAST(:cursorTs AS timestamptz) IS NULL OR (c.updated_at, c.id) < (CAST(:cursorTs AS timestamptz), CAST(:cursorId AS uuid)))
            ORDER BY c.updated_at DESC, c.id DESC
            LIMIT :limitPlusOne
            """, nativeQuery = true)
    List<ContractListProjection> searchContractsCursor(
            @Param("companyId") UUID companyId,
            @Param("includeArchived") boolean includeArchived,
            @Param("status") String status,
            @Param("contractType") String contractType,
            @Param("counterpartyId") UUID counterpartyId,
            @Param("ownerId") UUID ownerId,
            @Param("missingData") boolean missingData,
            @Param("tag") String tag,
            @Param("query") String query,
            @Param("cursorTs") Instant cursorTs,
            @Param("cursorId") UUID cursorId,
            @Param("limitPlusOne") int limitPlusOne
    );

    @Query(value = """
            SELECT COUNT(*)
            FROM contracts c
            LEFT JOIN counterparties cp ON cp.id = c.counterparty_id AND cp.company_id = c.company_id
            WHERE c.company_id = :companyId
              AND c.deleted_at IS NULL
              AND (:includeArchived = true OR c.archived_at IS NULL)
              AND (:status IS NULL OR c.status = :status)
              AND (:contractType IS NULL OR c.contract_type = :contractType)
              AND (:counterpartyId IS NULL OR c.counterparty_id = :counterpartyId)
              AND (:ownerId IS NULL OR c.owner_id = :ownerId)
              AND (:missingData = false OR (c.expiry_date IS NULL OR c.counterparty_id IS NULL OR c.contract_value = 0))
              AND (:tag IS NULL OR c.tags @> jsonb_build_array(CAST(:tag AS text)))
              AND (:query IS NULL OR (
                   c.search_vector @@ plainto_tsquery('english', :query)
                   OR c.title ILIKE '%' || :query || '%'
                   OR c.contract_number ILIKE '%' || :query || '%'
                   OR COALESCE(cp.name, '') ILIKE '%' || :query || '%'
                   OR EXISTS (
                       SELECT 1 FROM contract_versions cv
                       WHERE cv.contract_id = c.id
                         AND cv.company_id = c.company_id
                         AND cv.search_vector @@ plainto_tsquery('english', :query)
                   )
              ))
            """, nativeQuery = true)
    long countFilteredContracts(
            @Param("companyId") UUID companyId,
            @Param("includeArchived") boolean includeArchived,
            @Param("status") String status,
            @Param("contractType") String contractType,
            @Param("counterpartyId") UUID counterpartyId,
            @Param("ownerId") UUID ownerId,
            @Param("missingData") boolean missingData,
            @Param("tag") String tag,
            @Param("query") String query
    );

    interface ContractListProjection {
        UUID getId();
        String getContractNumber();
        String getTitle();
        UUID getCounterpartyId();
        String getCounterpartyName();
        UUID getOwnerId();
        String getOwnerName();
        String getContractType();
        String getStatus();
        BigDecimal getContractValue();
        String getCurrency();
        LocalDate getEffectiveDate();
        LocalDate getExpiryDate();
        LocalDate getSignedDate();
        LocalDate getRenewalDate();
        String getRenewalType();
        int getNoticePeriodDays();
        String getDepartment();
        int getCurrentVersionNumber();
        UUID getCurrentVersionId();
        Instant getUpdatedAt();
    }

    interface ContractRegisterStatsProjection {
        long getTotalActivePortfolio();
        long getActiveCount();
        long getPendingApprovalCount();
        long getExpiringSoonCount();
        long getExpiredCount();
        long getDraftCount();
        long getArchivedCount();
        long getMissingDataCount();
        BigDecimal getLivePortfolioValue();
    }

    interface ContractCompareOptionProjection {
        UUID getId();
        String getContractNumber();
        String getTitle();
        UUID getCurrentVersionId();
        int getCurrentVersionNumber();
        String getCounterpartyName();
    }
}
