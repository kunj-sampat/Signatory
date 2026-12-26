package com.signatory.audit;

import com.signatory.common.CsvUtils;
import com.signatory.common.CursorUtils;
import com.signatory.common.PageResponse;
import com.signatory.security.JwtService;
import com.signatory.security.SecurityUtils;
import com.signatory.security.UserPrincipal;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.TypedQuery;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class AuditLogService {

    private static final String GENESIS_HASH = "0000000000000000000000000000000000000000000000000000000000000000";

    @PersistenceContext
    private EntityManager em;

    private final AuditLogRepository auditLogRepository;
    private final ConcurrentHashMap<UUID, Object> companyChainLocks = new ConcurrentHashMap<>();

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
        Object lock = companyChainLocks.computeIfAbsent(companyId, k -> new Object());
        synchronized (lock) {
            Instant createdAt = Instant.now().truncatedTo(ChronoUnit.MILLIS);
            String prevHash = auditLogRepository
                    .findTopByCompanyIdAndEntryHashIsNotNullOrderByCreatedAtDescIdDesc(companyId)
                    .map(AuditLog::getEntryHash)
                    .orElse(GENESIS_HASH);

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
            entry.setIpAddress(resolveCurrentClientIp());
            entry.setCreatedAt(createdAt);
            entry.setPrevHash(prevHash);
            entry.setEntryHash(computeEntryHash(entry, prevHash));
            auditLogRepository.save(entry);
        }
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
            String queryText,
            Instant fromDate,
            Instant toDate,
            int page,
            int size
    ) {
        return list(entityType, entityId, actorId, action, queryText, fromDate, toDate, null, page, size);
    }

    /** Keyset cursor pagination on audit_logs using (created_at, id) < (:cursorTs, :cursorId) — zero OFFSET. */
    @Transactional(readOnly = true)
    public PageResponse<AuditLogResponse> list(
            String entityType,
            UUID entityId,
            UUID actorId,
            String action,
            String queryText,
            Instant fromDate,
            Instant toDate,
            String cursor,
            int page,
            int size
    ) {
        UserPrincipal current = SecurityUtils.currentUser();
        UUID effectiveActorFilter = "EMPLOYEE".equals(current.role()) ? current.userId() : actorId;
        int safeSize = Math.min(Math.max(size, 1), 100);
        CursorUtils.CursorPoint cp = CursorUtils.decode(cursor);

        Specification<AuditLog> baseSpec = (root, query, cb) -> {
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
            String q = blankToNull(queryText);
            if (q != null) {
                String pattern = "%" + q.toLowerCase() + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(cb.coalesce(root.get("actorName"), "")), pattern),
                        cb.like(cb.lower(cb.coalesce(root.get("actorEmail"), "")), pattern),
                        cb.like(cb.lower(cb.coalesce(root.get("entityLabel"), "")), pattern),
                        cb.like(cb.lower(root.get("action")), pattern)
                ));
            }
            if (fromDate != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("createdAt"), fromDate));
            }
            if (toDate != null) {
                predicates.add(cb.lessThanOrEqualTo(root.get("createdAt"), toDate));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };

        long totalElements = auditLogRepository.count(baseSpec);

        var cb = em.getCriteriaBuilder();
        var cq = cb.createQuery(AuditLog.class);
        var root = cq.from(AuditLog.class);
        List<Predicate> preds = new ArrayList<>();
        preds.add(baseSpec.toPredicate(root, cq, cb));
        if (cp != null) {
            preds.add(cb.lessThanOrEqualTo(root.get("createdAt"), cp.timestamp()));
            preds.add(cb.or(
                    cb.lessThan(root.get("createdAt"), cp.timestamp()),
                    cb.and(
                            cb.equal(root.get("createdAt"), cp.timestamp()),
                            cb.lessThan(root.get("id"), cp.id())
                    )
            ));
        }
        cq.where(preds.toArray(Predicate[]::new));
        cq.orderBy(cb.desc(root.get("createdAt")), cb.desc(root.get("id")));

        TypedQuery<AuditLog> tq = em.createQuery(cq);
        if (cp == null && page > 0) {
            tq.setFirstResult(page * safeSize);
        }
        tq.setMaxResults(safeSize + 1);

        List<AuditLogResponse> fetched = tq.getResultList().stream().map(AuditLogResponse::from).toList();
        boolean hasNext = fetched.size() > safeSize;
        List<AuditLogResponse> items = hasNext ? fetched.subList(0, safeSize) : fetched;
        String nextCursor = hasNext && !items.isEmpty()
                ? CursorUtils.encode(items.get(items.size() - 1).createdAt(), items.get(items.size() - 1).id())
                : null;
        return PageResponse.cursor(items, page, safeSize, totalElements, hasNext, cp != null || page > 0, nextCursor);
    }

    @Transactional(readOnly = true)
    public ChainVerificationResult verifyChain() {
        UUID companyId = SecurityUtils.currentCompanyId();
        List<AuditLog> entries = auditLogRepository.findByCompanyIdOrderByCreatedAtAscIdAsc(companyId);

        long checked = 0;
        long legacyUnchained = 0;
        String expectedPrev = GENESIS_HASH;
        String latestHash = null;

        for (AuditLog entry : entries) {
            if (entry.getEntryHash() == null) {
                legacyUnchained++;
                continue;
            }
            if (!expectedPrev.equals(entry.getPrevHash())) {
                return new ChainVerificationResult(
                        false, checked, legacyUnchained, entry.getId(), latestHash,
                        "Chain link mismatch detected at audit entry " + entry.getId()
                );
            }
            String recomputed = computeEntryHash(entry, expectedPrev);
            if (!recomputed.equals(entry.getEntryHash())) {
                return new ChainVerificationResult(
                        false, checked, legacyUnchained, entry.getId(), latestHash,
                        "Hash digest mismatch detected at audit entry " + entry.getId()
                );
            }
            expectedPrev = entry.getEntryHash();
            latestHash = entry.getEntryHash();
            checked++;
        }

        String msg = checked == 0
                ? "No hash-chained entries yet."
                : "Verified " + checked + " tamper-evident audit entries.";
        return new ChainVerificationResult(true, checked, legacyUnchained, null, latestHash, msg);
    }

    private String computeEntryHash(AuditLog entry, String prevHash) {
        long millis = entry.getCreatedAt().toEpochMilli();
        String canonical = String.join("|",
                safeStr(entry.getCompanyId()),
                safeStr(entry.getActorId()),
                safeStr(entry.getAction()),
                safeStr(entry.getEntityType()),
                safeStr(entry.getEntityId()),
                safeStr(entry.getEntityLabel()),
                String.valueOf(millis),
                prevHash
        );
        return JwtService.sha256Hex(canonical);
    }

    private String safeStr(Object o) {
        return o == null ? "" : o.toString();
    }

    private String blankToNull(String val) {
        return (val == null || val.isBlank()) ? null : val.trim();
    }

    private String resolveCurrentClientIp() {
        try {
            if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
                var req = attrs.getRequest();
                String fwd = req.getHeader("X-Forwarded-For");
                if (fwd != null && !fwd.isBlank()) {
                    return fwd.split(",")[0].trim();
                }
                return req.getRemoteAddr();
            }
        } catch (Exception ignored) {}
        return null;
    }

    @Transactional(readOnly = true)
    public byte[] exportAuditCsv(String entityType, String queryText) {
        var page = list(entityType, null, null, null, queryText, null, null, 0, 500);
        List<String> headers = List.of("Timestamp", "Actor", "Actor Email", "Action", "Entity Type", "Target", "Entry Hash");
        List<Object[]> rows = new ArrayList<>();
        for (AuditLogResponse item : page.items()) {
            rows.add(new Object[]{
                    item.createdAt(),
                    item.actorName() != null ? item.actorName() : "System",
                    item.actorEmail() != null ? item.actorEmail() : "",
                    item.action(),
                    item.entityType(),
                    item.entityLabel() != null ? item.entityLabel() : "",
                    item.entryHash() != null ? item.entryHash() : "legacy"
            });
        }
        return CsvUtils.toCsvWithBom(headers, rows);
    }

    public record ChainVerificationResult(
            boolean valid,
            long checkedCount,
            long legacyUnchainedCount,
            UUID brokenAtId,
            String latestHash,
            String message
    ) {}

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
            String prevHash,
            String entryHash,
            Instant createdAt
    ) {
        static AuditLogResponse from(AuditLog a) {
            return new AuditLogResponse(
                    a.getId(), a.getActorId(), a.getActorEmail(), a.getActorName(),
                    a.getAction(), a.getEntityType(), a.getEntityId(), a.getEntityLabel(),
                    a.getDetails(), a.getPrevHash(), a.getEntryHash(), a.getCreatedAt()
            );
        }
    }
}
