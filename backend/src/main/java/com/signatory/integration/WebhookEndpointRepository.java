package com.signatory.integration;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface WebhookEndpointRepository extends JpaRepository<WebhookEndpoint, UUID> {
    List<WebhookEndpoint> findByCompanyIdOrderByCreatedAtDesc(UUID companyId);
    List<WebhookEndpoint> findByCompanyIdAndActiveTrue(UUID companyId);
    Optional<WebhookEndpoint> findByIdAndCompanyId(UUID id, UUID companyId);
}
