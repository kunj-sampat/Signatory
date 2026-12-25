package com.signatory.approval;

import com.signatory.common.ApiResponse;
import com.signatory.common.PageResponse;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/approvals")
public class ApprovalController {

    private final ApprovalService approvalService;

    public ApprovalController(ApprovalService approvalService) {
        this.approvalService = approvalService;
    }

    @GetMapping
    public ApiResponse<PageResponse<ApprovalService.ApprovalQueueItemDto>> list(
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "false") boolean mineOnly,
            @RequestParam(required = false) UUID contractId,
            @RequestParam(required = false) String query,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "15") int size
    ) {
        return ApiResponse.ok(approvalService.list(status, mineOnly, contractId, query, page, size));
    }

    @GetMapping("/contracts/{contractId}")
    public ApiResponse<ApprovalService.ContractApprovalDetailDto> getForContract(@PathVariable UUID contractId) {
        return ApiResponse.ok(approvalService.getForContract(contractId));
    }

    @PostMapping("/contracts/{contractId}/assign")
    public ApiResponse<List<ApprovalService.ApprovalQueueItemDto>> assign(
            @PathVariable UUID contractId,
            @Valid @RequestBody ApprovalService.AssignApproversRequest request
    ) {
        return ApiResponse.ok("Approvers assigned.", approvalService.assignApprovers(contractId, request));
    }

    @PostMapping("/{approvalId}/decide")
    public ApiResponse<ApprovalService.ApprovalQueueItemDto> decide(
            @PathVariable UUID approvalId,
            @Valid @RequestBody ApprovalService.ApprovalDecisionRequest request
    ) {
        return ApiResponse.ok("Approval decision recorded.", approvalService.decide(approvalId, request));
    }

    @PostMapping("/{approvalId}/delegate")
    public ApiResponse<ApprovalService.ApprovalQueueItemDto> delegate(
            @PathVariable UUID approvalId,
            @Valid @RequestBody ApprovalService.DelegateApprovalRequest request
    ) {
        return ApiResponse.ok("Approval delegated.", approvalService.delegate(approvalId, request));
    }

    @PostMapping("/contracts/{contractId}/comments")
    public ApiResponse<List<ApprovalService.ApprovalHistoryDto>> addComment(
            @PathVariable UUID contractId,
            @Valid @RequestBody ApprovalService.ApprovalCommentRequest request
    ) {
        return ApiResponse.ok("Comment added.", approvalService.addComment(contractId, request));
    }

    @PostMapping("/run-sla-check")
    public ApiResponse<ApprovalService.SlaSweepResult> runSlaCheck() {
        var result = approvalService.runSlaCheckForCurrentCompany();
        return ApiResponse.ok("Approval SLA check finished (" + result.escalatedCount() + " escalated).", result);
    }
}
