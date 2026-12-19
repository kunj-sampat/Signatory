package com.signatory.audit;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AuditLogRepository extends JpaRepository<AuditLog, UUID>, JpaSpecificationExecutor<AuditLog> {
    Optional<AuditLog> findTopByCompanyIdAndEntryHashIsNotNullOrderByCreatedAtDescIdDesc(UUID companyId);
    List<AuditLog> findByCompanyIdOrderByCreatedAtAscIdAsc(UUID companyId);
}
