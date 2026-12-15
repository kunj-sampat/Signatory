package com.signatory.workspace;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface UserAccountRepository extends JpaRepository<UserAccount, UUID> {

    Optional<UserAccount> findByEmailIgnoreCase(String email);

    boolean existsByEmailIgnoreCase(String email);

    Optional<UserAccount> findByIdAndCompanyId(UUID id, UUID companyId);

    List<UserAccount> findByCompanyIdAndStatusOrderByFullNameAsc(UUID companyId, String status);

    @Query("""
            SELECT u FROM UserAccount u
            WHERE u.companyId = :companyId
              AND (:role IS NULL OR u.role = :role)
              AND (:status IS NULL OR u.status = :status)
              AND (:query IS NULL OR LOWER(u.fullName) LIKE LOWER(CONCAT('%', :query, '%'))
                   OR LOWER(u.email) LIKE LOWER(CONCAT('%', :query, '%')))
            ORDER BY u.fullName ASC
            """)
    Page<UserAccount> searchByCompany(
            @Param("companyId") UUID companyId,
            @Param("role") String role,
            @Param("status") String status,
            @Param("query") String query,
            Pageable pageable
    );

    long countByCompanyIdAndRoleAndStatus(UUID companyId, String role, String status);
}
