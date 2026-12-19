package com.signatory.audit;

import com.signatory.common.ApiResponse;
import com.signatory.common.PageResponse;
import com.signatory.security.SecurityUtils;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/audit-logs")
public class AuditLogController {

    private final AuditLogService auditLogService;

    public AuditLogController(AuditLogService auditLogService) {
        this.auditLogService = auditLogService;
    }

    @GetMapping
    public ApiResponse<PageResponse<AuditLogService.AuditLogResponse>> list(
            @RequestParam(required = false) String entityType,
            @RequestParam(required = false) UUID entityId,
            @RequestParam(required = false) UUID actorId,
            @RequestParam(required = false) String action,
            @RequestParam(required = false) String query,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant toDate,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        SecurityUtils.requireAnyRole("ADMIN", "LEGAL_MANAGER", "APPROVER", "EMPLOYEE");
        return ApiResponse.ok(auditLogService.list(entityType, entityId, actorId, action, query, fromDate, toDate, page, size));
    }

    @GetMapping("/verify")
    public ApiResponse<AuditLogService.ChainVerificationResult> verifyChain() {
        SecurityUtils.requireAnyRole("ADMIN", "LEGAL_MANAGER", "APPROVER");
        return ApiResponse.ok(auditLogService.verifyChain());
    }
}
