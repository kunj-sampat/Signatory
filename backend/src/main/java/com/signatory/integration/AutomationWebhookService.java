package com.signatory.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.signatory.config.AppProperties;
import com.signatory.security.FieldCryptoService;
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
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Outbound webhook dispatcher for both global n8n automation webhooks and tenant-configured webhook endpoints.
 */
@Service
public class AutomationWebhookService {

    private static final Logger log = LoggerFactory.getLogger(AutomationWebhookService.class);

    private final AppProperties properties;
    private final ObjectMapper objectMapper;
    private final WebhookEndpointRepository endpointRepository;
    private final WebhookDeliveryRepository deliveryRepository;
    private final FieldCryptoService cryptoService;
    private final HttpClient httpClient;

    public AutomationWebhookService(
            AppProperties properties,
            ObjectMapper objectMapper,
            WebhookEndpointRepository endpointRepository,
            WebhookDeliveryRepository deliveryRepository,
            FieldCryptoService cryptoService
    ) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.endpointRepository = endpointRepository;
        this.deliveryRepository = deliveryRepository;
        this.cryptoService = cryptoService;
        this.httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    }

    public boolean isEnabled() {
        return properties.automation().enabled()
                && properties.automation().n8nWebhookUrl() != null
                && !properties.automation().n8nWebhookUrl().isBlank();
    }

    @Async("webhookTaskExecutor")
    public void emitEvent(UUID companyId, String eventType, Map<String, Object> payload) {
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("event", eventType);
        envelope.put("companyId", companyId.toString());
        envelope.put("timestamp", Instant.now().toString());
        envelope.put("data", payload);

        if (isEnabled()) {
            dispatchSingle(
                    properties.automation().n8nWebhookUrl().trim(),
                    properties.automation().n8nWebhookSecret(),
                    eventType,
                    envelope
            );
        }

        List<WebhookEndpoint> tenantHooks = endpointRepository.findByCompanyIdAndActiveTrue(companyId);
        for (WebhookEndpoint endpoint : tenantHooks) {
            List<String> subscribed = endpoint.getSubscribedEvents();
            if (subscribed != null && !subscribed.isEmpty() && !subscribed.contains(eventType) && !subscribed.contains("*")) {
                continue;
            }
            String secret = cryptoService.decrypt(endpoint.getSigningSecretEnc());
            DispatchOutcome outcome = dispatchSingle(endpoint.getTargetUrl(), secret, eventType, envelope);

            WebhookDelivery delivery = new WebhookDelivery();
            delivery.setCompanyId(companyId);
            delivery.setEndpointId(endpoint.getId());
            delivery.setEventType(eventType);
            delivery.setPayload(envelope);
            delivery.setHttpStatus(outcome.httpStatus());
            delivery.setSuccess(outcome.success());
            delivery.setResponseExcerpt(outcome.excerpt());
            deliveryRepository.save(delivery);
        }
    }

    private DispatchOutcome dispatchSingle(String targetUrl, String secret, String eventType, Map<String, Object> envelope) {
        try {
            String json = objectMapper.writeValueAsString(envelope);
            HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(targetUrl))
                    .timeout(Duration.ofSeconds(10))
                    .header("Content-Type", "application/json")
                    .header("X-Signatory-Event", eventType)
                    .POST(HttpRequest.BodyPublishers.ofString(json));

            if (secret != null && !secret.isBlank()) {
                Mac mac = Mac.getInstance("HmacSHA256");
                mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
                String sig = HexFormat.of().formatHex(mac.doFinal(json.getBytes(StandardCharsets.UTF_8)));
                builder.header("X-Signatory-Signature", "sha256=" + sig);
            }

            HttpResponse<String> res = httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString());
            boolean ok = res.statusCode() >= 200 && res.statusCode() < 300;
            String excerpt = res.body() != null && res.body().length() > 450
                    ? res.body().substring(0, 450)
                    : res.body();
            if (!ok) {
                log.warn("Webhook '{}' -> {} returned HTTP {}", eventType, targetUrl, res.statusCode());
            }
            return new DispatchOutcome(res.statusCode(), ok, excerpt);
        } catch (Exception ex) {
            log.warn("Failed dispatching webhook '{}' to {}: {}", eventType, targetUrl, ex.getMessage());
            String msg = ex.getMessage() != null && ex.getMessage().length() > 450
                    ? ex.getMessage().substring(0, 450)
                    : ex.getMessage();
            return new DispatchOutcome(null, false, msg);
        }
    }

    private record DispatchOutcome(Integer httpStatus, boolean success, String excerpt) {}
}
