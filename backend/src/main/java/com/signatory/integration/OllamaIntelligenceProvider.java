package com.signatory.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.signatory.config.AppProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * Ollama integration point for Phase 2 contract analysis.
 * Disabled by default (app.ai.enabled=false) so Phase 1 flows run without external AI dependencies.
 */
@Service
public class OllamaIntelligenceProvider implements ContractIntelligenceProvider {

    private static final Logger log = LoggerFactory.getLogger(OllamaIntelligenceProvider.class);

    private final AppProperties properties;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    public OllamaIntelligenceProvider(AppProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    }

    @Override
    public boolean isEnabled() {
        return properties.ai().enabled()
                && properties.ai().ollamaBaseUrl() != null
                && !properties.ai().ollamaBaseUrl().isBlank();
    }

    @Override
    public String providerName() {
        return "ollama";
    }

    @Override
    public ContractAnalysisResult analyze(String contractTitle, String contractType, String extractedText) {
        if (!isEnabled()) {
            return new ContractAnalysisResult(
                    false,
                    providerName(),
                    properties.ai().ollamaModel(),
                    null,
                    List.of(),
                    List.of(),
                    "AI intelligence is disabled. Set AI_ENABLED=true and OLLAMA_BASE_URL to activate Ollama analysis."
            );
        }

        String snippet = extractedText != null && extractedText.length() > 6000
                ? extractedText.substring(0, 6000)
                : (extractedText != null ? extractedText : "");

        String prompt = """
                Analyze this %s contract titled "%s". Return concise bullet points for:
                1) Executive summary (2 sentences)
                2) Key commercial/legal risks
                3) Recommended review checks

                Contract excerpt:
                %s
                """.formatted(contractType, contractTitle, snippet);

        try {
            String baseUrl = properties.ai().ollamaBaseUrl().replaceAll("/+$", "");
            String payload = objectMapper.writeValueAsString(Map.of(
                    "model", properties.ai().ollamaModel(),
                    "prompt", prompt,
                    "stream", false
            ));

            HttpRequest req = HttpRequest.newBuilder(URI.create(baseUrl + "/api/generate"))
                    .timeout(Duration.ofSeconds(45))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(payload))
                    .build();

            HttpResponse<String> res = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() < 200 || res.statusCode() >= 300) {
                return new ContractAnalysisResult(false, providerName(), properties.ai().ollamaModel(),
                        null, List.of(), List.of(), "Ollama returned HTTP " + res.statusCode());
            }

            JsonNode root = objectMapper.readTree(res.body());
            String responseText = root.path("response").asText("").trim();
            return new ContractAnalysisResult(
                    true,
                    providerName(),
                    properties.ai().ollamaModel(),
                    responseText,
                    List.of(),
                    List.of(),
                    "Analysis completed via Ollama."
            );
        } catch (Exception ex) {
            log.warn("Ollama analysis failed: {}", ex.getMessage());
            return new ContractAnalysisResult(
                    false,
                    providerName(),
                    properties.ai().ollamaModel(),
                    null,
                    List.of(),
                    List.of(),
                    "Could not reach Ollama at " + properties.ai().ollamaBaseUrl() + ": " + ex.getMessage()
            );
        }
    }
}
