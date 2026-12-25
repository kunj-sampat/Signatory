package com.signatory.analytics;

import com.signatory.common.ApiResponse;
import com.signatory.common.DownloadHeaderUtil;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;

@RestController
@RequestMapping("/api/v1/analytics")
public class AnalyticsController {

    private static final String XLSX_MIME = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";

    private final AnalyticsService analyticsService;
    private final ExcelExportService excelExportService;

    public AnalyticsController(AnalyticsService analyticsService, ExcelExportService excelExportService) {
        this.analyticsService = analyticsService;
        this.excelExportService = excelExportService;
    }

    @GetMapping
    public ApiResponse<AnalyticsService.AnalyticsResponse> getReport() {
        return ApiResponse.ok(analyticsService.getReport());
    }

    @GetMapping("/risk-dashboard")
    public ApiResponse<AnalyticsService.RiskDashboardDto> getRiskDashboard() {
        return ApiResponse.ok(analyticsService.getRiskDashboard());
    }

    @GetMapping("/export.json")
    public ResponseEntity<java.util.List<java.util.Map<String, Object>>> exportJson() {
        String filename = "signatory-contracts-export-" + LocalDate.now() + ".json";
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, DownloadHeaderUtil.contentDisposition("attachment", filename))
                .header("X-Content-Type-Options", "nosniff")
                .contentType(MediaType.APPLICATION_JSON)
                .body(analyticsService.exportContractsJson());
    }

    @GetMapping("/export.csv")
    public ResponseEntity<byte[]> exportCsv() {
        String csv = analyticsService.exportContractsCsv();
        byte[] csvBytes = csv.getBytes(StandardCharsets.UTF_8);
        byte[] withBom = new byte[3 + csvBytes.length];
        withBom[0] = (byte) 0xEF;
        withBom[1] = (byte) 0xBB;
        withBom[2] = (byte) 0xBF;
        System.arraycopy(csvBytes, 0, withBom, 3, csvBytes.length);

        String filename = "signatory-contracts-export-" + LocalDate.now() + ".csv";
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, DownloadHeaderUtil.contentDisposition("attachment", filename))
                .header("X-Content-Type-Options", "nosniff")
                .contentType(MediaType.parseMediaType("text/csv; charset=UTF-8"))
                .body(withBom);
    }

    @GetMapping("/export.xlsx")
    public ResponseEntity<byte[]> exportContractsXlsx(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String contractType,
            @RequestParam(defaultValue = "false") boolean missingData,
            @RequestParam(required = false) String query
    ) {
        byte[] xlsx = excelExportService.exportContractsWorkbook(status, contractType, missingData, query);
        String filename = "signatory-contracts-report-" + LocalDate.now() + ".xlsx";
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, DownloadHeaderUtil.contentDisposition("attachment", filename))
                .header("X-Content-Type-Options", "nosniff")
                .contentType(MediaType.parseMediaType(XLSX_MIME))
                .body(xlsx);
    }

    @GetMapping("/report.xlsx")
    public ResponseEntity<byte[]> exportAnalyticsXlsx() {
        byte[] xlsx = excelExportService.exportAnalyticsWorkbook();
        String filename = "signatory-analytics-report-" + LocalDate.now() + ".xlsx";
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, DownloadHeaderUtil.contentDisposition("attachment", filename))
                .header("X-Content-Type-Options", "nosniff")
                .contentType(MediaType.parseMediaType(XLSX_MIME))
                .body(xlsx);
    }
}
