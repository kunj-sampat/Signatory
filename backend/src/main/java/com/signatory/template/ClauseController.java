package com.signatory.template;

import com.signatory.common.ApiResponse;
import com.signatory.common.PageResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/clauses")
public class ClauseController {

    private final TemplateClauseService service;

    public ClauseController(TemplateClauseService service) {
        this.service = service;
    }

    @GetMapping
    public ApiResponse<PageResponse<TemplateClauseService.ClauseDto>> list(
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String riskLevel,
            @RequestParam(required = false) String query,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        return ApiResponse.ok(service.listClauses(category, riskLevel, query, page, size));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<TemplateClauseService.ClauseDto> create(
            @Valid @RequestBody TemplateClauseService.ClauseUpsertRequest request
    ) {
        return ApiResponse.ok("Approved clause added.", service.createClause(request));
    }

    @PutMapping("/{id}")
    public ApiResponse<TemplateClauseService.ClauseDto> update(
            @PathVariable UUID id,
            @Valid @RequestBody TemplateClauseService.ClauseUpsertRequest request
    ) {
        return ApiResponse.ok("Clause updated.", service.updateClause(id, request));
    }

    @PostMapping("/{id}/record-use")
    public ApiResponse<TemplateClauseService.ClauseDto> recordUse(
            @PathVariable UUID id,
            @RequestBody(required = false) RecordUseRequest request
    ) {
        return ApiResponse.ok(service.recordClauseUse(
                id,
                request != null ? request.contractId() : null,
                request != null ? request.templateId() : null
        ));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable UUID id) {
        service.deleteClause(id);
        return ApiResponse.message("Clause deleted.");
    }

    public record RecordUseRequest(UUID contractId, UUID templateId) {}
}
