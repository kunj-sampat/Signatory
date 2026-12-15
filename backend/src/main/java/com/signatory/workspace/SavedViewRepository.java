package com.signatory.workspace;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SavedViewRepository extends JpaRepository<SavedView, UUID> {
    List<SavedView> findByCompanyIdOrderByCreatedAtAsc(UUID companyId);
    Optional<SavedView> findByIdAndCompanyId(UUID id, UUID companyId);
}
