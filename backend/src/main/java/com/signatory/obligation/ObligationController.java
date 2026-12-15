package com.signatory.obligation;

import com.signatory.common.ApiResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/obligations")
public class ObligationController {

    private final ObligationService obligationService;

    public ObligationController(ObligationService obligationService) {
        this.obligationService = obligationService;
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
}
