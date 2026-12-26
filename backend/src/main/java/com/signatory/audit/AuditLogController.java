package com.signatory.audit;

import com.signatory.analytics.ExcelExportService;
import com.signatory.common.ApiResponse;
import com.signatory.common.DownloadHeaderUtil;
import com.signatory.common.PageResponse;
import com.signatory.security.SecurityUtils;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/audit-logs")
public class AuditLogController {

    private static final String XLSX_MIME = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";

    private final AuditLogService auditLogService;
    private final ExcelExportService excelExportService;

    public AuditLogController(AuditLogService auditLogService, ExcelExportService excelExportService) {
        this.auditLogService = auditLogService;
        this.excelExportService = excelExportService;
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
            @RequestParam(required = false) String cursor,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        SecurityUtils.requireAnyRole("ADMIN", "LEGAL_MANAGER", "APPROVER", "EMPLOYEE");
        return ApiResponse.ok(auditLogService.list(entityType, entityId, actorId, action, query, fromDate, toDate, cursor, page, size));
    }

    @GetMapping("/verify")
    public ApiResponse<AuditLogService.ChainVerificationResult> verifyChain() {
        SecurityUtils.requireAnyRole("ADMIN", "LEGAL_MANAGER", "APPROVER");
        return ApiResponse.ok(auditLogService.verifyChain());
    }

    @GetMapping("/export.xlsx")
    public ResponseEntity<byte[]> exportXlsx(
            @RequestParam(required = false) String entityType,
            @RequestParam(required = false) String query
    ) {
        SecurityUtils.requireAnyRole("ADMIN", "LEGAL_MANAGER", "APPROVER", "EMPLOYEE");
        byte[] xlsx = excelExportService.exportAuditWorkbook(entityType, query);
        String filename = "signatory-audit-report-" + LocalDate.now() + ".xlsx";
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, DownloadHeaderUtil.contentDisposition("attachment", filename))
                .header("X-Content-Type-Options", "nosniff")
                .contentType(MediaType.parseMediaType(XLSX_MIME))
                .body(xlsx);
    }

    @GetMapping("/export.csv")
    public ResponseEntity<byte[]> exportCsv(
            @RequestParam(required = false) String entityType,
            @RequestParam(required = false) String query
    ) {
        SecurityUtils.requireAnyRole("ADMIN", "LEGAL_MANAGER", "APPROVER", "EMPLOYEE");
        byte[] csv = auditLogService.exportAuditCsv(entityType, query);
        String filename = "signatory-audit-export-" + LocalDate.now() + ".csv";
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, DownloadHeaderUtil.contentDisposition("attachment", filename))
                .header("X-Content-Type-Options", "nosniff")
                .contentType(MediaType.parseMediaType("text/csv; charset=UTF-8"))
                .body(csv);
    }
}
