package com.signatory.template;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface ClauseLibraryRepository extends JpaRepository<ClauseLibraryItem, UUID> {

    Optional<ClauseLibraryItem> findByIdAndCompanyId(UUID id, UUID companyId);

    @Query("""
            SELECT c FROM ClauseLibraryItem c
            WHERE c.companyId = :companyId
              AND (:category IS NULL OR LOWER(c.category) = LOWER(:category))
              AND (:riskLevel IS NULL OR c.riskLevel = :riskLevel)
              AND (:query IS NULL OR LOWER(c.title) LIKE LOWER(CONCAT('%', :query, '%'))
                   OR LOWER(c.standardText) LIKE LOWER(CONCAT('%', :query, '%')))
            ORDER BY c.updatedAt DESC
            """)
    Page<ClauseLibraryItem> search(
            @Param("companyId") UUID companyId,
            @Param("category") String category,
            @Param("riskLevel") String riskLevel,
            @Param("query") String query,
            Pageable pageable
    );
}
