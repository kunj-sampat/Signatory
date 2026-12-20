package com.signatory.template;

import com.signatory.common.ApiResponse;
import com.signatory.common.PageResponse;
import com.signatory.contract.ContractService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/templates")
public class TemplateController {

    private final TemplateClauseService service;

    public TemplateController(TemplateClauseService service) {
        this.service = service;
    }

    @GetMapping
    public ApiResponse<PageResponse<TemplateClauseService.TemplateDto>> list(
            @RequestParam(required = false) String contractType,
            @RequestParam(required = false) String query,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        return ApiResponse.ok(service.listTemplates(contractType, query, page, size));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<TemplateClauseService.TemplateDto> create(
            @Valid @RequestBody TemplateClauseService.TemplateUpsertRequest request
    ) {
        return ApiResponse.ok("Template created.", service.createTemplate(request));
    }

    @PutMapping("/{id}")
    public ApiResponse<TemplateClauseService.TemplateDto> update(
            @PathVariable UUID id,
            @Valid @RequestBody TemplateClauseService.TemplateUpsertRequest request
    ) {
        return ApiResponse.ok("Template updated.", service.updateTemplate(id, request));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable UUID id) {
        service.deleteTemplate(id);
        return ApiResponse.message("Template deleted.");
    }

    @PostMapping("/{id}/instantiate")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<ContractService.ContractDetailDto> instantiate(
            @PathVariable UUID id,
            @Valid @RequestBody TemplateClauseService.InstantiateTemplateRequest request
    ) {
        return ApiResponse.ok("Draft contract created from template.", service.instantiateTemplate(id, request));
    }
}
