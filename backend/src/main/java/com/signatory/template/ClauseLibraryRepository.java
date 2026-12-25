package com.signatory.template;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.Optional;
import java.util.UUID;

public interface ClauseLibraryRepository extends JpaRepository<ClauseLibraryItem, UUID>, JpaSpecificationExecutor<ClauseLibraryItem> {

    Optional<ClauseLibraryItem> findByIdAndCompanyId(UUID id, UUID companyId);

    boolean existsByCompanyId(UUID companyId);
}
