package com.signatory.workspace;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface UserAccountRepository extends JpaRepository<UserAccount, UUID>, JpaSpecificationExecutor<UserAccount> {

    Optional<UserAccount> findByEmailIgnoreCase(String email);

    boolean existsByEmailIgnoreCase(String email);

    Optional<UserAccount> findByIdAndCompanyId(UUID id, UUID companyId);

    List<UserAccount> findByCompanyIdAndStatusOrderByFullNameAsc(UUID companyId, String status);

    List<UserAccount> findByCompanyIdAndRoleAndStatus(UUID companyId, String role, String status);

    long countByCompanyIdAndRoleAndStatus(UUID companyId, String role, String status);
}
