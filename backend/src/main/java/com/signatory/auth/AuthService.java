package com.signatory.auth;

import com.signatory.audit.AuditLogService;
import com.signatory.common.BusinessException;
import com.signatory.common.RateLimitExceededException;
import com.signatory.common.ResourceNotFoundException;
import com.signatory.config.AppProperties;
import com.signatory.email.EmailService;
import com.signatory.security.JwtService;
import com.signatory.security.PasswordPolicy;
import com.signatory.security.SecurityUtils;
import com.signatory.security.SystemRlsScope;
import com.signatory.security.UserPrincipal;
import com.signatory.workspace.*;
import io.jsonwebtoken.JwtException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class AuthService {

    private static final int OTP_TTL_MINUTES = 5;
    private static final int MAX_OTP_ATTEMPTS = 5;

    @PersistenceContext
    private EntityManager em;

    private final CompanyRepository companyRepository;
    private final UserAccountRepository userRepository;
    private final SavedViewRepository savedViewRepository;
    private final EmailVerificationTokenRepository verificationTokenRepository;
    private final PasswordResetTokenRepository passwordResetTokenRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final WorkspaceInvitationRepository invitationRepository;
    private final OtpCodeRepository otpCodeRepository;
    private final AuthBruteForceService bruteForceService;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final EmailService emailService;
    private final AuditLogService auditLogService;
    private final AppProperties properties;
    private final SecureRandom secureRandom = new SecureRandom();

    public AuthService(
            CompanyRepository companyRepository,
            UserAccountRepository userRepository,
            SavedViewRepository savedViewRepository,
            EmailVerificationTokenRepository verificationTokenRepository,
            PasswordResetTokenRepository passwordResetTokenRepository,
            RefreshTokenRepository refreshTokenRepository,
            WorkspaceInvitationRepository invitationRepository,
            OtpCodeRepository otpCodeRepository,
            AuthBruteForceService bruteForceService,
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
        this.otpCodeRepository = otpCodeRepository;
        this.bruteForceService = bruteForceService;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.emailService = emailService;
        this.auditLogService = auditLogService;
        this.properties = properties;
    }

    @SystemRlsScope
    @Transactional
    public RegisterResponse register(RegisterRequest req) {
        PasswordPolicy.validate(req.password());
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
        String rawOtp = createOtpCode(user.getId(), email, "REGISTER");
        emailService.sendRegistrationVerificationWithOtp(user.getEmail(), user.getFullName(), company.getName(), rawToken, rawOtp, OTP_TTL_MINUTES);

        auditLogService.record(company.getId(), user.getId(), user.getEmail(), user.getFullName(),
                "WORKSPACE_REGISTERED", "COMPANY", company.getId(), company.getName(),
                Map.of("adminEmail", user.getEmail()));

        String previewOtp = (!properties.mail().enabled() && properties.demo().seedEnabled()) ? rawOtp : null;
        return new RegisterResponse(
                user.getId(),
                company.getId(),
                user.getEmail(),
                company.getName(),
                true,
                previewOtp
        );
    }

    @SystemRlsScope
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

    @SystemRlsScope
    @Transactional
    public void resendVerification(String emailInput) {
        if (emailInput == null || emailInput.isBlank()) {
            return;
        }
        userRepository.findByEmailIgnoreCase(emailInput.trim().toLowerCase()).ifPresent(user -> {
            if (!user.isEmailVerified()) {
                verificationTokenRepository.deleteByUserId(user.getId());
                String rawToken = createVerificationToken(user.getId());
                String rawOtp = createOtpCode(user.getId(), user.getEmail(), "REGISTER");
                Company company = companyRepository.findById(user.getCompanyId()).orElse(null);
                String companyName = company != null ? company.getName() : "Signatory";
                emailService.sendRegistrationVerificationWithOtp(user.getEmail(), user.getFullName(), companyName, rawToken, rawOtp, OTP_TTL_MINUTES);
            }
        });
    }

    /**
     * Step 1 of 2FA Login: validates password + checks 5-attempt/15-min IP+Email brute-force limit,
     * sends single-use hashed 6-digit Email OTP (5-min expiry), and issues short-lived pendingToken.
     */
    @SystemRlsScope
    @Transactional(noRollbackFor = {BusinessException.class, RateLimitExceededException.class})
    public LoginChallengeResponse login(LoginRequest req) {
        String email = req.email().trim().toLowerCase();
        ClientContext ctx = resolveClientContext();
        bruteForceService.checkAllowed(ctx.ip(), email);

        UserAccount user = userRepository.findByEmailIgnoreCase(email).orElse(null);
        if (user == null || !passwordEncoder.matches(req.password(), user.getPasswordHash())) {
            bruteForceService.recordFailure(ctx.ip(), email);
            if (user != null) {
                user.setFailedLoginAttempts(user.getFailedLoginAttempts() + 1);
                userRepository.save(user);
            }
            throw new BusinessException("Invalid email or password.", HttpStatus.UNAUTHORIZED);
        }

        if (!user.isEmailVerified() || "PENDING_VERIFICATION".equals(user.getStatus())) {
            throw new BusinessException("Please verify your email address before signing in.", HttpStatus.FORBIDDEN);
        }
        if ("SUSPENDED".equals(user.getStatus())) {
            throw new BusinessException("Your account has been suspended by a workspace administrator.", HttpStatus.FORBIDDEN);
        }

        String rawOtp = createOtpCode(user.getId(), user.getEmail(), "LOGIN_2FA");
        emailService.sendOtpEmail(user.getEmail(), user.getFullName(), rawOtp, "Signatory workspace login", OTP_TTL_MINUTES);

        UserPrincipal pendingPrincipal = new UserPrincipal(
                user.getId(), user.getCompanyId(), user.getEmail(), user.getFullName(), user.getRole()
        );
        String pendingToken = jwtService.generatePending2faToken(pendingPrincipal);
        String previewOtp = (!properties.mail().enabled() && properties.demo().seedEnabled()) ? rawOtp : null;

        return new LoginChallengeResponse(true, pendingToken, user.getEmail(), OTP_TTL_MINUTES * 60L, previewOtp);
    }

    /**
     * Step 2 of Registration / Login 2FA: verifies hashed single-use 6-digit OTP under brute-force guard,
     * marks OTP used=true immediately, resets failure counters, and activates account or issues full JWTs.
     */
    @SystemRlsScope
    @Transactional(noRollbackFor = {BusinessException.class, RateLimitExceededException.class})
    public AuthResponse verifyOtp(VerifyOtpRequest req) {
        ClientContext ctx = resolveClientContext();
        String purpose = "REGISTER".equalsIgnoreCase(req.purpose()) ? "REGISTER" : "LOGIN_2FA";

        String targetEmail;
        UUID expectedUserId = null;
        if ("LOGIN_2FA".equals(purpose)) {
            if (req.pendingToken() == null || req.pendingToken().isBlank()) {
                throw new BusinessException("Pending 2FA session token is required.", HttpStatus.BAD_REQUEST);
            }
            UserPrincipal pending;
            try {
                pending = jwtService.parsePending2faToken(req.pendingToken().trim());
            } catch (JwtException | IllegalArgumentException ex) {
                throw new BusinessException("Your 2FA verification session has expired. Please sign in again.", HttpStatus.UNAUTHORIZED);
            }
            targetEmail = pending.email().trim().toLowerCase();
            expectedUserId = pending.userId();
        } else {
            if (req.email() == null || req.email().isBlank()) {
                throw new BusinessException("Email is required for registration OTP verification.", HttpStatus.BAD_REQUEST);
            }
            targetEmail = req.email().trim().toLowerCase();
        }

        bruteForceService.checkAllowed(ctx.ip(), targetEmail);

        OtpCode otp = otpCodeRepository.findTopByEmailIgnoreCaseAndPurposeOrderByCreatedAtDesc(targetEmail, purpose)
                .orElse(null);

        Instant now = Instant.now();
        if (otp == null) {
            bruteForceService.recordFailure(ctx.ip(), targetEmail);
            throw new BusinessException("No active verification code found. Please request a new code.", HttpStatus.BAD_REQUEST);
        }
        if (otp.isUsed()) {
            bruteForceService.recordFailure(ctx.ip(), targetEmail);
            throw new BusinessException("This verification code has already been used.", HttpStatus.BAD_REQUEST);
        }
        if (otp.getExpiresAt().isBefore(now)) {
            bruteForceService.recordFailure(ctx.ip(), targetEmail);
            throw new BusinessException("This verification code has expired. Please request a new one.", HttpStatus.BAD_REQUEST);
        }
        if (otp.getAttempts() >= MAX_OTP_ATTEMPTS) {
            otp.setUsed(true);
            otpCodeRepository.save(otp);
            bruteForceService.recordFailure(ctx.ip(), targetEmail);
            throw new BusinessException("Maximum OTP attempts exceeded. Please request a new code.", HttpStatus.BAD_REQUEST);
        }

        otp.setAttempts(otp.getAttempts() + 1);
        String providedHash = JwtService.sha256Hex(req.otp().trim());
        boolean matches = MessageDigest.isEqual(
                otp.getOtpHash().getBytes(StandardCharsets.UTF_8),
                providedHash.getBytes(StandardCharsets.UTF_8)
        );

        if (!matches) {
            if (otp.getAttempts() >= MAX_OTP_ATTEMPTS) {
                otp.setUsed(true);
            }
            otpCodeRepository.save(otp);
            bruteForceService.recordFailure(ctx.ip(), targetEmail);
            throw new BusinessException("Invalid 6-digit verification code.", HttpStatus.UNAUTHORIZED);
        }

        otp.setUsed(true);
        otpCodeRepository.save(otp);
        bruteForceService.reset(ctx.ip(), targetEmail);

        UserAccount user = expectedUserId != null
                ? userRepository.findById(expectedUserId).orElseThrow(() -> new ResourceNotFoundException("Account not found."))
                : userRepository.findByEmailIgnoreCase(targetEmail).orElseThrow(() -> new ResourceNotFoundException("Account not found."));

        Company company = companyRepository.findById(user.getCompanyId())
                .orElseThrow(() -> new ResourceNotFoundException("Company workspace not found."));

        if ("REGISTER".equals(purpose)) {
            if (!user.isEmailVerified()) {
                user.setEmailVerified(true);
                user.setEmailVerifiedAt(now);
                user.setStatus("ACTIVE");
                userRepository.save(user);
                auditLogService.record(user.getCompanyId(), user.getId(), user.getEmail(), user.getFullName(),
                        "EMAIL_VERIFIED_OTP", "USER", user.getId(), user.getEmail(), Map.of());
            }
            return new AuthResponse(
                    null,
                    null,
                    new AuthUserInfo(user.getId(), user.getCompanyId(), user.getEmail(), user.getFullName(), user.getJobTitle(), user.getRole()),
                    new AuthCompanyInfo(company.getId(), company.getName(), company.getSlug(), company.getDefaultCurrency(), company.getDefaultNoticeDays())
            );
        }

        user.setFailedLoginAttempts(0);
        user.setLockedUntil(null);
        user.setLastLoginAt(now);
        userRepository.save(user);

        AuthTokens tokens = issueTokens(user);
        auditLogService.record(user.getCompanyId(), user.getId(), user.getEmail(), user.getFullName(),
                "USER_LOGIN", "USER", user.getId(), user.getEmail(), Map.of("mfa", "EMAIL_OTP"));

        return new AuthResponse(
                tokens.accessToken(),
                tokens.refreshToken(),
                new AuthUserInfo(user.getId(), user.getCompanyId(), user.getEmail(), user.getFullName(), user.getJobTitle(), user.getRole()),
                new AuthCompanyInfo(company.getId(), company.getName(), company.getSlug(), company.getDefaultCurrency(), company.getDefaultNoticeDays())
        );
    }

    @SystemRlsScope
    @Transactional(noRollbackFor = BusinessException.class)
    public AuthResponse refresh(RefreshRequest req) {
        String hash = JwtService.sha256Hex(req.refreshToken().trim());
        RefreshToken existing = refreshTokenRepository.findByTokenHash(hash)
                .orElseThrow(() -> new BusinessException("Invalid refresh token.", HttpStatus.UNAUTHORIZED));

        if (existing.isRevoked()) {
            // Refresh token reuse indicates potential theft — revoke entire family and all user sessions
            refreshTokenRepository.revokeFamily(existing.getTokenFamily());
            refreshTokenRepository.revokeAllForUser(existing.getUserId());
            auditLogService.record(existing.getCompanyId(), existing.getUserId(), null, null,
                    "REFRESH_TOKEN_REUSE_DETECTED", "USER", existing.getUserId(), existing.getDeviceLabel(),
                    Map.of("tokenFamily", existing.getTokenFamily().toString()));
            throw new BusinessException("Session reuse detected. Please sign in again.", HttpStatus.UNAUTHORIZED);
        }

        if (existing.getExpiresAt().isBefore(Instant.now())) {
            throw new BusinessException("Session expired. Please sign in again.", HttpStatus.UNAUTHORIZED);
        }

        UserAccount user = userRepository.findByIdAndCompanyId(existing.getUserId(), existing.getCompanyId())
                .orElseThrow(() -> new BusinessException("Account unavailable.", HttpStatus.UNAUTHORIZED));

        if (!"ACTIVE".equals(user.getStatus())) {
            throw new BusinessException("Account is not active.", HttpStatus.FORBIDDEN);
        }

        existing.setRevoked(true);
        existing.setRevokedAt(Instant.now());
        existing.setLastUsedAt(Instant.now());
        refreshTokenRepository.save(existing);

        Company company = companyRepository.findById(user.getCompanyId())
                .orElseThrow(() -> new ResourceNotFoundException("Company workspace not found."));

        AuthTokens tokens = issueTokens(user, existing.getTokenFamily());
        return new AuthResponse(
                tokens.accessToken(),
                tokens.refreshToken(),
                new AuthUserInfo(user.getId(), user.getCompanyId(), user.getEmail(), user.getFullName(), user.getJobTitle(), user.getRole()),
                new AuthCompanyInfo(company.getId(), company.getName(), company.getSlug(), company.getDefaultCurrency(), company.getDefaultNoticeDays())
        );
    }

    @SystemRlsScope
    @Transactional
    public void logout(LogoutRequest req) {
        if (req != null && req.refreshToken() != null && !req.refreshToken().isBlank()) {
            String hash = JwtService.sha256Hex(req.refreshToken().trim());
            refreshTokenRepository.findByTokenHash(hash).ifPresent(token -> {
                token.setRevoked(true);
                token.setRevokedAt(Instant.now());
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

    @SystemRlsScope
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

    @SystemRlsScope
    @Transactional
    public void resetPassword(ResetPasswordRequest req) {
        PasswordPolicy.validate(req.newPassword());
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
        PasswordPolicy.validate(req.newPassword());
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

    @SystemRlsScope
    @Transactional
    public AuthResponse acceptInvitation(AcceptInvitationRequest req) {
        PasswordPolicy.validate(req.password());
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

    @Transactional(readOnly = true)
    public List<SessionItemDto> listSessions() {
        UserPrincipal current = SecurityUtils.currentUser();
        return refreshTokenRepository
                .findByUserIdAndCompanyIdAndRevokedFalseAndExpiresAtAfterOrderByCreatedAtDesc(
                        current.userId(), current.companyId(), Instant.now()
                )
                .stream()
                .map(rt -> new SessionItemDto(
                        rt.getId(),
                        rt.getDeviceLabel() != null ? rt.getDeviceLabel() : "Web Session",
                        rt.getIpAddress(),
                        rt.getLastUsedAt(),
                        rt.getExpiresAt(),
                        rt.getCreatedAt()
                ))
                .toList();
    }

    @Transactional
    public void revokeSession(UUID sessionId) {
        UserPrincipal current = SecurityUtils.currentUser();
        RefreshToken rt = refreshTokenRepository
                .findByIdAndUserIdAndCompanyId(sessionId, current.userId(), current.companyId())
                .orElseThrow(() -> new ResourceNotFoundException("Session not found."));
        rt.setRevoked(true);
        rt.setRevokedAt(Instant.now());
        refreshTokenRepository.save(rt);
        auditLogService.recordCurrent("SESSION_REVOKED", "USER", current.userId(), current.email(),
                Map.of("sessionId", sessionId.toString()));
    }

    @Transactional
    public int revokeOtherSessions(String currentRefreshToken) {
        UserPrincipal current = SecurityUtils.currentUser();
        String keepHash = (currentRefreshToken != null && !currentRefreshToken.isBlank())
                ? JwtService.sha256Hex(currentRefreshToken.trim())
                : null;
        Instant now = Instant.now();
        List<RefreshToken> active = refreshTokenRepository
                .findByUserIdAndCompanyIdAndRevokedFalseAndExpiresAtAfterOrderByCreatedAtDesc(
                        current.userId(), current.companyId(), now
                );
        int count = 0;
        for (RefreshToken rt : active) {
            if (keepHash != null && keepHash.equals(rt.getTokenHash())) {
                continue;
            }
            rt.setRevoked(true);
            rt.setRevokedAt(now);
            refreshTokenRepository.save(rt);
            count++;
        }
        if (count > 0) {
            auditLogService.recordCurrent("OTHER_SESSIONS_REVOKED", "USER", current.userId(), current.email(),
                    Map.of("revokedCount", count));
        }
        return count;
    }

    @Transactional
    @SuppressWarnings("unchecked")
    public ExportMyDataDto exportMyData() {
        UserPrincipal current = SecurityUtils.currentUser();
        UserAccount user = userRepository.findByIdAndCompanyId(current.userId(), current.companyId())
                .orElseThrow(() -> new ResourceNotFoundException("Account not found."));
        Company company = companyRepository.findById(current.companyId())
                .orElseThrow(() -> new ResourceNotFoundException("Workspace not found."));

        List<Object[]> contractRows = em.createNativeQuery("""
                SELECT contract_number, title, status, contract_value, currency, created_at
                FROM contracts
                WHERE company_id = :cid AND deleted_at IS NULL AND (owner_id = :uid OR created_by = :uid)
                ORDER BY created_at DESC LIMIT 200
                """)
                .setParameter("cid", current.companyId())
                .setParameter("uid", current.userId())
                .getResultList();

        List<Object[]> obligationRows = em.createNativeQuery("""
                SELECT title, status, priority, due_date
                FROM obligations
                WHERE company_id = :cid AND assigned_to = :uid
                ORDER BY due_date ASC LIMIT 200
                """)
                .setParameter("cid", current.companyId())
                .setParameter("uid", current.userId())
                .getResultList();

        List<Object[]> auditRows = em.createNativeQuery("""
                SELECT action, entity_type, entity_label, ip_address, created_at
                FROM audit_logs
                WHERE company_id = :cid AND actor_id = :uid
                ORDER BY created_at DESC LIMIT 200
                """)
                .setParameter("cid", current.companyId())
                .setParameter("uid", current.userId())
                .getResultList();

        auditLogService.recordCurrent("USER_DATA_EXPORTED", "USER", user.getId(), user.getEmail(), Map.of());

        return new ExportMyDataDto(
                Instant.now(),
                new AuthUserInfo(user.getId(), user.getCompanyId(), user.getEmail(), user.getFullName(), user.getJobTitle(), user.getRole()),
                new AuthCompanyInfo(company.getId(), company.getName(), company.getSlug(), company.getDefaultCurrency(), company.getDefaultNoticeDays()),
                listSessions(),
                contractRows.stream().map(r -> Map.<String, Object>of(
                        "contractNumber", r[0], "title", r[1], "status", r[2],
                        "value", r[3], "currency", r[4], "createdAt", String.valueOf(r[5])
                )).toList(),
                obligationRows.stream().map(r -> Map.<String, Object>of(
                        "title", r[0], "status", r[1], "priority", r[2], "dueDate", String.valueOf(r[3])
                )).toList(),
                auditRows.stream().map(r -> Map.<String, Object>of(
                        "action", r[0], "entityType", r[1],
                        "entityLabel", r[2] != null ? r[2] : "",
                        "ipAddress", r[3] != null ? r[3] : "",
                        "createdAt", String.valueOf(r[4])
                )).toList()
        );
    }

    private AuthTokens issueTokens(UserAccount user) {
        return issueTokens(user, UUID.randomUUID());
    }

    private AuthTokens issueTokens(UserAccount user, UUID tokenFamily) {
        UserPrincipal principal = new UserPrincipal(
                user.getId(), user.getCompanyId(), user.getEmail(), user.getFullName(), user.getRole()
        );
        String accessToken = jwtService.generateAccessToken(principal);
        String rawRefresh = jwtService.generateOpaqueToken();

        Instant now = Instant.now();
        ClientContext ctx = resolveClientContext();

        RefreshToken refresh = new RefreshToken();
        refresh.setUserId(user.getId());
        refresh.setCompanyId(user.getCompanyId());
        refresh.setTokenHash(JwtService.sha256Hex(rawRefresh));
        refresh.setTokenFamily(tokenFamily != null ? tokenFamily : UUID.randomUUID());
        refresh.setIpAddress(ctx.ip());
        refresh.setUserAgent(ctx.userAgent());
        refresh.setDeviceLabel(ctx.deviceLabel());
        refresh.setLastUsedAt(now);
        refresh.setExpiresAt(now.plus(properties.security().refreshTokenTtlDays(), ChronoUnit.DAYS));
        refreshTokenRepository.save(refresh);

        return new AuthTokens(accessToken, rawRefresh);
    }

    private ClientContext resolveClientContext() {
        try {
            if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
                var req = attrs.getRequest();
                String fwd = req.getHeader("X-Forwarded-For");
                String ip = (fwd != null && !fwd.isBlank()) ? fwd.split(",")[0].trim() : req.getRemoteAddr();
                String ua = req.getHeader("User-Agent");
                String clippedUa = ua != null ? (ua.length() > 250 ? ua.substring(0, 250) : ua) : null;
                return new ClientContext(ip, clippedUa, summarizeUserAgent(ua));
            }
        } catch (Exception ignored) {}
        return new ClientContext(null, null, "Web Session");
    }

    private String summarizeUserAgent(String ua) {
        if (ua == null || ua.isBlank()) return "API / Script Client";
        String lower = ua.toLowerCase();
        String browser = lower.contains("edg") ? "Edge"
                : lower.contains("chrome") ? "Chrome"
                : lower.contains("firefox") ? "Firefox"
                : lower.contains("safari") ? "Safari"
                : lower.contains("curl") ? "cURL"
                : "Browser";
        String os = lower.contains("windows") ? "Windows"
                : lower.contains("mac os") ? "macOS"
                : lower.contains("linux") ? "Linux"
                : lower.contains("android") ? "Android"
                : lower.contains("iphone") ? "iOS"
                : "Client";
        return browser + " on " + os;
    }

    private record ClientContext(String ip, String userAgent, String deviceLabel) {}

    private String createVerificationToken(UUID userId) {
        String raw = jwtService.generateOpaqueToken();
        EmailVerificationToken token = new EmailVerificationToken();
        token.setUserId(userId);
        token.setTokenHash(JwtService.sha256Hex(raw));
        token.setExpiresAt(Instant.now().plus(properties.security().verificationTokenTtlHours(), ChronoUnit.HOURS));
        verificationTokenRepository.save(token);
        return raw;
    }

    private String createOtpCode(UUID userId, String email, String purpose) {
        otpCodeRepository.invalidateActiveOtps(email, purpose);
        String rawOtp = String.format("%06d", secureRandom.nextInt(1_000_000));
        OtpCode code = new OtpCode();
        code.setUserId(userId);
        code.setEmail(email.trim().toLowerCase());
        code.setOtpHash(JwtService.sha256Hex(rawOtp));
        code.setPurpose(purpose);
        code.setExpiresAt(Instant.now().plus(OTP_TTL_MINUTES, ChronoUnit.MINUTES));
        code.setUsed(false);
        code.setAttempts(0);
        otpCodeRepository.save(code);
        return rawOtp;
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
            boolean verificationRequired,
            String otpPreview
    ) {}

    public record LoginRequest(
            @NotBlank @Email String email,
            @NotBlank String password
    ) {}

    public record LoginChallengeResponse(
            boolean requires2fa,
            String pendingToken,
            String email,
            long expiresInSeconds,
            String otpPreview
    ) {}

    public record VerifyOtpRequest(
            @NotBlank String otp,
            String pendingToken,
            @Email String email,
            String purpose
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
    public record SessionItemDto(UUID id, String deviceLabel, String ipAddress, Instant lastUsedAt, Instant expiresAt, Instant createdAt) {}
    public record RevokeOthersRequest(String currentRefreshToken) {}
    public record ExportMyDataDto(
            Instant exportedAt,
            AuthUserInfo profile,
            AuthCompanyInfo workspace,
            List<SessionItemDto> activeSessions,
            List<Map<String, Object>> ownedContracts,
            List<Map<String, Object>> assignedObligations,
            List<Map<String, Object>> activityLogs
    ) {}
}
