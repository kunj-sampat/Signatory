package com.signatory.integration;

import com.signatory.common.ApiResponse;
import com.signatory.common.PageResponse;
import com.signatory.common.ResourceNotFoundException;
import com.signatory.config.AppProperties;
import com.signatory.contract.Contract;
import com.signatory.contract.ContractRepository;
import com.signatory.contract.ContractVersion;
import com.signatory.contract.ContractVersionRepository;
import com.signatory.security.SecurityUtils;
import com.signatory.storage.FileStorageService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/integrations")
public class IntegrationController {

    private final AppProperties properties;
    private final FileStorageService storageService;
    private final ContractIntelligenceProvider aiProvider;
    private final AutomationWebhookService webhookService;
    private final IntegrationManagementService managementService;
    private final ContractRepository contractRepository;
    private final ContractVersionRepository versionRepository;

    public IntegrationController(
            AppProperties properties,
            FileStorageService storageService,
            ContractIntelligenceProvider aiProvider,
            AutomationWebhookService webhookService,
            IntegrationManagementService managementService,
            ContractRepository contractRepository,
            ContractVersionRepository versionRepository
    ) {
        this.properties = properties;
        this.storageService = storageService;
        this.aiProvider = aiProvider;
        this.webhookService = webhookService;
        this.managementService = managementService;
        this.contractRepository = contractRepository;
        this.versionRepository = versionRepository;
    }

    @GetMapping("/status")
    public ApiResponse<Map<String, Object>> status() {
        SecurityUtils.requireAnyRole("ADMIN", "LEGAL_MANAGER");
        return ApiResponse.ok(Map.of(
                "storageProvider", storageService.activeProviderName(),
                "mailEnabled", properties.mail().enabled(),
                "aiEnabled", aiProvider.isEnabled(),
                "aiProvider", aiProvider.providerName(),
                "ollamaModel", properties.ai().ollamaModel(),
                "n8nEnabled", webhookService.isEnabled()
        ));
    }

    @PostMapping("/contracts/{contractId}/analyze")
    public ApiResponse<ContractIntelligenceProvider.ContractAnalysisResult> analyzeContract(@PathVariable UUID contractId) {
        SecurityUtils.requireAnyRole("ADMIN", "LEGAL_MANAGER", "APPROVER");
        UUID companyId = SecurityUtils.currentCompanyId();
        Contract c = contractRepository.findByIdAndCompanyId(contractId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Contract not found."));

        String extracted = c.getSummary() != null ? c.getSummary() : "";
        if (c.getCurrentVersionId() != null) {
            extracted = versionRepository.findByIdAndCompanyId(c.getCurrentVersionId(), companyId)
                    .map(ContractVersion::getExtractedText)
                    .orElse(extracted);
        }
        return ApiResponse.ok(aiProvider.analyze(c.getTitle(), c.getContractType(), extracted));
    }

    @PostMapping("/contracts/{contractId}/risk")
    public ApiResponse<IntegrationManagementService.RiskAssessmentResult> assessRisk(@PathVariable UUID contractId) {
        return ApiResponse.ok(managementService.assessContractRisk(contractId));
    }

    @GetMapping("/contracts/{contractId}/extract-obligations")
    public ApiResponse<List<IntegrationManagementService.SuggestedObligationDto>> extractObligations(@PathVariable UUID contractId) {
        return ApiResponse.ok(managementService.extractObligationCandidates(contractId));
    }

    @GetMapping("/api-keys")
    public ApiResponse<List<IntegrationManagementService.ApiKeyDto>> listApiKeys() {
        return ApiResponse.ok(managementService.listApiKeys());
    }

    @PostMapping("/api-keys")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<IntegrationManagementService.CreatedApiKeyDto> createApiKey(
            @Valid @RequestBody IntegrationManagementService.CreateApiKeyRequest request
    ) {
        return ApiResponse.ok("API key generated. Store the raw key safely now.", managementService.createApiKey(request));
    }

    @DeleteMapping("/api-keys/{id}")
    public ApiResponse<Void> revokeApiKey(@PathVariable UUID id) {
        managementService.revokeApiKey(id);
        return ApiResponse.message("API key revoked.");
    }

    @GetMapping("/webhooks")
    public ApiResponse<List<IntegrationManagementService.WebhookDto>> listWebhooks() {
        return ApiResponse.ok(managementService.listWebhooks());
    }

    @PostMapping("/webhooks")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<IntegrationManagementService.CreatedWebhookDto> createWebhook(
            @Valid @RequestBody IntegrationManagementService.CreateWebhookRequest request
    ) {
        return ApiResponse.ok("Webhook endpoint created.", managementService.createWebhook(request));
    }

    @DeleteMapping("/webhooks/{id}")
    public ApiResponse<Void> deleteWebhook(@PathVariable UUID id) {
        managementService.deleteWebhook(id);
        return ApiResponse.message("Webhook deleted.");
    }

    @GetMapping("/webhooks/deliveries")
    public ApiResponse<PageResponse<WebhookDelivery>> listDeliveries(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        return ApiResponse.ok(managementService.listWebhookDeliveries(page, size));
    }
}
