package com.signatory.signature;

import com.signatory.audit.AuditLogService;
import com.signatory.common.BusinessException;
import com.signatory.common.ForbiddenException;
import com.signatory.common.PageResponse;
import com.signatory.common.ResourceNotFoundException;
import com.signatory.common.WorkspaceCacheService;
import com.signatory.config.AppProperties;
import com.signatory.contract.Contract;
import com.signatory.contract.ContractRepository;
import com.signatory.contract.ContractVersion;
import com.signatory.contract.ContractVersionRepository;
import com.signatory.counterparty.Counterparty;
import com.signatory.counterparty.CounterpartyRepository;
import com.signatory.email.EmailService;
import com.signatory.integration.AutomationWebhookService;
import com.signatory.notification.NotificationService;
import com.signatory.security.JwtService;
import com.signatory.security.SecurityUtils;
import com.signatory.security.UserPrincipal;
import com.signatory.workspace.Company;
import com.signatory.workspace.CompanyRepository;
import com.signatory.workspace.UserAccountRepository;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class SignatureService {

    private final SignatureRequestRepository signatureRepository;
    private final ContractRepository contractRepository;
    private final ContractVersionRepository versionRepository;
    private final CounterpartyRepository counterpartyRepository;
    private final CompanyRepository companyRepository;
    private final UserAccountRepository userRepository;
    private final JwtService jwtService;
    private final EmailService emailService;
    private final NotificationService notificationService;
    private final AuditLogService auditLogService;
    private final WorkspaceCacheService cacheService;
    private final AutomationWebhookService webhookService;
    private final AppProperties properties;

    public SignatureService(
            SignatureRequestRepository signatureRepository,
            ContractRepository contractRepository,
            ContractVersionRepository versionRepository,
            CounterpartyRepository counterpartyRepository,
            CompanyRepository companyRepository,
            UserAccountRepository userRepository,
            JwtService jwtService,
            EmailService emailService,
            NotificationService notificationService,
            AuditLogService auditLogService,
            WorkspaceCacheService cacheService,
            AutomationWebhookService webhookService,
            AppProperties properties
    ) {
        this.signatureRepository = signatureRepository;
        this.contractRepository = contractRepository;
        this.versionRepository = versionRepository;
        this.counterpartyRepository = counterpartyRepository;
        this.companyRepository = companyRepository;
        this.userRepository = userRepository;
        this.jwtService = jwtService;
        this.emailService = emailService;
        this.notificationService = notificationService;
        this.auditLogService = auditLogService;
        this.cacheService = cacheService;
        this.webhookService = webhookService;
        this.properties = properties;
    }

    @Transactional(readOnly = true)
    public PageResponse<SignatureItemDto> list(String status, UUID contractId, String query, int page, int size) {
        int safeSize = Math.min(Math.max(size, 1), 100);
        var result = signatureRepository.search(
                SecurityUtils.currentCompanyId(),
                blankToNull(status),
                contractId,
                blankToNull(query),
                PageRequest.of(Math.max(page, 0), safeSize)
        ).map(SignatureItemDto::from);
        return PageResponse.from(result);
    }

    @Transactional(readOnly = true)
    public List<SignatureItemDto> listForContract(UUID contractId) {
        UUID companyId = SecurityUtils.currentCompanyId();
        contractRepository.findByIdAndCompanyId(contractId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Contract not found."));
        return signatureRepository.findByContract(companyId, contractId).stream()
                .map(SignatureItemDto::from)
                .toList();
    }

    @Transactional
    public CreatedSignatureDto createRequest(UUID contractId, CreateSignatureRequest req) {
        SecurityUtils.requireAnyRole("ADMIN", "LEGAL_MANAGER", "EMPLOYEE");
        UserPrincipal current = SecurityUtils.currentUser();
        UUID companyId = current.companyId();

        Contract contract = contractRepository.findByIdAndCompanyId(contractId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Contract not found."));

        if ("EMPLOYEE".equals(current.role()) && !contract.getOwnerId().equals(current.userId()) && !contract.getCreatedBy().equals(current.userId())) {
            throw new ForbiddenException("Employees can only request signatures on contracts they own or created.");
        }
        if ("ARCHIVED".equals(contract.getStatus())) {
            throw new BusinessException("Cannot request signatures for an archived contract.");
        }

        String rawToken = jwtService.generateOpaqueToken();
        String signerEmail = req.signerEmail().trim().toLowerCase();

        SignatureRequest sr = new SignatureRequest();
        sr.setCompanyId(companyId);
        sr.setContractId(contractId);
        sr.setVersionId(contract.getCurrentVersionId());
        sr.setSignerName(req.signerName().trim());
        sr.setSignerEmail(signerEmail);
        sr.setSignerUserId(req.signerUserId());
        sr.setRequestedBy(current.userId());
        sr.setTokenHash(JwtService.sha256Hex(rawToken));
        sr.setStatus("PENDING");
        sr.setExpiresAt(Instant.now().plus(req.expiresInDays() != null ? req.expiresInDays() : 14, ChronoUnit.DAYS));
        signatureRepository.save(sr);

        if (req.signerUserId() != null) {
            notificationService.notifyUser(
                    companyId, req.signerUserId(), "CONTRACT",
                    "Signature requested: " + contract.getContractNumber(),
                    current.fullName() + " requested your signature on \"" + contract.getTitle() + "\".",
                    "CONTRACT", contract.getId()
            );
        }

        emailService.sendSignatureRequest(
                signerEmail,
                sr.getSignerName(),
                current.fullName(),
                contract.getContractNumber(),
                contract.getTitle(),
                rawToken
        );

        auditLogService.recordCurrent("SIGNATURE_REQUESTED", "CONTRACT", contract.getId(),
                contract.getContractNumber() + " -> " + signerEmail,
                Map.of("signatureRequestId", sr.getId().toString(), "signerEmail", signerEmail));

        String previewLink = properties.mail().enabled() ? null : properties.frontendBaseUrl() + "/#sign?token=" + rawToken;
        return new CreatedSignatureDto(sr.getId(), sr.getStatus(), sr.getExpiresAt(), previewLink);
    }

    @Transactional
    public void cancelRequest(UUID signatureId) {
        SecurityUtils.requireAnyRole("ADMIN", "LEGAL_MANAGER", "EMPLOYEE");
        UUID companyId = SecurityUtils.currentCompanyId();
        SignatureRequest sr = signatureRepository.findByIdAndCompanyId(signatureId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Signature request not found."));
        if (!"PENDING".equals(sr.getStatus())) {
            throw new BusinessException("Only pending signature requests can be cancelled.");
        }
        sr.setStatus("CANCELLED");
        signatureRepository.save(sr);

        auditLogService.recordCurrent("SIGNATURE_CANCELLED", "CONTRACT", sr.getContractId(),
                sr.getSignerEmail(), Map.of("signatureRequestId", sr.getId().toString()));
    }

    @Transactional(readOnly = true)
    public PublicSignatureDetailDto getPublicByToken(String rawToken) {
        SignatureRequest sr = findValidToken(rawToken);
        Contract c = contractRepository.findByIdAndCompanyId(sr.getContractId(), sr.getCompanyId())
                .orElseThrow(() -> new ResourceNotFoundException("Contract not found."));
        Company company = companyRepository.findById(sr.getCompanyId()).orElse(null);
        Counterparty cp = c.getCounterpartyId() != null
                ? counterpartyRepository.findByIdAndCompanyId(c.getCounterpartyId(), sr.getCompanyId()).orElse(null)
                : null;
        ContractVersion version = sr.getVersionId() != null
                ? versionRepository.findByIdAndCompanyId(sr.getVersionId(), sr.getCompanyId()).orElse(null)
                : null;

        String excerpt = null;
        if (version != null && version.getExtractedText() != null && !version.getExtractedText().isBlank()) {
            String txt = version.getExtractedText();
            excerpt = txt.length() > 4000 ? txt.substring(0, 4000) + "\n..." : txt;
        }

        String effectiveStatus = ("PENDING".equals(sr.getStatus()) && sr.getExpiresAt().isBefore(Instant.now()))
                ? "EXPIRED"
                : sr.getStatus();

        return new PublicSignatureDetailDto(
                sr.getId(),
                effectiveStatus,
                company != null ? company.getName() : "Signatory Workspace",
                c.getContractNumber(),
                c.getTitle(),
                cp != null ? cp.getName() : "Unassigned",
                c.getContractType(),
                c.getSummary(),
                version != null ? version.getFileName() : null,
                version != null ? version.getVersionNumber() : 0,
                excerpt,
                sr.getSignerName(),
                sr.getSignerEmail(),
                sr.getSignedName(),
                sr.getSignedAt(),
                sr.getExpiresAt()
        );
    }

    @Transactional
    public void signByToken(String rawToken, PublicSignAction req, String clientIp) {
        SignatureRequest sr = findValidToken(rawToken);
        if (!"PENDING".equals(sr.getStatus())) {
            throw new BusinessException("This signature request is already " + sr.getStatus().toLowerCase() + ".");
        }
        if (sr.getExpiresAt().isBefore(Instant.now())) {
            sr.setStatus("EXPIRED");
            signatureRepository.save(sr);
            throw new BusinessException("This signature request has expired.");
        }

        Contract contract = contractRepository.findByIdAndCompanyId(sr.getContractId(), sr.getCompanyId())
                .orElseThrow(() -> new ResourceNotFoundException("Contract not found."));

        sr.setStatus("SIGNED");
        sr.setSignedName(req.signedName().trim());
        sr.setSignatureNote(blankToNull(req.note()));
        sr.setSignerIp(clientIp);
        sr.setSignedAt(Instant.now());
        signatureRepository.save(sr);

        if (contract.getSignedDate() == null) {
            contract.setSignedDate(LocalDate.now());
        }
        if ("APPROVED".equals(contract.getStatus()) || "DRAFT".equals(contract.getStatus())) {
            contract.setStatus("ACTIVE");
        }
        contractRepository.save(contract);

        notificationService.notifyUser(
                sr.getCompanyId(), contract.getOwnerId(), "CONTRACT",
                "Contract signed: " + contract.getContractNumber(),
                sr.getSignedName() + " (" + sr.getSignerEmail() + ") signed \"" + contract.getTitle() + "\".",
                "CONTRACT", contract.getId()
        );

        auditLogService.record(sr.getCompanyId(), sr.getSignerUserId(), sr.getSignerEmail(), sr.getSignedName(),
                "CONTRACT_SIGNED", "CONTRACT", contract.getId(), contract.getContractNumber() + " — " + contract.getTitle(),
                Map.of("signatureRequestId", sr.getId().toString(), "signedAt", sr.getSignedAt().toString()));
        cacheService.evictCompany(sr.getCompanyId());

        webhookService.emitEvent(sr.getCompanyId(), "contract.signed", Map.of(
                "contractId", contract.getId().toString(),
                "contractNumber", contract.getContractNumber(),
                "title", contract.getTitle(),
                "signedBy", sr.getSignedName(),
                "signerEmail", sr.getSignerEmail()
        ));
    }

    @Transactional
    public void declineByToken(String rawToken, PublicDeclineAction req, String clientIp) {
        SignatureRequest sr = findValidToken(rawToken);
        if (!"PENDING".equals(sr.getStatus())) {
            throw new BusinessException("This signature request is already " + sr.getStatus().toLowerCase() + ".");
        }
        sr.setStatus("DECLINED");
        sr.setSignatureNote(blankToNull(req != null ? req.reason() : null));
        sr.setSignerIp(clientIp);
        sr.setSignedAt(Instant.now());
        signatureRepository.save(sr);

        Contract contract = contractRepository.findByIdAndCompanyId(sr.getContractId(), sr.getCompanyId()).orElse(null);
        if (contract != null) {
            notificationService.notifyUser(
                    sr.getCompanyId(), contract.getOwnerId(), "CONTRACT",
                    "Signature declined: " + contract.getContractNumber(),
                    sr.getSignerName() + " declined to sign \"" + contract.getTitle() + "\".",
                    "CONTRACT", contract.getId()
            );
            auditLogService.record(sr.getCompanyId(), sr.getSignerUserId(), sr.getSignerEmail(), sr.getSignerName(),
                    "SIGNATURE_DECLINED", "CONTRACT", contract.getId(), contract.getContractNumber(),
                    Map.of("reason", sr.getSignatureNote() != null ? sr.getSignatureNote() : ""));
        }
    }

    private SignatureRequest findValidToken(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            throw new BusinessException("Signature token is required.");
        }
        return signatureRepository.findByTokenHash(JwtService.sha256Hex(rawToken.trim()))
                .orElseThrow(() -> new ResourceNotFoundException("Invalid or unknown signature link."));
    }

    private String blankToNull(String val) {
        return (val == null || val.isBlank()) ? null : val.trim();
    }

    public record CreateSignatureRequest(
            @NotBlank @Size(max = 150) String signerName,
            @NotBlank @Email @Size(max = 255) String signerEmail,
            UUID signerUserId,
            Integer expiresInDays
    ) {}

    public record CreatedSignatureDto(UUID id, String status, Instant expiresAt, String signingLinkPreview) {}
    public record PublicSignAction(@NotBlank @Size(min = 2, max = 150) String signedName, @Size(max = 500) String note) {}
    public record PublicDeclineAction(@Size(max = 500) String reason) {}

    public record SignatureItemDto(
            UUID id,
            UUID contractId,
            String contractNumber,
            String contractTitle,
            String counterpartyName,
            UUID versionId,
            String signerName,
            String signerEmail,
            UUID requestedBy,
            String requestedByName,
            String status,
            String signedName,
            String signatureNote,
            Instant signedAt,
            Instant expiresAt,
            Instant createdAt
    ) {
        static SignatureItemDto from(SignatureRequestRepository.SignatureProjection p) {
            return new SignatureItemDto(
                    p.getId(), p.getContractId(), p.getContractNumber(), p.getContractTitle(),
                    p.getCounterpartyName(), p.getVersionId(), p.getSignerName(), p.getSignerEmail(),
                    p.getRequestedBy(), p.getRequestedByName(), p.getStatus(), p.getSignedName(),
                    p.getSignatureNote(), p.getSignedAt(), p.getExpiresAt(), p.getCreatedAt()
            );
        }
    }

    public record PublicSignatureDetailDto(
            UUID id,
            String status,
            String companyName,
            String contractNumber,
            String contractTitle,
            String counterpartyName,
            String contractType,
            String summary,
            String fileName,
            int versionNumber,
            String documentExcerpt,
            String signerName,
            String signerEmail,
            String signedName,
            Instant signedAt,
            Instant expiresAt
    ) {}
}
