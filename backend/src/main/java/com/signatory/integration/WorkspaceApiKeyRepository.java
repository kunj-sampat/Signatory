package com.signatory.integration;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface WorkspaceApiKeyRepository extends JpaRepository<WorkspaceApiKey, UUID> {
    Optional<WorkspaceApiKey> findByKeyHash(String keyHash);
    Optional<WorkspaceApiKey> findByIdAndCompanyId(UUID id, UUID companyId);
    List<WorkspaceApiKey> findByCompanyIdOrderByCreatedAtDesc(UUID companyId);
}
