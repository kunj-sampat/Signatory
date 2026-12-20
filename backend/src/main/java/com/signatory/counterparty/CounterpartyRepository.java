package com.signatory.counterparty;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CounterpartyRepository extends JpaRepository<Counterparty, UUID> {

    Optional<Counterparty> findByIdAndCompanyId(UUID id, UUID companyId);

    boolean existsByCompanyIdAndNameIgnoreCase(UUID companyId, String name);

    List<Counterparty> findByCompanyIdAndStatusOrderByNameAsc(UUID companyId, String status);

    @Query(value = """
            SELECT cp.id AS id,
                   cp.name AS name,
                   cp.type AS type,
                   cp.primary_contact_name AS primaryContactName,
                   cp.primary_contact_email AS primaryContactEmail,
                   cp.country AS country,
                   cp.risk_rating AS riskRating,
                   cp.status AS status,
                   cp.updated_at AS updatedAt,
                   COUNT(c.id) FILTER (WHERE c.archived_at IS NULL AND c.deleted_at IS NULL) AS contractCount,
                   COALESCE(SUM(c.contract_value) FILTER (WHERE c.archived_at IS NULL AND c.deleted_at IS NULL), 0) AS totalValue
            FROM counterparties cp
            LEFT JOIN contracts c ON c.counterparty_id = cp.id AND c.company_id = cp.company_id AND c.deleted_at IS NULL
            WHERE cp.company_id = :companyId
              AND (:type IS NULL OR cp.type = :type)
              AND (:status IS NULL OR cp.status = :status)
              AND (:riskRating IS NULL OR cp.risk_rating = :riskRating)
              AND (:query IS NULL OR cp.name ILIKE '%' || :query || '%'
                   OR COALESCE(cp.primary_contact_name, '') ILIKE '%' || :query || '%'
                   OR COALESCE(cp.primary_contact_email, '') ILIKE '%' || :query || '%')
            GROUP BY cp.id
            ORDER BY cp.name ASC
            """,
            countQuery = """
            SELECT COUNT(*) FROM counterparties cp
            WHERE cp.company_id = :companyId
              AND (:type IS NULL OR cp.type = :type)
              AND (:status IS NULL OR cp.status = :status)
              AND (:riskRating IS NULL OR cp.risk_rating = :riskRating)
              AND (:query IS NULL OR cp.name ILIKE '%' || :query || '%'
                   OR COALESCE(cp.primary_contact_name, '') ILIKE '%' || :query || '%'
                   OR COALESCE(cp.primary_contact_email, '') ILIKE '%' || :query || '%')
            """,
            nativeQuery = true)
    Page<CounterpartyListProjection> searchWithStats(
            @Param("companyId") UUID companyId,
            @Param("type") String type,
            @Param("status") String status,
            @Param("riskRating") String riskRating,
            @Param("query") String query,
            Pageable pageable
    );

    interface CounterpartyListProjection {
        UUID getId();
        String getName();
        String getType();
        String getPrimaryContactName();
        String getPrimaryContactEmail();
        String getCountry();
        String getRiskRating();
        String getStatus();
        java.time.Instant getUpdatedAt();
        long getContractCount();
        BigDecimal getTotalValue();
    }
}
