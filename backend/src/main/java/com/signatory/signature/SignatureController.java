package com.signatory.signature;

import com.signatory.common.ApiResponse;
import com.signatory.common.DownloadHeaderUtil;
import com.signatory.common.PageResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/signatures")
public class SignatureController {

    private final SignatureService signatureService;

    public SignatureController(SignatureService signatureService) {
        this.signatureService = signatureService;
    }

    @GetMapping
    public ApiResponse<PageResponse<SignatureService.SignatureItemDto>> list(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) UUID contractId,
            @RequestParam(required = false) String query,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "15") int size
    ) {
        return ApiResponse.ok(signatureService.list(status, contractId, query, page, size));
    }

    @GetMapping("/contracts/{contractId}")
    public ApiResponse<List<SignatureService.SignatureItemDto>> listForContract(@PathVariable UUID contractId) {
        return ApiResponse.ok(signatureService.listForContract(contractId));
    }

    @PostMapping("/contracts/{contractId}")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<SignatureService.CreatedSignatureDto> create(
            @PathVariable UUID contractId,
            @Valid @RequestBody SignatureService.CreateSignatureRequest request
    ) {
        return ApiResponse.ok("Signature request created.", signatureService.createRequest(contractId, request));
    }

    @PostMapping("/{id}/cancel")
    public ApiResponse<Void> cancel(@PathVariable UUID id) {
        signatureService.cancelRequest(id);
        return ApiResponse.message("Signature request cancelled.");
    }

    @PostMapping("/{id}/remind")
    public ApiResponse<SignatureService.CreatedSignatureDto> remind(@PathVariable UUID id) {
        return ApiResponse.ok("Signature reminder sent.", signatureService.remindRequest(id));
    }

    @GetMapping("/{id}/certificate.pdf")
    public ResponseEntity<byte[]> certificatePdf(@PathVariable UUID id) {
        var payload = signatureService.generateCompletionCertificatePdf(id);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, DownloadHeaderUtil.contentDisposition("attachment", payload.fileName()))
                .header("X-Content-Type-Options", "nosniff")
                .contentType(MediaType.APPLICATION_PDF)
                .body(payload.pdfBytes());
    }

    @GetMapping("/public/{token}")
    public ApiResponse<SignatureService.PublicSignatureDetailDto> getPublic(@PathVariable String token) {
        return ApiResponse.ok(signatureService.getPublicByToken(token));
    }

    @PostMapping("/public/{token}/sign")
    public ApiResponse<Void> signPublic(
            @PathVariable String token,
            @Valid @RequestBody SignatureService.PublicSignAction request,
            HttpServletRequest httpRequest
    ) {
        signatureService.signByToken(token, request, extractIp(httpRequest));
        return ApiResponse.message("Agreement signed successfully.");
    }

    @PostMapping("/public/{token}/decline")
    public ApiResponse<Void> declinePublic(
            @PathVariable String token,
            @RequestBody(required = false) SignatureService.PublicDeclineAction request,
            HttpServletRequest httpRequest
    ) {
        signatureService.declineByToken(token, request, extractIp(httpRequest));
        return ApiResponse.message("Signature request declined.");
    }

    private String extractIp(HttpServletRequest req) {
        String fwd = req.getHeader("X-Forwarded-For");
        if (fwd != null && !fwd.isBlank()) {
            return fwd.split(",")[0].trim();
        }
        return req.getRemoteAddr();
    }
}
