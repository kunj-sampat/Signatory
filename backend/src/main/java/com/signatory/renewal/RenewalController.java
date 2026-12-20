package com.signatory.renewal;

import com.signatory.analytics.ExcelExportService;
import com.signatory.common.ApiResponse;
import com.signatory.common.DownloadHeaderUtil;
import com.signatory.security.SecurityUtils;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/renewals")
public class RenewalController {

    private static final String XLSX_MIME = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";

    private final RenewalService renewalService;
    private final ExcelExportService excelExportService;

    public RenewalController(RenewalService renewalService, ExcelExportService excelExportService) {
        this.renewalService = renewalService;
        this.excelExportService = excelExportService;
    }

    @GetMapping
    public ApiResponse<RenewalService.RenewalBundleDto> list(
            @RequestParam(defaultValue = "ALL") String window,
            @RequestParam(required = false) String query,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "15") int size
    ) {
        return ApiResponse.ok(renewalService.listRenewals(window, query, page, size));
    }

    @PostMapping("/{contractId}/renew")
    public ApiResponse<Void> renew(
            @PathVariable UUID contractId,
            @Valid @RequestBody RenewalService.RenewContractRequest request
    ) {
        renewalService.renewContract(contractId, request);
        return ApiResponse.message("Contract renewed and set to Active.");
    }

    @PostMapping("/run-checks")
    public ApiResponse<Void> runChecks() {
        SecurityUtils.requireAnyRole("ADMIN", "LEGAL_MANAGER");
        renewalService.processDailyLifecycleAndReminders();
        return ApiResponse.message("Renewal and obligation lifecycle checks completed.");
    }

    @GetMapping("/alerts")
    public ApiResponse<List<RenewalService.RenewalAlertDto>> listAlerts(@RequestParam(required = false) UUID contractId) {
        return ApiResponse.ok(renewalService.listAlerts(contractId));
    }

    @PostMapping("/alerts/{alertId}/acknowledge")
    public ApiResponse<RenewalService.RenewalAlertDto> acknowledgeAlert(
            @PathVariable UUID alertId,
            @RequestBody(required = false) RenewalService.AcknowledgeAlertRequest request
    ) {
        return ApiResponse.ok("Alert acknowledged.",
                renewalService.acknowledgeAlert(alertId, request != null ? request.note() : null));
    }

    @PostMapping("/alerts/{alertId}/snooze")
    public ApiResponse<RenewalService.RenewalAlertDto> snoozeAlert(
            @PathVariable UUID alertId,
            @Valid @RequestBody RenewalService.SnoozeAlertRequest request
    ) {
        return ApiResponse.ok("Alert snoozed.", renewalService.snoozeAlert(alertId, request.snoozeDays(), request.note()));
    }

    @GetMapping("/export.xlsx")
    public ResponseEntity<byte[]> exportXlsx(
            @RequestParam(defaultValue = "ALL") String window,
            @RequestParam(required = false) String query
    ) {
        byte[] xlsx = excelExportService.exportRenewalsWorkbook(window, query);
        String filename = "signatory-renewals-report-" + LocalDate.now() + ".xlsx";
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, DownloadHeaderUtil.contentDisposition("attachment", filename))
                .header("X-Content-Type-Options", "nosniff")
                .contentType(MediaType.parseMediaType(XLSX_MIME))
                .body(xlsx);
    }
}
