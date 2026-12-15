package com.signatory.auth;

import com.signatory.common.ApiResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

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
    public ApiResponse<AuthService.AuthResponse> login(@Valid @RequestBody AuthService.LoginRequest request) {
        return ApiResponse.ok("Signed in successfully.", authService.login(request));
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
}
