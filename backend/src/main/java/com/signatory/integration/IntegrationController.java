package com.signatory.integration;

import com.signatory.common.ApiResponse;
import com.signatory.common.ResourceNotFoundException;
import com.signatory.config.AppProperties;
import com.signatory.contract.Contract;
import com.signatory.contract.ContractRepository;
import com.signatory.contract.ContractVersion;
import com.signatory.contract.ContractVersionRepository;
import com.signatory.security.SecurityUtils;
import com.signatory.storage.FileStorageService;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/integrations")
public class IntegrationController {

    private final AppProperties properties;
    private final FileStorageService storageService;
    private final ContractIntelligenceProvider aiProvider;
    private final AutomationWebhookService webhookService;
    private final ContractRepository contractRepository;
    private final ContractVersionRepository versionRepository;

    public IntegrationController(
            AppProperties properties,
            FileStorageService storageService,
            ContractIntelligenceProvider aiProvider,
            AutomationWebhookService webhookService,
            ContractRepository contractRepository,
            ContractVersionRepository versionRepository
    ) {
        this.properties = properties;
        this.storageService = storageService;
        this.aiProvider = aiProvider;
        this.webhookService = webhookService;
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
}
