package com.signatory.auth;

import com.signatory.common.ApiResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<AuthService.RegisterResponse> register(@Valid @RequestBody AuthService.RegisterRequest request) {
        return ApiResponse.ok(
                "Workspace registered. Please check your email to verify your account.",
                authService.register(request)
        );
    }

    @PostMapping("/verify-email")
    public ApiResponse<Void> verifyEmailPost(@Valid @RequestBody AuthService.VerifyEmailRequest request) {
        authService.verifyEmail(request.token());
        return ApiResponse.message("Email verified successfully. You can now sign in.");
    }

    @GetMapping("/verify-email")
    public ApiResponse<Void> verifyEmailGet(@RequestParam String token) {
        authService.verifyEmail(token);
        return ApiResponse.message("Email verified successfully. You can now sign in.");
    }

    @PostMapping("/resend-verification")
    public ApiResponse<Void> resendVerification(@Valid @RequestBody AuthService.ResendVerificationRequest request) {
        authService.resendVerification(request.email());
        return ApiResponse.message("If an unverified account matches that email, a new verification link has been sent.");
    }

    @PostMapping("/login")
    public ApiResponse<AuthService.LoginChallengeResponse> login(@Valid @RequestBody AuthService.LoginRequest request) {
        return ApiResponse.ok("Verification code sent to your email.", authService.login(request));
    }

    @PostMapping("/verify-otp")
    public ApiResponse<AuthService.AuthResponse> verifyOtp(@Valid @RequestBody AuthService.VerifyOtpRequest request) {
        AuthService.AuthResponse auth = authService.verifyOtp(request);
        String msg = auth.accessToken() != null ? "Signed in successfully." : "Email verified successfully. You can now sign in.";
        return ApiResponse.ok(msg, auth);
    }

    @PostMapping("/refresh")
    public ApiResponse<AuthService.AuthResponse> refresh(@Valid @RequestBody AuthService.RefreshRequest request) {
        return ApiResponse.ok(authService.refresh(request));
    }

    @PostMapping("/logout")
    public ApiResponse<Void> logout(@RequestBody(required = false) AuthService.LogoutRequest request) {
        authService.logout(request);
        return ApiResponse.message("Signed out successfully.");
    }

    @GetMapping("/me")
    public ApiResponse<AuthService.SessionInfo> me() {
        return ApiResponse.ok(authService.me());
    }

    @PostMapping("/forgot-password")
    public ApiResponse<Void> forgotPassword(@Valid @RequestBody AuthService.ForgotPasswordRequest request) {
        authService.forgotPassword(request.email());
        return ApiResponse.message("If an active account matches that email, a password reset link has been sent.");
    }

    @PostMapping("/reset-password")
    public ApiResponse<Void> resetPassword(@Valid @RequestBody AuthService.ResetPasswordRequest request) {
        authService.resetPassword(request);
        return ApiResponse.message("Password reset successfully. You can now sign in.");
    }

    @PostMapping("/change-password")
    public ApiResponse<Void> changePassword(@Valid @RequestBody AuthService.ChangePasswordRequest request) {
        authService.changePassword(request);
        return ApiResponse.message("Password updated successfully.");
    }

    @GetMapping("/invitations/preview")
    public ApiResponse<AuthService.InvitationPreviewResponse> previewInvitation(@RequestParam String token) {
        return ApiResponse.ok(authService.previewInvitation(token));
    }

    @PostMapping("/accept-invitation")
    public ApiResponse<AuthService.AuthResponse> acceptInvitation(@Valid @RequestBody AuthService.AcceptInvitationRequest request) {
        return ApiResponse.ok("Invitation accepted. Welcome to Signatory.", authService.acceptInvitation(request));
    }

    @GetMapping("/sessions")
    public ApiResponse<List<AuthService.SessionItemDto>> listSessions() {
        return ApiResponse.ok(authService.listSessions());
    }

    @DeleteMapping("/sessions/{id}")
    public ApiResponse<Void> revokeSession(@PathVariable UUID id) {
        authService.revokeSession(id);
        return ApiResponse.message("Session revoked.");
    }

    @PostMapping("/sessions/revoke-others")
    public ApiResponse<Map<String, Integer>> revokeOtherSessions(
            @RequestBody(required = false) AuthService.RevokeOthersRequest request
    ) {
        int revoked = authService.revokeOtherSessions(request != null ? request.currentRefreshToken() : null);
        return ApiResponse.ok("Revoked other active sessions.", Map.of("revokedCount", revoked));
    }

    @GetMapping("/export-my-data")
    public ApiResponse<AuthService.ExportMyDataDto> exportMyData() {
        return ApiResponse.ok(authService.exportMyData());
    }
}
