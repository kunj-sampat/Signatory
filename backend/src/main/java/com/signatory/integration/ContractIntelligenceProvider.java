package com.signatory.integration;

import java.util.List;

public interface ContractIntelligenceProvider {
    boolean isEnabled();
    String providerName();
    ContractAnalysisResult analyze(String contractTitle, String contractType, String extractedText);

    record ContractAnalysisResult(
            boolean executed,
            String provider,
            String model,
            String summary,
            List<String> keyRisks,
            List<String> recommendedChecks,
            String message
    ) {}
}
