package com.signatory.template;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface ContractTemplateRepository extends JpaRepository<ContractTemplate, UUID> {

    Optional<ContractTemplate> findByIdAndCompanyIdAndActiveTrue(UUID id, UUID companyId);

    boolean existsByCompanyIdAndNameIgnoreCaseAndActiveTrue(UUID companyId, String name);

    @Query("""
            SELECT t FROM ContractTemplate t
            WHERE t.companyId = :companyId
              AND t.active = true
              AND (:contractType IS NULL OR t.contractType = :contractType)
              AND (:query IS NULL OR LOWER(t.name) LIKE LOWER(CONCAT('%', :query, '%'))
                   OR LOWER(COALESCE(t.description, '')) LIKE LOWER(CONCAT('%', :query, '%')))
            ORDER BY t.updatedAt DESC
            """)
    Page<ContractTemplate> search(
            @Param("companyId") UUID companyId,
            @Param("contractType") String contractType,
            @Param("query") String query,
            Pageable pageable
    );
}
