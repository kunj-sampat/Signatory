package com.signatory.auth;

import com.signatory.audit.AuditLogService;
import com.signatory.common.BusinessException;
import com.signatory.common.ResourceNotFoundException;
import com.signatory.config.AppProperties;
import com.signatory.email.EmailService;
import com.signatory.security.JwtService;
import com.signatory.security.SecurityUtils;
import com.signatory.security.UserPrincipal;
import com.signatory.workspace.*;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;

@Service
public class AuthService {

    private final CompanyRepository companyRepository;
    private final UserAccountRepository userRepository;
    private final SavedViewRepository savedViewRepository;
    private final EmailVerificationTokenRepository verificationTokenRepository;
    private final PasswordResetTokenRepository passwordResetTokenRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final WorkspaceInvitationRepository invitationRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final EmailService emailService;
    private final AuditLogService auditLogService;
    private final AppProperties properties;

    public AuthService(
            CompanyRepository companyRepository,
            UserAccountRepository userRepository,
            SavedViewRepository savedViewRepository,
            EmailVerificationTokenRepository verificationTokenRepository,
            PasswordResetTokenRepository passwordResetTokenRepository,
            RefreshTokenRepository refreshTokenRepository,
            WorkspaceInvitationRepository invitationRepository,
            PasswordEncoder passwordEncoder,
            JwtService jwtService,
            EmailService emailService,
            AuditLogService auditLogService,
            AppProperties properties
    ) {
        this.companyRepository = companyRepository;
        this.userRepository = userRepository;
        this.savedViewRepository = savedViewRepository;
        this.verificationTokenRepository = verificationTokenRepository;
        this.passwordResetTokenRepository = passwordResetTokenRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.invitationRepository = invitationRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.emailService = emailService;
        this.auditLogService = auditLogService;
        this.properties = properties;
    }

    @Transactional
    public RegisterResponse register(RegisterRequest req) {
        String email = req.email().trim().toLowerCase();
        if (userRepository.existsByEmailIgnoreCase(email)) {
            throw new BusinessException("An account with this email already exists.", HttpStatus.CONFLICT);
        }

        Company company = new Company();
        company.setName(req.companyName().trim());
        company.setSlug(generateUniqueSlug(req.companyName()));
        company.setIndustry(req.industry() != null ? req.industry().trim() : null);
        company.setDefaultCurrency(req.currency() != null && !req.currency().isBlank() ? req.currency().toUpperCase() : "USD");
        companyRepository.save(company);

        UserAccount user = new UserAccount();
        user.setCompanyId(company.getId());
        user.setEmail(email);
        user.setPasswordHash(passwordEncoder.encode(req.password()));
        user.setFullName(req.fullName().trim());
        user.setJobTitle(req.jobTitle() != null ? req.jobTitle().trim() : "Workspace Administrator");
        user.setRole("ADMIN");
        user.setStatus("PENDING_VERIFICATION");
        user.setEmailVerified(false);
        userRepository.save(user);

        seedDefaultSavedViews(company.getId(), user.getId());

        String rawToken = createVerificationToken(user.getId());
        emailService.sendRegistrationVerification(user.getEmail(), user.getFullName(), company.getName(), rawToken);

        auditLogService.record(company.getId(), user.getId(), user.getEmail(), user.getFullName(),
                "WORKSPACE_REGISTERED", "COMPANY", company.getId(), company.getName(),
                Map.of("adminEmail", user.getEmail()));

        return new RegisterResponse(
                user.getId(),
                company.getId(),
                user.getEmail(),
                company.getName(),
                true
        );
    }

    @Transactional
    public void verifyEmail(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            throw new BusinessException("Verification token is required.");
        }
        String hash = JwtService.sha256Hex(rawToken.trim());
        EmailVerificationToken token = verificationTokenRepository.findByTokenHash(hash)
                .orElseThrow(() -> new BusinessException("Invalid or expired verification link."));

        if (token.getUsedAt() != null) {
            throw new BusinessException("This verification link has already been used.");
        }
        if (token.getExpiresAt().isBefore(Instant.now())) {
            throw new BusinessException("This verification link has expired. Please request a new one.");
        }

        UserAccount user = userRepository.findById(token.getUserId())
                .orElseThrow(() -> new ResourceNotFoundException("Account not found."));

        Instant now = Instant.now();
        token.setUsedAt(now);
        verificationTokenRepository.save(token);

        user.setEmailVerified(true);
        user.setEmailVerifiedAt(now);
        user.setStatus("ACTIVE");
        userRepository.save(user);

        auditLogService.record(user.getCompanyId(), user.getId(), user.getEmail(), user.getFullName(),
                "EMAIL_VERIFIED", "USER", user.getId(), user.getEmail(), Map.of());
    }

    @Transactional
    public void resendVerification(String emailInput) {
        if (emailInput == null || emailInput.isBlank()) {
            return;
        }
        userRepository.findByEmailIgnoreCase(emailInput.trim().toLowerCase()).ifPresent(user -> {
            if (!user.isEmailVerified()) {
                verificationTokenRepository.deleteByUserId(user.getId());
                String rawToken = createVerificationToken(user.getId());
                Company company = companyRepository.findById(user.getCompanyId()).orElse(null);
                String companyName = company != null ? company.getName() : "Signatory";
                emailService.sendRegistrationVerification(user.getEmail(), user.getFullName(), companyName, rawToken);
            }
        });
    }

    @Transactional(noRollbackFor = BusinessException.class)
    public AuthResponse login(LoginRequest req) {
        String email = req.email().trim().toLowerCase();
        UserAccount user = userRepository.findByEmailIgnoreCase(email)
                .orElseThrow(() -> new BusinessException("Invalid email or password.", HttpStatus.UNAUTHORIZED));

        Instant now = Instant.now();
        if (user.getLockedUntil() != null && user.getLockedUntil().isAfter(now)) {
            throw new BusinessException("Account temporarily locked due to multiple failed login attempts. Try again later.", HttpStatus.LOCKED);
        }

        if (!passwordEncoder.matches(req.password(), user.getPasswordHash())) {
            int attempts = user.getFailedLoginAttempts() + 1;
            user.setFailedLoginAttempts(attempts);
            if (attempts >= properties.security().maxFailedLoginAttempts()) {
                user.setLockedUntil(now.plus(properties.security().lockoutMinutes(), ChronoUnit.MINUTES));
            }
            userRepository.save(user);
            throw new BusinessException("Invalid email or password.", HttpStatus.UNAUTHORIZED);
        }

        if (!user.isEmailVerified() || "PENDING_VERIFICATION".equals(user.getStatus())) {
            throw new BusinessException("Please verify your email address before signing in.", HttpStatus.FORBIDDEN);
        }
        if ("SUSPENDED".equals(user.getStatus())) {
            throw new BusinessException("Your account has been suspended by a workspace administrator.", HttpStatus.FORBIDDEN);
        }

        user.setFailedLoginAttempts(0);
        user.setLockedUntil(null);
        user.setLastLoginAt(now);
        userRepository.save(user);

        Company company = companyRepository.findById(user.getCompanyId())
                .orElseThrow(() -> new ResourceNotFoundException("Company workspace not found."));

        AuthTokens tokens = issueTokens(user);

        auditLogService.record(user.getCompanyId(), user.getId(), user.getEmail(), user.getFullName(),
                "USER_LOGIN", "USER", user.getId(), user.getEmail(), Map.of());

        return new AuthResponse(
                tokens.accessToken(),
                tokens.refreshToken(),
                new AuthUserInfo(user.getId(), user.getCompanyId(), user.getEmail(), user.getFullName(), user.getJobTitle(), user.getRole()),
                new AuthCompanyInfo(company.getId(), company.getName(), company.getSlug(), company.getDefaultCurrency(), company.getDefaultNoticeDays())
        );
    }

    @Transactional
    public AuthResponse refresh(RefreshRequest req) {
        String hash = JwtService.sha256Hex(req.refreshToken().trim());
        RefreshToken existing = refreshTokenRepository.findByTokenHash(hash)
                .orElseThrow(() -> new BusinessException("Invalid refresh token.", HttpStatus.UNAUTHORIZED));

        if (existing.isRevoked() || existing.getExpiresAt().isBefore(Instant.now())) {
            throw new BusinessException("Session expired. Please sign in again.", HttpStatus.UNAUTHORIZED);
        }

        UserAccount user = userRepository.findByIdAndCompanyId(existing.getUserId(), existing.getCompanyId())
                .orElseThrow(() -> new BusinessException("Account unavailable.", HttpStatus.UNAUTHORIZED));

        if (!"ACTIVE".equals(user.getStatus())) {
            throw new BusinessException("Account is not active.", HttpStatus.FORBIDDEN);
        }

        existing.setRevoked(true);
        refreshTokenRepository.save(existing);

        Company company = companyRepository.findById(user.getCompanyId())
                .orElseThrow(() -> new ResourceNotFoundException("Company workspace not found."));

        AuthTokens tokens = issueTokens(user);
        return new AuthResponse(
                tokens.accessToken(),
                tokens.refreshToken(),
                new AuthUserInfo(user.getId(), user.getCompanyId(), user.getEmail(), user.getFullName(), user.getJobTitle(), user.getRole()),
                new AuthCompanyInfo(company.getId(), company.getName(), company.getSlug(), company.getDefaultCurrency(), company.getDefaultNoticeDays())
        );
    }

    @Transactional
    public void logout(LogoutRequest req) {
        if (req != null && req.refreshToken() != null && !req.refreshToken().isBlank()) {
            String hash = JwtService.sha256Hex(req.refreshToken().trim());
            refreshTokenRepository.findByTokenHash(hash).ifPresent(token -> {
                token.setRevoked(true);
                refreshTokenRepository.save(token);
            });
        }
        try {
            UserPrincipal current = SecurityUtils.currentUser();
            auditLogService.recordCurrent("USER_LOGOUT", "USER", current.userId(), current.email(), Map.of());
        } catch (Exception ignored) {}
    }

    @Transactional(readOnly = true)
    public SessionInfo me() {
        UserPrincipal current = SecurityUtils.currentUser();
        UserAccount user = userRepository.findByIdAndCompanyId(current.userId(), current.companyId())
                .orElseThrow(() -> new ResourceNotFoundException("User not found."));
        Company company = companyRepository.findById(current.companyId())
                .orElseThrow(() -> new ResourceNotFoundException("Company workspace not found."));
        return new SessionInfo(
                new AuthUserInfo(user.getId(), user.getCompanyId(), user.getEmail(), user.getFullName(), user.getJobTitle(), user.getRole()),
                new AuthCompanyInfo(company.getId(), company.getName(), company.getSlug(), company.getDefaultCurrency(), company.getDefaultNoticeDays())
        );
    }

    @Transactional
    public void forgotPassword(String emailInput) {
        if (emailInput == null || emailInput.isBlank()) {
            return;
        }
        String email = emailInput.trim().toLowerCase();
        userRepository.findByEmailIgnoreCase(email).ifPresent(user -> {
            if ("SUSPENDED".equals(user.getStatus())) {
                return;
            }
            passwordResetTokenRepository.deleteByUserId(user.getId());
            String raw = jwtService.generateOpaqueToken();
            PasswordResetToken prt = new PasswordResetToken();
            prt.setUserId(user.getId());
            prt.setTokenHash(JwtService.sha256Hex(raw));
            prt.setExpiresAt(Instant.now().plus(properties.security().passwordResetTtlMinutes(), ChronoUnit.MINUTES));
            passwordResetTokenRepository.save(prt);

            emailService.sendPasswordReset(user.getEmail(), user.getFullName(), raw);
            auditLogService.record(user.getCompanyId(), user.getId(), user.getEmail(), user.getFullName(),
                    "PASSWORD_RESET_REQUESTED", "USER", user.getId(), user.getEmail(), Map.of());
        });
    }

    @Transactional
    public void resetPassword(ResetPasswordRequest req) {
        String hash = JwtService.sha256Hex(req.token().trim());
        PasswordResetToken prt = passwordResetTokenRepository.findByTokenHash(hash)
                .orElseThrow(() -> new BusinessException("Invalid or expired password reset link."));

        if (prt.getUsedAt() != null) {
            throw new BusinessException("This password reset link has already been used.");
        }
        if (prt.getExpiresAt().isBefore(Instant.now())) {
            throw new BusinessException("This password reset link has expired. Please request a new one.");
        }

        UserAccount user = userRepository.findById(prt.getUserId())
                .orElseThrow(() -> new ResourceNotFoundException("Account not found."));

        Instant now = Instant.now();
        prt.setUsedAt(now);
        passwordResetTokenRepository.save(prt);

        user.setPasswordHash(passwordEncoder.encode(req.newPassword()));
        user.setFailedLoginAttempts(0);
        user.setLockedUntil(null);
        if (!user.isEmailVerified()) {
            user.setEmailVerified(true);
            user.setEmailVerifiedAt(now);
            user.setStatus("ACTIVE");
        }
        userRepository.save(user);
        refreshTokenRepository.revokeAllForUser(user.getId());

        auditLogService.record(user.getCompanyId(), user.getId(), user.getEmail(), user.getFullName(),
                "PASSWORD_RESET_COMPLETED", "USER", user.getId(), user.getEmail(), Map.of());
    }

    @Transactional
    public void changePassword(ChangePasswordRequest req) {
        UserPrincipal current = SecurityUtils.currentUser();
        UserAccount user = userRepository.findByIdAndCompanyId(current.userId(), current.companyId())
                .orElseThrow(() -> new ResourceNotFoundException("Account not found."));

        if (!passwordEncoder.matches(req.currentPassword(), user.getPasswordHash())) {
            throw new BusinessException("Current password is incorrect.");
        }
        user.setPasswordHash(passwordEncoder.encode(req.newPassword()));
        userRepository.save(user);
        refreshTokenRepository.revokeAllForUser(user.getId());

        auditLogService.recordCurrent("PASSWORD_CHANGED", "USER", user.getId(), user.getEmail(), Map.of());
    }

    @Transactional(readOnly = true)
    public InvitationPreviewResponse previewInvitation(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            throw new BusinessException("Invitation token is required.");
        }
        WorkspaceInvitation inv = invitationRepository.findByTokenHash(JwtService.sha256Hex(rawToken.trim()))
                .orElseThrow(() -> new BusinessException("Invalid invitation link."));
        if (!"PENDING".equals(inv.getStatus())) {
            throw new BusinessException("This invitation is no longer active (" + inv.getStatus().toLowerCase() + ").");
        }
        if (inv.getExpiresAt().isBefore(Instant.now())) {
            throw new BusinessException("This invitation has expired.");
        }
        Company company = companyRepository.findById(inv.getCompanyId())
                .orElseThrow(() -> new ResourceNotFoundException("Company workspace not found."));
        return new InvitationPreviewResponse(company.getName(), inv.getEmail(), inv.getFullName(), inv.getJobTitle(), inv.getRole());
    }

    @Transactional
    public AuthResponse acceptInvitation(AcceptInvitationRequest req) {
        WorkspaceInvitation inv = invitationRepository.findByTokenHash(JwtService.sha256Hex(req.token().trim()))
                .orElseThrow(() -> new BusinessException("Invalid invitation link."));

        if (!"PENDING".equals(inv.getStatus())) {
            throw new BusinessException("This invitation has already been processed.");
        }
        if (inv.getExpiresAt().isBefore(Instant.now())) {
            inv.setStatus("EXPIRED");
            invitationRepository.save(inv);
            throw new BusinessException("This invitation has expired.");
        }
        if (userRepository.existsByEmailIgnoreCase(inv.getEmail())) {
            throw new BusinessException("An account with this email already exists.", HttpStatus.CONFLICT);
        }

        Instant now = Instant.now();
        UserAccount user = new UserAccount();
        user.setCompanyId(inv.getCompanyId());
        user.setEmail(inv.getEmail().toLowerCase());
        user.setPasswordHash(passwordEncoder.encode(req.password()));
        user.setFullName(req.fullName() != null && !req.fullName().isBlank() ? req.fullName().trim() : inv.getFullName());
        user.setJobTitle(inv.getJobTitle());
        user.setRole(inv.getRole());
        user.setEmailVerified(true);
        user.setEmailVerifiedAt(now);
        user.setStatus("ACTIVE");
        user.setLastLoginAt(now);
        userRepository.save(user);

        inv.setStatus("ACCEPTED");
        inv.setAcceptedAt(now);
        invitationRepository.save(inv);

        Company company = companyRepository.findById(inv.getCompanyId())
                .orElseThrow(() -> new ResourceNotFoundException("Company workspace not found."));

        AuthTokens tokens = issueTokens(user);
        auditLogService.record(inv.getCompanyId(), user.getId(), user.getEmail(), user.getFullName(),
                "INVITATION_ACCEPTED", "USER", user.getId(), user.getEmail(), Map.of("role", user.getRole()));

        return new AuthResponse(
                tokens.accessToken(),
                tokens.refreshToken(),
                new AuthUserInfo(user.getId(), user.getCompanyId(), user.getEmail(), user.getFullName(), user.getJobTitle(), user.getRole()),
                new AuthCompanyInfo(company.getId(), company.getName(), company.getSlug(), company.getDefaultCurrency(), company.getDefaultNoticeDays())
        );
    }

    private AuthTokens issueTokens(UserAccount user) {
        UserPrincipal principal = new UserPrincipal(
                user.getId(), user.getCompanyId(), user.getEmail(), user.getFullName(), user.getRole()
        );
        String accessToken = jwtService.generateAccessToken(principal);
        String rawRefresh = jwtService.generateOpaqueToken();

        RefreshToken refresh = new RefreshToken();
        refresh.setUserId(user.getId());
        refresh.setCompanyId(user.getCompanyId());
        refresh.setTokenHash(JwtService.sha256Hex(rawRefresh));
        refresh.setExpiresAt(Instant.now().plus(properties.security().refreshTokenTtlDays(), ChronoUnit.DAYS));
        refreshTokenRepository.save(refresh);

        return new AuthTokens(accessToken, rawRefresh);
    }

    private String createVerificationToken(UUID userId) {
        String raw = jwtService.generateOpaqueToken();
        EmailVerificationToken token = new EmailVerificationToken();
        token.setUserId(userId);
        token.setTokenHash(JwtService.sha256Hex(raw));
        token.setExpiresAt(Instant.now().plus(properties.security().verificationTokenTtlHours(), ChronoUnit.HOURS));
        verificationTokenRepository.save(token);
        return raw;
    }

    private String generateUniqueSlug(String companyName) {
        String base = companyName.toLowerCase()
                .replaceAll("[^a-z0-9]+", "-")
                .replaceAll("^-+|-+$", "");
        if (base.isBlank()) base = "workspace";
        if (base.length() > 90) base = base.substring(0, 90);
        String candidate = base;
        int suffix = 1;
        while (companyRepository.existsBySlug(candidate)) {
            candidate = base + "-" + suffix++;
        }
        return candidate;
    }

    private void seedDefaultSavedViews(UUID companyId, UUID userId) {
        SavedView v1 = new SavedView();
        v1.setCompanyId(companyId);
        v1.setCreatedBy(userId);
        v1.setName("Pending approvals");
        v1.setColor("blue");
        v1.setTargetPage("contracts");
        v1.setFilterParams(Map.of("status", "PENDING_APPROVAL"));

        SavedView v2 = new SavedView();
        v2.setCompanyId(companyId);
        v2.setCreatedBy(userId);
        v2.setName("Expiring soon");
        v2.setColor("orange");
        v2.setTargetPage("contracts");
        v2.setFilterParams(Map.of("status", "EXPIRING_SOON"));

        SavedView v3 = new SavedView();
        v3.setCompanyId(companyId);
        v3.setCreatedBy(userId);
        v3.setName("Active portfolio");
        v3.setColor("gray");
        v3.setTargetPage("contracts");
        v3.setFilterParams(Map.of("status", "ACTIVE"));

        savedViewRepository.saveAll(java.util.List.of(v1, v2, v3));
    }

    private record AuthTokens(String accessToken, String refreshToken) {}

    public record RegisterRequest(
            @NotBlank @Size(min = 2, max = 150) String companyName,
            @Size(max = 100) String industry,
            @Size(max = 3) String currency,
            @NotBlank @Size(min = 2, max = 150) String fullName,
            @Size(max = 120) String jobTitle,
            @NotBlank @Email @Size(max = 255) String email,
            @NotBlank @Size(min = 8, max = 128) String password
    ) {}

    public record RegisterResponse(
            UUID userId,
            UUID companyId,
            String email,
            String companyName,
            boolean verificationRequired
    ) {}

    public record LoginRequest(
            @NotBlank @Email String email,
            @NotBlank String password
    ) {}

    public record VerifyEmailRequest(@NotBlank String token) {}
    public record ResendVerificationRequest(@NotBlank @Email String email) {}
    public record ForgotPasswordRequest(@NotBlank @Email String email) {}
    public record ResetPasswordRequest(@NotBlank String token, @NotBlank @Size(min = 8, max = 128) String newPassword) {}
    public record ChangePasswordRequest(@NotBlank String currentPassword, @NotBlank @Size(min = 8, max = 128) String newPassword) {}
    public record AcceptInvitationRequest(@NotBlank String token, @Size(max = 150) String fullName, @NotBlank @Size(min = 8, max = 128) String password) {}
    public record InvitationPreviewResponse(String companyName, String email, String fullName, String jobTitle, String role) {}
    public record RefreshRequest(@NotBlank String refreshToken) {}
    public record LogoutRequest(String refreshToken) {}

    public record AuthUserInfo(UUID id, UUID companyId, String email, String fullName, String jobTitle, String role) {}
    public record AuthCompanyInfo(UUID id, String name, String slug, String defaultCurrency, int defaultNoticeDays) {}
    public record AuthResponse(String accessToken, String refreshToken, AuthUserInfo user, AuthCompanyInfo company) {}
    public record SessionInfo(AuthUserInfo user, AuthCompanyInfo company) {}
}
