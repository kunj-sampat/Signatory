package com.signatory.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.signatory.config.AppProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Outbound webhook dispatcher for n8n workflow automation.
 * Emits signed JSON events for contract.created, contract.approved, contract.expiring, and contract.signed
 * when N8N_ENABLED=true and N8N_WEBHOOK_URL is configured.
 */
@Service
public class AutomationWebhookService {

    private static final Logger log = LoggerFactory.getLogger(AutomationWebhookService.class);

    private final AppProperties properties;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    public AutomationWebhookService(AppProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    }

    public boolean isEnabled() {
        return properties.automation().enabled()
                && properties.automation().n8nWebhookUrl() != null
                && !properties.automation().n8nWebhookUrl().isBlank();
    }

    @Async("emailTaskExecutor")
    public void emitEvent(UUID companyId, String eventType, Map<String, Object> payload) {
        if (!isEnabled()) {
            return;
        }
        try {
            Map<String, Object> envelope = new LinkedHashMap<>();
            envelope.put("event", eventType);
            envelope.put("companyId", companyId.toString());
            envelope.put("timestamp", Instant.now().toString());
            envelope.put("data", payload);

            String json = objectMapper.writeValueAsString(envelope);
            HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(properties.automation().n8nWebhookUrl().trim()))
                    .timeout(Duration.ofSeconds(10))
                    .header("Content-Type", "application/json")
                    .header("X-Signatory-Event", eventType)
                    .POST(HttpRequest.BodyPublishers.ofString(json));

            String secret = properties.automation().n8nWebhookSecret();
            if (secret != null && !secret.isBlank()) {
                Mac mac = Mac.getInstance("HmacSHA256");
                mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
                String sig = HexFormat.of().formatHex(mac.doFinal(json.getBytes(StandardCharsets.UTF_8)));
                builder.header("X-Signatory-Signature", "sha256=" + sig);
            }

            HttpResponse<Void> res = httpClient.send(builder.build(), HttpResponse.BodyHandlers.discarding());
            if (res.statusCode() >= 400) {
                log.warn("n8n webhook '{}' returned HTTP {}", eventType, res.statusCode());
            }
        } catch (Exception ex) {
            log.warn("Failed dispatching n8n webhook '{}': {}", eventType, ex.getMessage());
        }
    }
}
