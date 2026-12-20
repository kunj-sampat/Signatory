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
        Demo demo,
        Ai ai,
        Automation automation
) {
    public record Security(
            String jwtSecret,
            String dataEncryptionKey,
            int accessTokenTtlMinutes,
            int refreshTokenTtlDays,
            int verificationTokenTtlHours,
            int passwordResetTtlMinutes,
            int invitationTtlDays,
            int maxFailedLoginAttempts,
            int lockoutMinutes,
            boolean impersonationEnabled,
            int impersonationTtlMinutes,
            List<String> corsAllowedOrigins
    ) {}

    public record Storage(
            String provider,
            String rootDir,
            long maxFileSizeBytes,
            String s3Endpoint,
            String s3Bucket,
            String s3Region,
            String s3AccessKey,
            String s3SecretKey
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

    public record Ai(
            boolean enabled,
            String ollamaBaseUrl,
            String ollamaModel
    ) {}

    public record Automation(
            boolean enabled,
            String n8nWebhookUrl,
            String n8nWebhookSecret
    ) {}
}
