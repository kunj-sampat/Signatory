package com.signatory.workspace;

import com.signatory.audit.AuditLogService;
import com.signatory.auth.RefreshTokenRepository;
import com.signatory.common.BusinessException;
import com.signatory.common.ForbiddenException;
import com.signatory.common.PageResponse;
import com.signatory.common.ResourceNotFoundException;
import com.signatory.common.WorkspaceCacheService;
import com.signatory.config.AppProperties;
import com.signatory.email.EmailService;
import com.signatory.security.JwtService;
import com.signatory.security.PasswordPolicy;
import com.signatory.security.SecurityUtils;
import com.signatory.security.UserPrincipal;
import jakarta.persistence.criteria.Predicate;
import jakarta.validation.constraints.*;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class WorkspaceService {

    private static final Set<String> VALID_ROLES = Set.of("ADMIN", "LEGAL_MANAGER", "APPROVER", "EMPLOYEE", "VIEWER");
    private static final Set<String> VALID_STATUSES = Set.of("PENDING_VERIFICATION", "ACTIVE", "SUSPENDED");
    private static final Set<String> VALID_VIEW_COLORS = Set.of("blue", "gray", "orange", "green", "red");

    private final CompanyRepository companyRepository;
    private final UserAccountRepository userRepository;
    private final SavedViewRepository savedViewRepository;
    private final WorkspaceInvitationRepository invitationRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final EmailService emailService;
    private final AuditLogService auditLogService;
    private final WorkspaceCacheService cacheService;
    private final AppProperties properties;

    public WorkspaceService(
            CompanyRepository companyRepository,
            UserAccountRepository userRepository,
            SavedViewRepository savedViewRepository,
            WorkspaceInvitationRepository invitationRepository,
            RefreshTokenRepository refreshTokenRepository,
            PasswordEncoder passwordEncoder,
            JwtService jwtService,
            EmailService emailService,
            AuditLogService auditLogService,
            WorkspaceCacheService cacheService,
            AppProperties properties
    ) {
        this.companyRepository = companyRepository;
        this.userRepository = userRepository;
        this.savedViewRepository = savedViewRepository;
        this.invitationRepository = invitationRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.emailService = emailService;
        this.auditLogService = auditLogService;
        this.cacheService = cacheService;
        this.properties = properties;
    }

    @Transactional(readOnly = true)
    public CompanyResponse getCurrentCompany() {
        Company company = companyRepository.findById(SecurityUtils.currentCompanyId())
                .orElseThrow(() -> new ResourceNotFoundException("Company workspace not found."));
        return CompanyResponse.from(company);
    }

    @Transactional
    public CompanyResponse updateCurrentCompany(UpdateCompanyRequest req) {
        SecurityUtils.requireAnyRole("ADMIN");
        Company company = companyRepository.findById(SecurityUtils.currentCompanyId())
                .orElseThrow(() -> new ResourceNotFoundException("Company workspace not found."));

        company.setName(req.name().trim());
        company.setIndustry(req.industry() != null ? req.industry().trim() : null);
        company.setDefaultCurrency(req.defaultCurrency().toUpperCase());
        company.setFiscalYearStartMonth(req.fiscalYearStartMonth());
        company.setDefaultNoticeDays(req.defaultNoticeDays());
        companyRepository.save(company);

        auditLogService.recordCurrent("WORKSPACE_UPDATED", "COMPANY", company.getId(), company.getName(),
                Map.of("currency", company.getDefaultCurrency(), "defaultNoticeDays", company.getDefaultNoticeDays()));

        return CompanyResponse.from(company);
    }

    @Transactional(readOnly = true)
    public List<UserSummary> listActiveDirectoryUsers() {
        UUID companyId = SecurityUtils.currentCompanyId();
        return cacheService.getOrCompute(companyId, "userDirectory", 60_000L, () ->
                userRepository.findByCompanyIdAndStatusOrderByFullNameAsc(companyId, "ACTIVE")
                        .stream()
                        .map(u -> new UserSummary(u.getId(), u.getFullName(), u.getEmail(), u.getRole(), u.getJobTitle()))
                        .toList()
        );
    }

    @Transactional(readOnly = true)
    public PageResponse<UserResponse> listUsers(String role, String status, String query, int page, int size) {
        SecurityUtils.requireAnyRole("ADMIN", "LEGAL_MANAGER");
        UUID companyId = SecurityUtils.currentCompanyId();
        int safeSize = Math.min(Math.max(size, 1), 100);

        Specification<UserAccount> spec = (root, cq, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("companyId"), companyId));
            if (blankToNull(role) != null) {
                predicates.add(cb.equal(root.get("role"), role.trim()));
            }
            if (blankToNull(status) != null) {
                predicates.add(cb.equal(root.get("status"), status.trim()));
            }
            String q = blankToNull(query);
            if (q != null) {
                String pattern = "%" + q.toLowerCase() + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("fullName")), pattern),
                        cb.like(cb.lower(root.get("email")), pattern)
                ));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };

        var result = userRepository.findAll(
                spec,
                PageRequest.of(Math.max(page, 0), safeSize, Sort.by(Sort.Direction.ASC, "fullName"))
        ).map(UserResponse::from);
        return PageResponse.from(result);
    }

    @Transactional
    public UserResponse createWorkspaceUser(CreateUserRequest req) {
        SecurityUtils.requireAnyRole("ADMIN");
        PasswordPolicy.validate(req.temporaryPassword());
        UUID companyId = SecurityUtils.currentCompanyId();
        String normalizedEmail = req.email().trim().toLowerCase();

        if (!VALID_ROLES.contains(req.role())) {
            throw new BusinessException("Invalid role specified.");
        }
        if (userRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            throw new BusinessException("An account with this email already exists.", HttpStatus.CONFLICT);
        }

        UserAccount user = new UserAccount();
        user.setCompanyId(companyId);
        user.setEmail(normalizedEmail);
        user.setPasswordHash(passwordEncoder.encode(req.temporaryPassword()));
        user.setFullName(req.fullName().trim());
        user.setJobTitle(req.jobTitle() != null ? req.jobTitle().trim() : null);
        user.setRole(req.role());
        user.setEmailVerified(true);
        user.setEmailVerifiedAt(Instant.now());
        user.setStatus("ACTIVE");
        userRepository.save(user);

        auditLogService.recordCurrent("USER_CREATED", "USER", user.getId(), user.getEmail(),
                Map.of("role", user.getRole(), "fullName", user.getFullName()));
        cacheService.evictCompany(companyId);

        return UserResponse.from(user);
    }

    @Transactional
    public UserResponse updateUser(UUID userId, UpdateUserRequest req) {
        SecurityUtils.requireAnyRole("ADMIN");
        UUID companyId = SecurityUtils.currentCompanyId();
        UserAccount target = userRepository.findByIdAndCompanyId(userId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Workspace member not found."));

        if (!VALID_ROLES.contains(req.role())) {
            throw new BusinessException("Invalid role.");
        }
        if (!VALID_STATUSES.contains(req.status())) {
            throw new BusinessException("Invalid account status.");
        }

        boolean losingAdmin = "ADMIN".equals(target.getRole()) &&
                (!"ADMIN".equals(req.role()) || !"ACTIVE".equals(req.status()));
        if (losingAdmin) {
            long activeAdmins = userRepository.countByCompanyIdAndRoleAndStatus(companyId, "ADMIN", "ACTIVE");
            if (activeAdmins <= 1) {
                throw new BusinessException("At least one active company administrator is required.");
            }
        }

        boolean revokeSessions = !"ACTIVE".equals(req.status()) || !req.role().equals(target.getRole());

        target.setFullName(req.fullName().trim());
        target.setJobTitle(req.jobTitle() != null ? req.jobTitle().trim() : null);
        target.setRole(req.role());
        target.setStatus(req.status());
        userRepository.save(target);

        if (revokeSessions) {
            refreshTokenRepository.revokeAllForUser(target.getId());
        }

        auditLogService.recordCurrent("USER_UPDATED", "USER", target.getId(), target.getEmail(),
                Map.of("role", target.getRole(), "status", target.getStatus(), "sessionsRevoked", revokeSessions));
        cacheService.evictCompany(companyId);

        return UserResponse.from(target);
    }

    @Transactional(readOnly = true)
    public List<SavedViewResponse> listSavedViews() {
        return savedViewRepository.findByCompanyIdOrderByCreatedAtAsc(SecurityUtils.currentCompanyId())
                .stream()
                .map(SavedViewResponse::from)
                .toList();
    }

    @Transactional
    public SavedViewResponse createSavedView(CreateSavedViewRequest req) {
        SecurityUtils.requireAnyRole("ADMIN", "LEGAL_MANAGER", "APPROVER", "EMPLOYEE");
        String color = VALID_VIEW_COLORS.contains(req.color()) ? req.color() : "blue";
        SavedView view = new SavedView();
        view.setCompanyId(SecurityUtils.currentCompanyId());
        view.setCreatedBy(SecurityUtils.currentUserId());
        view.setName(req.name().trim());
        view.setColor(color);
        view.setTargetPage(req.targetPage().trim());
        view.setFilterParams(req.filterParams() != null ? req.filterParams() : Map.of());
        savedViewRepository.save(view);
        return SavedViewResponse.from(view);
    }

    @Transactional
    public void deleteSavedView(UUID id) {
        SecurityUtils.requireAnyRole("ADMIN", "LEGAL_MANAGER", "APPROVER", "EMPLOYEE");
        SavedView view = savedViewRepository.findByIdAndCompanyId(id, SecurityUtils.currentCompanyId())
                .orElseThrow(() -> new ResourceNotFoundException("Saved view not found."));
        savedViewRepository.delete(view);
    }

    @Transactional(readOnly = true)
    public List<InvitationResponse> listInvitations() {
        SecurityUtils.requireAnyRole("ADMIN", "LEGAL_MANAGER");
        return invitationRepository.findByCompanyIdOrderByCreatedAtDesc(SecurityUtils.currentCompanyId())
                .stream()
                .map(i -> new InvitationResponse(
                        i.getId(), i.getEmail(), i.getFullName(), i.getJobTitle(),
                        i.getRole(), i.getStatus(), i.getExpiresAt(), i.getAcceptedAt(), i.getCreatedAt(), null
                ))
                .toList();
    }

    @Transactional
    public InvitationResponse createInvitation(CreateInvitationRequest req) {
        SecurityUtils.requireAnyRole("ADMIN");
        UserPrincipal current = SecurityUtils.currentUser();
        UUID companyId = current.companyId();
        String email = req.email().trim().toLowerCase();

        if (!VALID_ROLES.contains(req.role())) {
            throw new BusinessException("Invalid role specified.");
        }
        if (userRepository.existsByEmailIgnoreCase(email)) {
            throw new BusinessException("An account with this email already exists.", HttpStatus.CONFLICT);
        }
        if (invitationRepository.existsByCompanyIdAndEmailIgnoreCaseAndStatus(companyId, email, "PENDING")) {
            throw new BusinessException("A pending invitation already exists for this email.", HttpStatus.CONFLICT);
        }

        Company company = companyRepository.findById(companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Company workspace not found."));

        String rawToken = jwtService.generateOpaqueToken();
        WorkspaceInvitation inv = new WorkspaceInvitation();
        inv.setCompanyId(companyId);
        inv.setEmail(email);
        inv.setFullName(req.fullName().trim());
        inv.setJobTitle(blankToNull(req.jobTitle()));
        inv.setRole(req.role());
        inv.setTokenHash(JwtService.sha256Hex(rawToken));
        inv.setStatus("PENDING");
        inv.setInvitedBy(current.userId());
        inv.setExpiresAt(Instant.now().plus(properties.security().invitationTtlDays(), ChronoUnit.DAYS));
        invitationRepository.save(inv);

        emailService.sendTeamInvitation(
                email, inv.getFullName(), company.getName(), inv.getRole(), current.fullName(), rawToken
        );

        auditLogService.recordCurrent("USER_INVITED", "USER", inv.getId(), email,
                Map.of("role", inv.getRole(), "fullName", inv.getFullName()));

        String previewLink = properties.mail().enabled() ? null : properties.frontendBaseUrl() + "/#accept-invite?token=" + rawToken;
        return new InvitationResponse(
                inv.getId(), inv.getEmail(), inv.getFullName(), inv.getJobTitle(),
                inv.getRole(), inv.getStatus(), inv.getExpiresAt(), inv.getAcceptedAt(), inv.getCreatedAt(), previewLink
        );
    }

    @Transactional
    public void revokeInvitation(UUID id) {
        SecurityUtils.requireAnyRole("ADMIN");
        WorkspaceInvitation inv = invitationRepository.findByIdAndCompanyId(id, SecurityUtils.currentCompanyId())
                .orElseThrow(() -> new ResourceNotFoundException("Invitation not found."));
        if (!"PENDING".equals(inv.getStatus())) {
            throw new BusinessException("Only pending invitations can be revoked.");
        }
        inv.setStatus("REVOKED");
        invitationRepository.save(inv);
        auditLogService.recordCurrent("INVITATION_REVOKED", "USER", inv.getId(), inv.getEmail(), Map.of());
    }

    @Transactional(readOnly = true)
    public GovernanceResponse getGovernance() {
        SecurityUtils.requireAnyRole("ADMIN", "LEGAL_MANAGER");
        Company company = companyRepository.findById(SecurityUtils.currentCompanyId())
                .orElseThrow(() -> new ResourceNotFoundException("Company workspace not found."));
        return new GovernanceResponse(
                company.getRetentionDays(),
                company.getFeatureFlags(),
                properties.security().impersonationEnabled()
        );
    }

    @Transactional
    public GovernanceResponse updateGovernance(UpdateGovernanceRequest req) {
        SecurityUtils.requireAnyRole("ADMIN");
        Company company = companyRepository.findById(SecurityUtils.currentCompanyId())
                .orElseThrow(() -> new ResourceNotFoundException("Company workspace not found."));
        company.setRetentionDays(req.retentionDays());
        if (req.featureFlags() != null) {
            company.setFeatureFlags(req.featureFlags());
        }
        companyRepository.save(company);
        auditLogService.recordCurrent("WORKSPACE_GOVERNANCE_UPDATED", "COMPANY", company.getId(), company.getName(),
                Map.of("retentionDays", company.getRetentionDays(), "featureFlags", company.getFeatureFlags()));
        return new GovernanceResponse(
                company.getRetentionDays(),
                company.getFeatureFlags(),
                properties.security().impersonationEnabled()
        );
    }

    @Transactional
    public ImpersonationResponse impersonateMember(UUID targetUserId) {
        SecurityUtils.requireAnyRole("ADMIN");
        if (!properties.security().impersonationEnabled()) {
            throw new ForbiddenException("Admin impersonation is disabled by system policy.");
        }
        UserPrincipal admin = SecurityUtils.currentUser();
        if (admin.userId().equals(targetUserId)) {
            throw new BusinessException("Cannot impersonate your own active account.");
        }
        UserAccount target = userRepository.findByIdAndCompanyId(targetUserId, admin.companyId())
                .orElseThrow(() -> new ResourceNotFoundException("Workspace member not found."));
        if (!"ACTIVE".equals(target.getStatus())) {
            throw new BusinessException("Cannot impersonate a non-active user account.");
        }

        UserPrincipal targetPrincipal = new UserPrincipal(
                target.getId(), target.getCompanyId(), target.getEmail(), target.getFullName(), target.getRole()
        );
        int ttl = properties.security().impersonationTtlMinutes();
        String token = jwtService.generateImpersonationToken(targetPrincipal, admin.userId(), ttl);

        auditLogService.recordCurrent("ADMIN_IMPERSONATION_STARTED", "USER", target.getId(), target.getEmail(),
                Map.of("targetRole", target.getRole(), "ttlMinutes", ttl));

        return new ImpersonationResponse(token, target.getId(), target.getEmail(), target.getRole(), ttl);
    }

    private String blankToNull(String val) {
        return (val == null || val.isBlank()) ? null : val.trim();
    }

    public record CompanyResponse(
            UUID id,
            String name,
            String slug,
            String industry,
            String defaultCurrency,
            short fiscalYearStartMonth,
            int defaultNoticeDays,
            Instant createdAt
    ) {
        static CompanyResponse from(Company c) {
            return new CompanyResponse(
                    c.getId(), c.getName(), c.getSlug(), c.getIndustry(),
                    c.getDefaultCurrency(), c.getFiscalYearStartMonth(),
                    c.getDefaultNoticeDays(), c.getCreatedAt()
            );
        }
    }

    public record UpdateCompanyRequest(
            @NotBlank @Size(max = 150) String name,
            @Size(max = 100) String industry,
            @NotBlank @Pattern(regexp = "^[A-Za-z]{3}$") String defaultCurrency,
            @Min(1) @Max(12) short fiscalYearStartMonth,
            @Min(0) @Max(365) int defaultNoticeDays
    ) {}

    public record UserSummary(UUID id, String fullName, String email, String role, String jobTitle) {}

    public record UserResponse(
            UUID id,
            String email,
            String fullName,
            String jobTitle,
            String role,
            String status,
            boolean emailVerified,
            Instant lastLoginAt,
            Instant createdAt
    ) {
        static UserResponse from(UserAccount u) {
            return new UserResponse(
                    u.getId(), u.getEmail(), u.getFullName(), u.getJobTitle(),
                    u.getRole(), u.getStatus(), u.isEmailVerified(),
                    u.getLastLoginAt(), u.getCreatedAt()
            );
        }
    }

    public record CreateUserRequest(
            @NotBlank @Email @Size(max = 255) String email,
            @NotBlank @Size(min = 2, max = 150) String fullName,
            @Size(max = 120) String jobTitle,
            @NotBlank String role,
            @NotBlank @Size(min = 8, max = 128) String temporaryPassword
    ) {}

    public record UpdateUserRequest(
            @NotBlank @Size(min = 2, max = 150) String fullName,
            @Size(max = 120) String jobTitle,
            @NotBlank String role,
            @NotBlank String status
    ) {}

    public record SavedViewResponse(
            UUID id,
            String name,
            String color,
            String targetPage,
            Map<String, Object> filterParams
    ) {
        static SavedViewResponse from(SavedView v) {
            return new SavedViewResponse(v.getId(), v.getName(), v.getColor(), v.getTargetPage(), v.getFilterParams());
        }
    }

    public record CreateSavedViewRequest(
            @NotBlank @Size(max = 100) String name,
            @NotBlank String color,
            @NotBlank @Size(max = 40) String targetPage,
            Map<String, Object> filterParams
    ) {}

    public record CreateInvitationRequest(
            @NotBlank @Email @Size(max = 255) String email,
            @NotBlank @Size(min = 2, max = 150) String fullName,
            @Size(max = 120) String jobTitle,
            @NotBlank String role
    ) {}

    public record InvitationResponse(
            UUID id,
            String email,
            String fullName,
            String jobTitle,
            String role,
            String status,
            Instant expiresAt,
            Instant acceptedAt,
            Instant createdAt,
            String inviteLinkPreview
    ) {}

    public record GovernanceResponse(int retentionDays, Map<String, Object> featureFlags, boolean impersonationAllowed) {}
    public record UpdateGovernanceRequest(@Min(30) @Max(3650) int retentionDays, Map<String, Object> featureFlags) {}
    public record ImpersonationResponse(String accessToken, UUID targetUserId, String targetEmail, String targetRole, int expiresInMinutes) {}
}
