package com.signatory.common;

import com.signatory.config.AppProperties;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.Map;

/**
 * Zero-DB lightweight liveness & public client-feature endpoint.
 */
@RestController
@RequestMapping("/api/v1/health")
public class HealthController {

    private final AppProperties properties;

    public HealthController(AppProperties properties) {
        this.properties = properties;
    }

    @GetMapping
    public Map<String, Object> health() {
        return Map.of(
                "status", "UP",
                "service", "signatory-backend",
                "demoEnabled", properties.demo().seedEnabled(),
                "aiEnabled", properties.ai().enabled(),
                "timestamp", Instant.now().toString()
        );
    }
}
