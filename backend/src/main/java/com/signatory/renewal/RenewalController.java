package com.signatory.renewal;

import com.signatory.common.ApiResponse;
import com.signatory.security.SecurityUtils;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/renewals")
public class RenewalController {

    private final RenewalService renewalService;

    public RenewalController(RenewalService renewalService) {
        this.renewalService = renewalService;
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
}
