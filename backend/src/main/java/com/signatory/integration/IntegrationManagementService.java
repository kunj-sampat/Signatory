package com.signatory.integration;

import com.signatory.audit.AuditLogService;
import com.signatory.common.BusinessException;
import com.signatory.common.PageResponse;
import com.signatory.common.ResourceNotFoundException;
import com.signatory.contract.Contract;
import com.signatory.contract.ContractRepository;
import com.signatory.contract.ContractVersion;
import com.signatory.contract.ContractVersionRepository;
import com.signatory.security.FieldCryptoService;
import com.signatory.security.JwtService;
import com.signatory.security.SecurityUtils;
import com.signatory.security.UserPrincipal;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.net.InetAddress;
import java.net.URI;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;

@Service
public class IntegrationManagementService {

    private static final Set<String> VALID_SCOPES = Set.of("READ", "WRITE", "ADMIN");

    private final WorkspaceApiKeyRepository apiKeyRepository;
    private final WebhookEndpointRepository webhookRepository;
    private final WebhookDeliveryRepository deliveryRepository;
    private final ContractRepository contractRepository;
    private final ContractVersionRepository versionRepository;
    private final JwtService jwtService;
    private final FieldCryptoService cryptoService;
    private final AuditLogService auditLogService;

    public IntegrationManagementService(
            WorkspaceApiKeyRepository apiKeyRepository,
            WebhookEndpointRepository webhookRepository,
            WebhookDeliveryRepository deliveryRepository,
            ContractRepository contractRepository,
            ContractVersionRepository versionRepository,
            JwtService jwtService,
            FieldCryptoService cryptoService,
            AuditLogService auditLogService
    ) {
        this.apiKeyRepository = apiKeyRepository;
        this.webhookRepository = webhookRepository;
        this.deliveryRepository = deliveryRepository;
        this.contractRepository = contractRepository;
        this.versionRepository = versionRepository;
        this.jwtService = jwtService;
        this.cryptoService = cryptoService;
        this.auditLogService = auditLogService;
    }

    @Transactional(readOnly = true)
    public List<ApiKeyDto> listApiKeys() {
        SecurityUtils.requireAnyRole("ADMIN");
        return apiKeyRepository.findByCompanyIdOrderByCreatedAtDesc(SecurityUtils.currentCompanyId())
                .stream()
                .map(ApiKeyDto::from)
                .toList();
    }

    @Transactional
    public CreatedApiKeyDto createApiKey(CreateApiKeyRequest req) {
        SecurityUtils.requireAnyRole("ADMIN");
        UserPrincipal current = SecurityUtils.currentUser();

        List<String> scopes = (req.scopes() == null || req.scopes().isEmpty())
                ? List.of("READ")
                : req.scopes().stream().map(String::toUpperCase).distinct().toList();
        for (String s : scopes) {
            if (!VALID_SCOPES.contains(s)) {
                throw new BusinessException("Invalid API key scope: " + s);
            }
        }

        String rawKey = "sig_live_" + jwtService.generateOpaqueToken();
        String prefix = rawKey.substring(0, 16);

        WorkspaceApiKey entity = new WorkspaceApiKey();
        entity.setCompanyId(current.companyId());
        entity.setName(req.name().trim());
        entity.setKeyPrefix(prefix);
        entity.setKeyHash(JwtService.sha256Hex(rawKey));
        entity.setScopes(scopes);
        entity.setCreatedBy(current.userId());
        entity.setExpiresAt(req.expiresInDays() != null
                ? Instant.now().plus(req.expiresInDays(), ChronoUnit.DAYS)
                : null);
        apiKeyRepository.save(entity);

        auditLogService.recordCurrent("API_KEY_CREATED", "API_KEY", entity.getId(), entity.getName(),
                Map.of("prefix", prefix, "scopes", scopes));

        return new CreatedApiKeyDto(ApiKeyDto.from(entity), rawKey);
    }

    @Transactional
    public void revokeApiKey(UUID id) {
        SecurityUtils.requireAnyRole("ADMIN");
        WorkspaceApiKey key = apiKeyRepository.findByIdAndCompanyId(id, SecurityUtils.currentCompanyId())
                .orElseThrow(() -> new ResourceNotFoundException("API key not found."));
        key.setRevokedAt(Instant.now());
        apiKeyRepository.save(key);
        auditLogService.recordCurrent("API_KEY_REVOKED", "API_KEY", id, key.getName(), Map.of());
    }

    @Transactional(readOnly = true)
    public List<WebhookDto> listWebhooks() {
        SecurityUtils.requireAnyRole("ADMIN", "LEGAL_MANAGER");
        return webhookRepository.findByCompanyIdOrderByCreatedAtDesc(SecurityUtils.currentCompanyId())
                .stream()
                .map(WebhookDto::from)
                .toList();
    }

    @Transactional
    public CreatedWebhookDto createWebhook(CreateWebhookRequest req) {
        SecurityUtils.requireAnyRole("ADMIN");
        String url = validateWebhookUrl(req.targetUrl());
        String rawSecret = "whsec_" + jwtService.generateOpaqueToken();

        WebhookEndpoint ep = new WebhookEndpoint();
        ep.setCompanyId(SecurityUtils.currentCompanyId());
        ep.setName(req.name().trim());
        ep.setTargetUrl(url);
        ep.setSigningSecretEnc(cryptoService.encrypt(rawSecret));
        ep.setSubscribedEvents(req.events() != null && !req.events().isEmpty()
                ? req.events()
                : List.of("contract.created", "contract.approved", "contract.signed", "contract.expiring"));
        ep.setCreatedBy(SecurityUtils.currentUserId());
        webhookRepository.save(ep);

        auditLogService.recordCurrent("WEBHOOK_CREATED", "WEBHOOK", ep.getId(), ep.getName(), Map.of("url", url));
        return new CreatedWebhookDto(WebhookDto.from(ep), rawSecret);
    }

    @Transactional
    public void deleteWebhook(UUID id) {
        SecurityUtils.requireAnyRole("ADMIN");
        WebhookEndpoint ep = webhookRepository.findByIdAndCompanyId(id, SecurityUtils.currentCompanyId())
                .orElseThrow(() -> new ResourceNotFoundException("Webhook endpoint not found."));
        webhookRepository.delete(ep);
        auditLogService.recordCurrent("WEBHOOK_DELETED", "WEBHOOK", id, ep.getName(), Map.of());
    }

    @Transactional(readOnly = true)
    public PageResponse<WebhookDelivery> listWebhookDeliveries(int page, int size) {
        SecurityUtils.requireAnyRole("ADMIN", "LEGAL_MANAGER");
        int safeSize = Math.min(Math.max(size, 1), 100);
        return PageResponse.from(deliveryRepository.findByCompanyIdOrderByAttemptedAtDesc(
                SecurityUtils.currentCompanyId(), PageRequest.of(Math.max(page, 0), safeSize)
        ));
    }

    /**
     * Deterministic contract risk scoring & heuristic obligation extraction (AI-ready hook).
     */
    @Transactional
    public RiskAssessmentResult assessContractRisk(UUID contractId) {
        SecurityUtils.requireAnyRole("ADMIN", "LEGAL_MANAGER", "APPROVER");
        UUID companyId = SecurityUtils.currentCompanyId();
        Contract c = contractRepository.findByIdAndCompanyId(contractId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Contract not found."));

        int score = 15;
        List<String> factors = new ArrayList<>();

        if (c.getContractValue().compareTo(new BigDecimal("250000")) >= 0) {
            score += 20;
            factors.add("High financial exposure (>= 250,000 " + c.getCurrency() + ")");
        }
        if ("AUTO_RENEW".equals(c.getRenewalType()) && c.getNoticePeriodDays() >= 60) {
            score += 18;
            factors.add("Auto-renewal clause with long notice window (" + c.getNoticePeriodDays() + " days)");
        }
        if (c.getCounterpartyId() == null) {
            score += 15;
            factors.add("Missing assigned counterparty profile");
        }
        if (c.getExpiryDate() == null) {
            score += 12;
            factors.add("No explicit expiry date recorded");
        } else if (c.getExpiryDate().isBefore(LocalDate.now().plusDays(30))) {
            score += 15;
            factors.add("Agreement expiring or within 30-day renewal cutoff");
        }
        if (c.getCurrentVersionId() == null) {
            score += 15;
            factors.add("No executed or draft document file uploaded");
        } else {
            String text = versionRepository.findByIdAndCompanyId(c.getCurrentVersionId(), companyId)
                    .map(ContractVersion::getExtractedText)
                    .orElse("");
            String lower = text != null ? text.toLowerCase() : "";
            if (lower.contains("unlimited liability") || lower.contains("uncapped liability")) {
                score += 20;
                factors.add("Detected uncapped/unlimited liability phrasing in document text");
            }
            if (lower.contains("indemnify") || lower.contains("liquidated damages")) {
                score += 8;
                factors.add("Contains indemnity or liquidated damages obligations");
            }
        }

        int finalScore = Math.min(100, score);
        String level = finalScore >= 75 ? "CRITICAL"
                : finalScore >= 50 ? "HIGH"
                : finalScore >= 30 ? "MEDIUM"
                : "LOW";

        c.setRiskScore((short) finalScore);
        c.setRiskLevel(level);
        contractRepository.save(c);

        auditLogService.recordCurrent("CONTRACT_RISK_ASSESSED", "CONTRACT", c.getId(),
                c.getContractNumber(), Map.of("score", finalScore, "level", level));

        return new RiskAssessmentResult(c.getId(), finalScore, level, factors);
    }

    @Transactional(readOnly = true)
    public List<SuggestedObligationDto> extractObligationCandidates(UUID contractId) {
        SecurityUtils.requireAnyRole("ADMIN", "LEGAL_MANAGER", "APPROVER", "EMPLOYEE");
        UUID companyId = SecurityUtils.currentCompanyId();
        Contract c = contractRepository.findByIdAndCompanyId(contractId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Contract not found."));

        List<SuggestedObligationDto> results = new ArrayList<>();
        if (c.getCurrentVersionId() != null) {
            String text = versionRepository.findByIdAndCompanyId(c.getCurrentVersionId(), companyId)
                    .map(ContractVersion::getExtractedText)
                    .orElse("");
            if (text != null) {
                for (String rawLine : text.split("\n")) {
                    String line = rawLine.trim();
                    if (line.length() < 15 || line.length() > 300) continue;
                    String lower = line.toLowerCase();
                    if (lower.contains("shall") || lower.contains("must ") || lower.contains("net ") || lower.contains("soc-2") || lower.contains("deliver")) {
                        String type = lower.contains("pay") || lower.contains("net ") || lower.contains("invoice") ? "PAYMENT"
                                : lower.contains("soc") || lower.contains("audit") || lower.contains("iso") ? "COMPLIANCE"
                                : lower.contains("sla") || lower.contains("uptime") ? "SLA"
                                : "DELIVERABLE";
                        results.add(new SuggestedObligationDto(
                                line.length() > 90 ? line.substring(0, 87) + "..." : line,
                                type,
                                line,
                                LocalDate.now().plusDays(30)
                        ));
                        if (results.size() >= 8) break;
                    }
                }
            }
        }
        return results;
    }

    private String validateWebhookUrl(String raw) {
        try {
            URI uri = URI.create(raw.trim());
            String scheme = uri.getScheme();
            if (scheme == null || (!"https".equalsIgnoreCase(scheme) && !"http".equalsIgnoreCase(scheme))) {
                throw new BusinessException("Webhook URL must use http or https.");
            }
            String host = uri.getHost();
            if (host == null || host.isBlank()) {
                throw new BusinessException("Webhook URL host is missing.");
            }
            InetAddress addr = InetAddress.getByName(host);
            if (addr.isLinkLocalAddress() || addr.isAnyLocalAddress() || addr.isMulticastAddress()) {
                throw new BusinessException("Webhook URL cannot target internal/link-local addresses.");
            }
            return uri.toString();
        } catch (BusinessException be) {
            throw be;
        } catch (Exception e) {
            throw new BusinessException("Invalid webhook target URL.");
        }
    }

    public record CreateApiKeyRequest(@NotBlank @Size(max = 120) String name, List<String> scopes, Integer expiresInDays) {}
    public record ApiKeyDto(UUID id, String name, String keyPrefix, List<String> scopes, Instant expiresAt, Instant lastUsedAt, Instant revokedAt, Instant createdAt) {
        static ApiKeyDto from(WorkspaceApiKey k) {
            return new ApiKeyDto(k.getId(), k.getName(), k.getKeyPrefix(), k.getScopes(), k.getExpiresAt(), k.getLastUsedAt(), k.getRevokedAt(), k.getCreatedAt());
        }
    }
    public record CreatedApiKeyDto(ApiKeyDto apiKey, String rawKey) {}

    public record CreateWebhookRequest(@NotBlank @Size(max = 120) String name, @NotBlank @Size(max = 500) String targetUrl, List<String> events) {}
    public record WebhookDto(UUID id, String name, String targetUrl, List<String> events, boolean active, Instant createdAt) {
        static WebhookDto from(WebhookEndpoint e) {
            return new WebhookDto(e.getId(), e.getName(), e.getTargetUrl(), e.getSubscribedEvents(), e.isActive(), e.getCreatedAt());
        }
    }
    public record CreatedWebhookDto(WebhookDto webhook, String signingSecret) {}
    public record RiskAssessmentResult(UUID contractId, int riskScore, String riskLevel, List<String> riskFactors) {}
    public record SuggestedObligationDto(String suggestedTitle, String obligationType, String sourceClause, LocalDate suggestedDueDate) {}
}
