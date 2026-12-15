package com.signatory.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

@ConfigurationProperties(prefix = "app")
public record AppProperties(
        Security security,
        String frontendBaseUrl,
        Storage storage,
        Mail mail,
        Renewal renewal,
        Demo demo
) {
    public record Security(
            String jwtSecret,
            int accessTokenTtlMinutes,
            int refreshTokenTtlDays,
            int verificationTokenTtlHours,
            int maxFailedLoginAttempts,
            int lockoutMinutes,
            List<String> corsAllowedOrigins
    ) {}

    public record Storage(
            String rootDir,
            long maxFileSizeBytes
    ) {}

    public record Mail(
            boolean enabled,
            String from
    ) {}

    public record Renewal(
            String reminderCron
    ) {}

    public record Demo(
            boolean seedEnabled
    ) {}
}
