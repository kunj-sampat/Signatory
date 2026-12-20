package com.signatory.workspace;

import com.signatory.common.ApiResponse;
import com.signatory.common.PageResponse;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/workspace")
public class WorkspaceController {

    private final WorkspaceService workspaceService;

    public WorkspaceController(WorkspaceService workspaceService) {
        this.workspaceService = workspaceService;
    }

    @GetMapping("/company")
    public ApiResponse<WorkspaceService.CompanyResponse> getCompany() {
        return ApiResponse.ok(workspaceService.getCurrentCompany());
    }

    @PutMapping("/company")
    public ApiResponse<WorkspaceService.CompanyResponse> updateCompany(
            @Valid @RequestBody WorkspaceService.UpdateCompanyRequest request
    ) {
        return ApiResponse.ok("Workspace settings updated.", workspaceService.updateCurrentCompany(request));
    }

    @GetMapping("/users/directory")
    public ApiResponse<List<WorkspaceService.UserSummary>> listDirectory() {
        return ApiResponse.ok(workspaceService.listActiveDirectoryUsers());
    }

    @GetMapping("/users")
    public ApiResponse<PageResponse<WorkspaceService.UserResponse>> listUsers(
            @RequestParam(required = false) String role,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String query,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        return ApiResponse.ok(workspaceService.listUsers(role, status, query, page, size));
    }

    @PostMapping("/users")
    public ApiResponse<WorkspaceService.UserResponse> createUser(
            @Valid @RequestBody WorkspaceService.CreateUserRequest request
    ) {
        return ApiResponse.ok("Workspace member created.", workspaceService.createWorkspaceUser(request));
    }

    @PutMapping("/users/{id}")
    public ApiResponse<WorkspaceService.UserResponse> updateUser(
            @PathVariable UUID id,
            @Valid @RequestBody WorkspaceService.UpdateUserRequest request
    ) {
        return ApiResponse.ok("Member updated.", workspaceService.updateUser(id, request));
    }

    @GetMapping("/saved-views")
    public ApiResponse<List<WorkspaceService.SavedViewResponse>> listSavedViews() {
        return ApiResponse.ok(workspaceService.listSavedViews());
    }

    @PostMapping("/saved-views")
    public ApiResponse<WorkspaceService.SavedViewResponse> createSavedView(
            @Valid @RequestBody WorkspaceService.CreateSavedViewRequest request
    ) {
        return ApiResponse.ok("View saved.", workspaceService.createSavedView(request));
    }

    @DeleteMapping("/saved-views/{id}")
    public ApiResponse<Void> deleteSavedView(@PathVariable UUID id) {
        workspaceService.deleteSavedView(id);
        return ApiResponse.message("Saved view deleted.");
    }

    @GetMapping("/invitations")
    public ApiResponse<List<WorkspaceService.InvitationResponse>> listInvitations() {
        return ApiResponse.ok(workspaceService.listInvitations());
    }

    @PostMapping("/invitations")
    public ApiResponse<WorkspaceService.InvitationResponse> createInvitation(
            @Valid @RequestBody WorkspaceService.CreateInvitationRequest request
    ) {
        return ApiResponse.ok("Invitation created.", workspaceService.createInvitation(request));
    }

    @DeleteMapping("/invitations/{id}")
    public ApiResponse<Void> revokeInvitation(@PathVariable UUID id) {
        workspaceService.revokeInvitation(id);
        return ApiResponse.message("Invitation revoked.");
    }

    @GetMapping("/governance")
    public ApiResponse<WorkspaceService.GovernanceResponse> getGovernance() {
        return ApiResponse.ok(workspaceService.getGovernance());
    }

    @PutMapping("/governance")
    public ApiResponse<WorkspaceService.GovernanceResponse> updateGovernance(
            @Valid @RequestBody WorkspaceService.UpdateGovernanceRequest request
    ) {
        return ApiResponse.ok("Workspace governance updated.", workspaceService.updateGovernance(request));
    }

    @PostMapping("/impersonate/{userId}")
    public ApiResponse<WorkspaceService.ImpersonationResponse> impersonate(@PathVariable UUID userId) {
        return ApiResponse.ok("Scoped impersonation token issued.", workspaceService.impersonateMember(userId));
    }
}
