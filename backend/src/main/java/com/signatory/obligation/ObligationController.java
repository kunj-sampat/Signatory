package com.signatory.obligation;

import com.signatory.analytics.ExcelExportService;
import com.signatory.common.ApiResponse;
import com.signatory.common.DownloadHeaderUtil;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/obligations")
public class ObligationController {

    private static final String XLSX_MIME = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";

    private final ObligationService obligationService;
    private final ExcelExportService excelExportService;

    public ObligationController(ObligationService obligationService, ExcelExportService excelExportService) {
        this.obligationService = obligationService;
        this.excelExportService = excelExportService;
    }

    @GetMapping
    public ApiResponse<ObligationService.ObligationBundleDto> list(
            @RequestParam(required = false) UUID contractId,
            @RequestParam(defaultValue = "false") boolean mineOnly,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String priority,
            @RequestParam(required = false) String query,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "15") int size
    ) {
        return ApiResponse.ok(obligationService.list(contractId, mineOnly, status, priority, query, page, size));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<ObligationService.ObligationDto> create(
            @Valid @RequestBody ObligationService.CreateObligationRequest request
    ) {
        return ApiResponse.ok("Obligation created.", obligationService.create(request));
    }

    @PutMapping("/{id}")
    public ApiResponse<ObligationService.ObligationDto> update(
            @PathVariable UUID id,
            @Valid @RequestBody ObligationService.UpdateObligationRequest request
    ) {
        return ApiResponse.ok("Obligation updated.", obligationService.update(id, request));
    }

    @GetMapping("/export.xlsx")
    public ResponseEntity<byte[]> exportXlsx(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String priority,
            @RequestParam(defaultValue = "false") boolean mineOnly,
            @RequestParam(required = false) String query
    ) {
        byte[] xlsx = excelExportService.exportObligationsWorkbook(status, priority, mineOnly, query);
        String filename = "signatory-obligations-report-" + LocalDate.now() + ".xlsx";
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, DownloadHeaderUtil.contentDisposition("attachment", filename))
                .header("X-Content-Type-Options", "nosniff")
                .contentType(MediaType.parseMediaType(XLSX_MIME))
                .body(xlsx);
    }
}
