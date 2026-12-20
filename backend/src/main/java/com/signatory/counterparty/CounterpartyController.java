package com.signatory.counterparty;

import com.signatory.common.ApiResponse;
import com.signatory.common.PageResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/counterparties")
public class CounterpartyController {

    private final CounterpartyService counterpartyService;

    public CounterpartyController(CounterpartyService counterpartyService) {
        this.counterpartyService = counterpartyService;
    }

    @GetMapping
    public ApiResponse<PageResponse<CounterpartyService.CounterpartySummaryDto>> list(
            @RequestParam(required = false) String type,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String riskRating,
            @RequestParam(required = false) String query,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "15") int size
    ) {
        return ApiResponse.ok(counterpartyService.list(type, status, riskRating, query, page, size));
    }

    @GetMapping("/options")
    public ApiResponse<List<CounterpartyService.CounterpartyOptionDto>> options() {
        return ApiResponse.ok(counterpartyService.options());
    }

    @GetMapping("/{id}")
    public ApiResponse<CounterpartyService.CounterpartyDetailDto> get(@PathVariable UUID id) {
        return ApiResponse.ok(counterpartyService.get(id));
    }

    @GetMapping("/{id}/workspace")
    public ApiResponse<CounterpartyService.CounterpartyWorkspaceDto> workspace(@PathVariable UUID id) {
        return ApiResponse.ok(counterpartyService.getWorkspace(id));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<CounterpartyService.CounterpartyDetailDto> create(
            @Valid @RequestBody CounterpartyService.CounterpartyUpsertRequest request
    ) {
        return ApiResponse.ok("Counterparty created.", counterpartyService.create(request));
    }

    @PutMapping("/{id}")
    public ApiResponse<CounterpartyService.CounterpartyDetailDto> update(
            @PathVariable UUID id,
            @Valid @RequestBody CounterpartyService.CounterpartyUpsertRequest request
    ) {
        return ApiResponse.ok("Counterparty updated.", counterpartyService.update(id, request));
    }
}
