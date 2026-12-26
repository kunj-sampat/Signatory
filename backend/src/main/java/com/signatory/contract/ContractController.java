package com.signatory.contract;

import com.signatory.common.ApiResponse;
import com.signatory.common.DownloadHeaderUtil;
import com.signatory.security.JwtService;
import jakarta.validation.Valid;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/contracts")
public class ContractController {

    private final ContractService contractService;
    private final ContractComparisonService comparisonService;
    private final ContractCommentService commentService;
    private final BulkImportService bulkImportService;

    public ContractController(
            ContractService contractService,
            ContractComparisonService comparisonService,
            ContractCommentService commentService,
            BulkImportService bulkImportService
    ) {
        this.contractService = contractService;
        this.comparisonService = comparisonService;
        this.commentService = commentService;
        this.bulkImportService = bulkImportService;
    }

    @GetMapping
    public ApiResponse<ContractService.ContractListBundle> list(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String contractType,
            @RequestParam(required = false) UUID counterpartyId,
            @RequestParam(required = false) UUID ownerId,
            @RequestParam(defaultValue = "false") boolean includeArchived,
            @RequestParam(defaultValue = "false") boolean missingData,
            @RequestParam(required = false) String tag,
            @RequestParam(required = false) String query,
            @RequestParam(defaultValue = "updatedAt") String sortBy,
            @RequestParam(defaultValue = "desc") String sortDir,
            @RequestParam(required = false) String cursor,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size
    ) {
        return ApiResponse.ok(contractService.list(
                status, contractType, counterpartyId, ownerId,
                includeArchived, missingData, tag, query, sortBy, sortDir, cursor, page, size
        ));
    }

    @GetMapping("/comparable-options")
    public ApiResponse<List<ContractService.ContractCompareOptionDto>> comparableOptions() {
        return ApiResponse.ok(contractService.comparableOptions());
    }

    @GetMapping("/compare")
    public ApiResponse<ContractComparisonService.ComparisonResult> compare(
            @RequestParam(required = false) UUID leftVersionId,
            @RequestParam(required = false) UUID rightVersionId,
            @RequestParam(required = false) UUID leftContractId,
            @RequestParam(required = false) UUID rightContractId
    ) {
        return ApiResponse.ok(comparisonService.compare(leftVersionId, rightVersionId, leftContractId, rightContractId));
    }

    @GetMapping("/{id}")
    public ResponseEntity<ApiResponse<ContractService.ContractDetailDto>> get(@PathVariable UUID id, WebRequest request) {
        var dto = contractService.get(id);
        String etag = "\"" + JwtService.sha256Hex(dto.id() + ":" + dto.version() + ":" + dto.updatedAt()) + "\"";
        if (request.checkNotModified(etag)) {
            return ResponseEntity.status(HttpStatus.NOT_MODIFIED)
                    .cacheControl(CacheControl.noCache().cachePrivate())
                    .eTag(etag)
                    .build();
        }
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noCache().cachePrivate())
                .eTag(etag)
                .body(ApiResponse.ok(dto));
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<ContractService.ContractDetailDto> createMultipart(
            @Valid @RequestPart("contract") ContractService.ContractUpsertRequest request,
            @RequestPart(value = "file", required = false) MultipartFile file
    ) {
        return ApiResponse.ok("Contract created.", contractService.create(request, file));
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<ContractService.ContractDetailDto> createJson(
            @Valid @RequestBody ContractService.ContractUpsertRequest request
    ) {
        return ApiResponse.ok("Contract created.", contractService.create(request, null));
    }

    @PutMapping("/{id}")
    public ApiResponse<ContractService.ContractDetailDto> update(
            @PathVariable UUID id,
            @Valid @RequestBody ContractService.ContractUpsertRequest request
    ) {
        return ApiResponse.ok("Contract updated.", contractService.update(id, request));
    }

    @PostMapping("/{id}/archive")
    public ApiResponse<Void> archive(@PathVariable UUID id) {
        contractService.archive(id);
        return ApiResponse.message("Contract archived.");
    }

    @PostMapping("/{id}/restore")
    public ApiResponse<Void> restore(@PathVariable UUID id) {
        contractService.restore(id);
        return ApiResponse.message("Contract restored to draft.");
    }

    @PostMapping("/{id}/terminate")
    public ApiResponse<Void> terminate(
            @PathVariable UUID id,
            @RequestBody(required = false) TerminateRequest request
    ) {
        contractService.terminate(id, request != null ? request.reason() : null);
        return ApiResponse.message("Contract terminated.");
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> softDelete(@PathVariable UUID id) {
        contractService.softDelete(id);
        return ApiResponse.message("Contract moved to trash.");
    }

    @PostMapping(value = "/import.csv", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<ContractService.BulkImportResult> importCsv(@RequestPart("file") MultipartFile file) {
        return ApiResponse.ok("Contracts imported.", contractService.importContractsCsv(file));
    }

    @GetMapping("/import/template.csv")
    public ResponseEntity<byte[]> importTemplateCsv() {
        byte[] raw = bulkImportService.sampleCsvTemplate().getBytes(java.nio.charset.StandardCharsets.UTF_8);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, DownloadHeaderUtil.contentDisposition("attachment", "signatory-import-template.csv"))
                .header("X-Content-Type-Options", "nosniff")
                .contentType(MediaType.parseMediaType("text/csv; charset=UTF-8"))
                .body(raw);
    }

    @GetMapping("/import/template.xlsx")
    public ResponseEntity<byte[]> importTemplateXlsx() {
        byte[] xlsx = bulkImportService.sampleExcelTemplate();
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, DownloadHeaderUtil.contentDisposition("attachment", "signatory-import-template.xlsx"))
                .header("X-Content-Type-Options", "nosniff")
                .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .body(xlsx);
    }

    @PostMapping(value = "/import/preview", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<BulkImportService.BulkImportPreviewDto> previewImport(
            @RequestPart("file") MultipartFile file,
            @RequestParam(value = "columnMapping", required = false) String columnMapping
    ) {
        return ApiResponse.ok(bulkImportService.preview(file, columnMapping));
    }

    @PostMapping(value = "/import/execute", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<BulkImportService.BulkImportExecuteDto> executeImport(
            @RequestPart("file") MultipartFile file,
            @RequestParam(value = "columnMapping", required = false) String columnMapping,
            @RequestParam(value = "skipDuplicates", defaultValue = "true") boolean skipDuplicates
    ) {
        return ApiResponse.ok("Bulk import completed.", bulkImportService.execute(file, columnMapping, skipDuplicates));
    }

    @GetMapping("/{id}/comments")
    public ApiResponse<List<ContractCommentService.CommentDto>> listComments(@PathVariable UUID id) {
        return ApiResponse.ok(commentService.list(id));
    }

    @PostMapping("/{id}/comments")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<ContractCommentService.CommentDto> addComment(
            @PathVariable UUID id,
            @Valid @RequestBody ContractCommentService.CreateCommentRequest request
    ) {
        return ApiResponse.ok("Comment posted.", commentService.create(id, request));
    }

    @DeleteMapping("/{id}/comments/{commentId}")
    public ApiResponse<Void> deleteComment(@PathVariable UUID id, @PathVariable UUID commentId) {
        commentService.delete(id, commentId);
        return ApiResponse.message("Comment removed.");
    }

    public record TerminateRequest(String reason) {}

    @GetMapping("/{id}/versions")
    public ApiResponse<List<ContractService.VersionDto>> listVersions(@PathVariable UUID id) {
        return ApiResponse.ok(contractService.listVersions(id));
    }

    @PostMapping(value = "/{id}/versions", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<ContractService.VersionDto> uploadVersion(
            @PathVariable UUID id,
            @RequestPart("file") MultipartFile file,
            @RequestParam(required = false) String changeSummary
    ) {
        return ApiResponse.ok("New version uploaded.", contractService.uploadNewVersion(id, file, changeSummary));
    }

    @GetMapping("/{id}/download")
    public ResponseEntity<Resource> downloadCurrent(@PathVariable UUID id) {
        return buildDownloadResponse(contractService.downloadVersion(id, null));
    }

    @GetMapping("/{id}/versions/{versionId}/download")
    public ResponseEntity<Resource> downloadVersion(@PathVariable UUID id, @PathVariable UUID versionId) {
        return buildDownloadResponse(contractService.downloadVersion(id, versionId));
    }

    @GetMapping("/{id}/preview")
    public ResponseEntity<Resource> previewCurrent(@PathVariable UUID id) {
        return buildInlineResponse(contractService.previewVersion(id, null));
    }

    @GetMapping("/{id}/versions/{versionId}/preview")
    public ResponseEntity<Resource> previewVersion(@PathVariable UUID id, @PathVariable UUID versionId) {
        return buildInlineResponse(contractService.previewVersion(id, versionId));
    }

    private ResponseEntity<Resource> buildDownloadResponse(ContractService.DownloadPayload payload) {
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, DownloadHeaderUtil.contentDisposition("attachment", payload.fileName()))
                .header("X-Content-Type-Options", "nosniff")
                .contentType(MediaType.parseMediaType(payload.mimeType()))
                .body(payload.resource());
    }

    private ResponseEntity<Resource> buildInlineResponse(ContractService.PreviewPayload payload) {
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, DownloadHeaderUtil.contentDisposition("inline", payload.fileName()))
                .header("X-Content-Type-Options", "nosniff")
                .contentType(MediaType.parseMediaType(payload.mimeType()))
                .body(payload.resource());
    }
}
