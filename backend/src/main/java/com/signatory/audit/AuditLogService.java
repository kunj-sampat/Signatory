package com.signatory.audit;

import com.signatory.common.PageResponse;
import com.signatory.security.SecurityUtils;
import com.signatory.security.UserPrincipal;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import jakarta.persistence.criteria.Predicate;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class AuditLogService {

    private final AuditLogRepository auditLogRepository;

    public AuditLogService(AuditLogRepository auditLogRepository) {
        this.auditLogRepository = auditLogRepository;
    }

    @Transactional
    public void record(
            UUID companyId,
            UUID actorId,
            String actorEmail,
            String actorName,
            String action,
            String entityType,
            UUID entityId,
            String entityLabel,
            Map<String, Object> details
    ) {
        AuditLog entry = new AuditLog();
        entry.setCompanyId(companyId);
        entry.setActorId(actorId);
        entry.setActorEmail(actorEmail);
        entry.setActorName(actorName);
        entry.setAction(action);
        entry.setEntityType(entityType);
        entry.setEntityId(entityId);
        entry.setEntityLabel(entityLabel);
        entry.setDetails(details);
        auditLogRepository.save(entry);
    }

    @Transactional
    public void recordCurrent(String action, String entityType, UUID entityId, String entityLabel, Map<String, Object> details) {
        UserPrincipal current = SecurityUtils.currentUser();
        record(current.companyId(), current.userId(), current.email(), current.fullName(),
                action, entityType, entityId, entityLabel, details);
    }

    @Transactional(readOnly = true)
    public PageResponse<AuditLogResponse> list(
            String entityType,
            UUID entityId,
            UUID actorId,
            String action,
            Instant fromDate,
            Instant toDate,
            int page,
            int size
    ) {
        UserPrincipal current = SecurityUtils.currentUser();
        UUID effectiveActorFilter = "EMPLOYEE".equals(current.role()) ? current.userId() : actorId;
        int safeSize = Math.min(Math.max(size, 1), 100);

        Specification<AuditLog> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("companyId"), current.companyId()));
            if (blankToNull(entityType) != null) {
                predicates.add(cb.equal(root.get("entityType"), entityType.trim()));
            }
            if (entityId != null) {
                predicates.add(cb.equal(root.get("entityId"), entityId));
            }
            if (effectiveActorFilter != null) {
                predicates.add(cb.equal(root.get("actorId"), effectiveActorFilter));
            }
            if (blankToNull(action) != null) {
                predicates.add(cb.equal(root.get("action"), action.trim()));
            }
            if (fromDate != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("createdAt"), fromDate));
            }
            if (toDate != null) {
                predicates.add(cb.lessThanOrEqualTo(root.get("createdAt"), toDate));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };

        var result = auditLogRepository.findAll(
                spec,
                PageRequest.of(Math.max(page, 0), safeSize, Sort.by(Sort.Direction.DESC, "createdAt"))
        ).map(AuditLogResponse::from);
        return PageResponse.from(result);
    }

    private String blankToNull(String val) {
        return (val == null || val.isBlank()) ? null : val.trim();
    }

    public record AuditLogResponse(
            UUID id,
            UUID actorId,
            String actorEmail,
            String actorName,
            String action,
            String entityType,
            UUID entityId,
            String entityLabel,
            Map<String, Object> details,
            Instant createdAt
    ) {
        static AuditLogResponse from(AuditLog a) {
            return new AuditLogResponse(
                    a.getId(), a.getActorId(), a.getActorEmail(), a.getActorName(),
                    a.getAction(), a.getEntityType(), a.getEntityId(), a.getEntityLabel(),
                    a.getDetails(), a.getCreatedAt()
            );
        }
    }
}
