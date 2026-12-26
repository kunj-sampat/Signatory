package com.signatory.email;

import com.signatory.config.AppProperties;
import jakarta.mail.internet.MimeMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.time.LocalDate;

/**
 * Handles all workspace emails using a single configured sender account.
 * Falls back gracefully to console + storage/mail-outbox.log when MAIL_ENABLED=false
 * or SMTP credentials are not configured yet.
 */
@Service
public class EmailService {

    private static final Logger log = LoggerFactory.getLogger(EmailService.class);

    private final JavaMailSender mailSender;
    private final AppProperties properties;
    private final Path outboxLogPath;

    public EmailService(JavaMailSender mailSender, AppProperties properties) {
        this.mailSender = mailSender;
        this.properties = properties;
        this.outboxLogPath = Paths.get(properties.storage().rootDir(), "mail-outbox.log").toAbsolutePath().normalize();
    }

    @Async("emailTaskExecutor")
    public void sendRegistrationVerificationWithOtp(String toEmail, String fullName, String companyName, String rawToken, String rawOtp, int otpTtlMinutes) {
        String verifyUrl = properties.frontendBaseUrl() + "/verify-email.html?token=" + rawToken;
        String subject = "Verify your Signatory account (Code: " + rawOtp + ")";
        String body = """
                <p>Hello %s,</p>
                <p>Welcome to <strong>Signatory</strong> (%s workspace). Enter the 6-digit verification code below or click the verification button to activate your account:</p>
                <div style="margin:20px 0;padding:16px;background:#f5f5f3;border:1px solid #e2e2df;border-radius:8px;text-align:center;">
                  <span style="font-family:ui-monospace,monospace;font-size:28px;font-weight:700;letter-spacing:6px;color:#171717;">%s</span>
                  <div style="font-size:12px;color:#666;margin-top:6px;">Code expires in %d minutes</div>
                </div>
                <p style="margin:20px 0;">
                  <a href="%s" style="background:#171717;color:#ffffff;padding:11px 20px;border-radius:6px;text-decoration:none;font-weight:600;">Verify email address</a>
                </p>
                """.formatted(escape(fullName), escape(companyName), escape(rawOtp), otpTtlMinutes, verifyUrl);

        deliver(toEmail, subject, wrapTemplate("Verify your email", body), verifyUrl + " | OTP=" + rawOtp);
    }

    @Async("emailTaskExecutor")
    public void sendOtpEmail(String toEmail, String fullName, String rawOtp, String purposeLabel, int otpTtlMinutes) {
        String subject = "Your Signatory security code: " + rawOtp;
        String body = """
                <p>Hello %s,</p>
                <p>Use the single-use verification code below for <strong>%s</strong>:</p>
                <div style="margin:20px 0;padding:16px;background:#f5f5f3;border:1px solid #e2e2df;border-radius:8px;text-align:center;">
                  <span style="font-family:ui-monospace,monospace;font-size:28px;font-weight:700;letter-spacing:6px;color:#171717;">%s</span>
                  <div style="font-size:12px;color:#666;margin-top:6px;">Valid for %d minutes. Never share this code with anyone.</div>
                </div>
                """.formatted(escape(fullName), escape(purposeLabel), escape(rawOtp), otpTtlMinutes);

        deliver(toEmail, subject, wrapTemplate("Two-Factor Verification", body), "OTP=" + rawOtp);
    }

    @Async("emailTaskExecutor")
    public void sendRegistrationVerification(String toEmail, String fullName, String companyName, String rawToken) {
        String verifyUrl = properties.frontendBaseUrl() + "/verify-email.html?token=" + rawToken;
        String subject = "Verify your Signatory account";
        String body = """
                <p>Hello %s,</p>
                <p>Welcome to <strong>Signatory</strong> (%s workspace). Please verify your email address to activate your account.</p>
                <p style="margin:24px 0;">
                  <a href="%s" style="background:#171717;color:#ffffff;padding:11px 20px;border-radius:6px;text-decoration:none;font-weight:600;">Verify email address</a>
                </p>
                <p style="color:#666;font-size:13px;">This link expires in %d hours. If you did not create this account, you can ignore this message.</p>
                """.formatted(escape(fullName), escape(companyName), verifyUrl, properties.security().verificationTokenTtlHours());

        deliver(toEmail, subject, wrapTemplate("Verify your email", body), verifyUrl);
    }

    @Async("emailTaskExecutor")
    public void sendPasswordReset(String toEmail, String fullName, String rawToken) {
        String resetUrl = properties.frontendBaseUrl() + "/#reset-password?token=" + rawToken;
        String subject = "Reset your Signatory password";
        String body = """
                <p>Hello %s,</p>
                <p>We received a request to reset your Signatory account password. Click below to choose a new password:</p>
                <p style="margin:24px 0;">
                  <a href="%s" style="background:#171717;color:#ffffff;padding:11px 20px;border-radius:6px;text-decoration:none;font-weight:600;">Reset password</a>
                </p>
                <p style="color:#666;font-size:13px;">This link expires in %d minutes. If you did not request a password reset, you can safely ignore this email.</p>
                """.formatted(escape(fullName), resetUrl, properties.security().passwordResetTtlMinutes());

        deliver(toEmail, subject, wrapTemplate("Password reset", body), resetUrl);
    }

    @Async("emailTaskExecutor")
    public void sendTeamInvitation(String toEmail, String fullName, String companyName, String role, String inviterName, String rawToken) {
        String inviteUrl = properties.frontendBaseUrl() + "/#accept-invite?token=" + rawToken;
        String subject = String.format("You're invited to join %s on Signatory", companyName);
        String body = """
                <p>Hello %s,</p>
                <p><strong>%s</strong> invited you to join the <strong>%s</strong> workspace on Signatory as <strong>%s</strong>.</p>
                <p style="margin:24px 0;">
                  <a href="%s" style="background:#171717;color:#ffffff;padding:11px 20px;border-radius:6px;text-decoration:none;font-weight:600;">Accept invitation</a>
                </p>
                <p style="color:#666;font-size:13px;">This invitation expires in %d days.</p>
                """.formatted(escape(fullName), escape(inviterName), escape(companyName), escape(role.replace("_", " ")), inviteUrl, properties.security().invitationTtlDays());

        deliver(toEmail, subject, wrapTemplate("Workspace invitation", body), inviteUrl);
    }

    @Async("emailTaskExecutor")
    public void sendSignatureRequest(String toEmail, String signerName, String requesterName, String contractNumber, String contractTitle, String rawToken) {
        String signUrl = properties.frontendBaseUrl() + "/#sign?token=" + rawToken;
        String subject = String.format("Signature requested: %s (%s)", contractTitle, contractNumber);
        String body = """
                <p>Hello %s,</p>
                <p><strong>%s</strong> requested your electronic signature on the following agreement:</p>
                <table style="width:100%%;border-collapse:collapse;margin:16px 0;font-size:14px;">
                  <tr><td style="padding:8px;border-bottom:1px solid #e5e5e2;color:#666;">Contract</td><td style="padding:8px;border-bottom:1px solid #e5e5e2;font-weight:600;">%s (%s)</td></tr>
                </table>
                <p style="margin:24px 0;">
                  <a href="%s" style="background:#171717;color:#ffffff;padding:11px 20px;border-radius:6px;text-decoration:none;font-weight:600;">Review &amp; sign document</a>
                </p>
                """.formatted(escape(signerName), escape(requesterName), escape(contractTitle), escape(contractNumber), signUrl);

        deliver(toEmail, subject, wrapTemplate("Signature request", body), signUrl);
    }

    @Async("emailTaskExecutor")
    public void sendRenewalOrExpiryReminder(
            String toEmail,
            String recipientName,
            String contractNumber,
            String contractTitle,
            String counterpartyName,
            LocalDate targetDate,
            int daysRemaining,
            String reminderType
    ) {
        String subject = String.format("[%s] %s (%s) — %d days remaining",
                reminderType, contractTitle, contractNumber, Math.max(0, daysRemaining));
        String contractUrl = properties.frontendBaseUrl() + "/#renewals";
        String body = """
                <p>Hello %s,</p>
                <p>This is a scheduled <strong>%s</strong> reminder for the following agreement:</p>
                <table style="width:100%%;border-collapse:collapse;margin:16px 0;font-size:14px;">
                  <tr><td style="padding:8px;border-bottom:1px solid #e5e5e2;color:#666;">Contract</td><td style="padding:8px;border-bottom:1px solid #e5e5e2;font-weight:600;">%s (%s)</td></tr>
                  <tr><td style="padding:8px;border-bottom:1px solid #e5e5e2;color:#666;">Counterparty</td><td style="padding:8px;border-bottom:1px solid #e5e5e2;">%s</td></tr>
                  <tr><td style="padding:8px;border-bottom:1px solid #e5e5e2;color:#666;">Target Date</td><td style="padding:8px;border-bottom:1px solid #e5e5e2;">%s (%d days)</td></tr>
                </table>
                <p style="margin:20px 0;">
                  <a href="%s" style="background:#171717;color:#ffffff;padding:10px 18px;border-radius:6px;text-decoration:none;font-weight:600;">Open Renewals in Signatory</a>
                </p>
                """.formatted(
                escape(recipientName),
                escape(reminderType),
                escape(contractTitle),
                escape(contractNumber),
                escape(counterpartyName != null ? counterpartyName : "—"),
                targetDate,
                daysRemaining,
                contractUrl
        );

        deliver(toEmail, subject, wrapTemplate(reminderType + " reminder", body), contractUrl);
    }

    @Async("emailTaskExecutor")
    public void sendApprovalNotification(
            String toEmail,
            String recipientName,
            String contractNumber,
            String contractTitle,
            String eventTitle,
            String detailMessage
    ) {
        String subject = String.format("Approval update: %s (%s)", contractTitle, contractNumber);
        String approvalsUrl = properties.frontendBaseUrl() + "/#approvals";
        String body = """
                <p>Hello %s,</p>
                <p><strong>%s</strong></p>
                <p>%s</p>
                <table style="width:100%%;border-collapse:collapse;margin:16px 0;font-size:14px;">
                  <tr><td style="padding:8px;border-bottom:1px solid #e5e5e2;color:#666;">Contract</td><td style="padding:8px;border-bottom:1px solid #e5e5e2;font-weight:600;">%s (%s)</td></tr>
                </table>
                <p style="margin:20px 0;">
                  <a href="%s" style="background:#171717;color:#ffffff;padding:10px 18px;border-radius:6px;text-decoration:none;font-weight:600;">Review in Signatory</a>
                </p>
                """.formatted(
                escape(recipientName),
                escape(eventTitle),
                escape(detailMessage),
                escape(contractTitle),
                escape(contractNumber),
                approvalsUrl
        );

        deliver(toEmail, subject, wrapTemplate("Contract approval update", body), approvalsUrl);
    }

    private void deliver(String toEmail, String subject, String htmlContent, String actionUrl) {
        if (!properties.mail().enabled()) {
            logLocalFallback(toEmail, subject, actionUrl);
            return;
        }
        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, StandardCharsets.UTF_8.name());
            helper.setFrom(properties.mail().from());
            helper.setTo(toEmail);
            helper.setSubject(subject);
            helper.setText(htmlContent, true);
            mailSender.send(message);
        } catch (Exception ex) {
            log.warn("SMTP send failed for '{}' to {} ({}); logging to local outbox.", subject, toEmail, ex.getMessage());
            logLocalFallback(toEmail, subject, actionUrl);
        }
    }

    private void logLocalFallback(String toEmail, String subject, String actionUrl) {
        String line = String.format("[%s] TO=%s | SUBJECT=%s | LINK=%s%n",
                Instant.now(), toEmail, subject, actionUrl != null ? actionUrl : "-");
        log.info("[MAIL-FALLBACK] TO={} | SUBJECT={} | LINK={}", toEmail, subject, actionUrl);
        try {
            Files.createDirectories(outboxLogPath.getParent());
            Files.writeString(outboxLogPath, line, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException ignored) {}
    }

    private String wrapTemplate(String heading, String innerHtml) {
        return """
                <div style="background:#f3f3f1;padding:32px 16px;font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,sans-serif;color:#171717;">
                  <div style="max-width:560px;margin:0 auto;background:#ffffff;border:1px solid #e2e2df;border-radius:12px;padding:28px;">
                    <table style="width:100%%;border-collapse:collapse;margin-bottom:18px;">
                      <tr>
                        <td style="width:34px;vertical-align:middle;">
                          <div style="width:28px;height:28px;border-radius:7px;background:#171717;color:#ffffff;font-weight:700;font-size:15px;line-height:28px;text-align:center;">S</div>
                        </td>
                        <td style="vertical-align:middle;">
                          <span style="font-size:16px;font-weight:700;letter-spacing:-0.02em;color:#171717;">Signatory</span>
                          <span style="font-size:12px;color:#737373;margin-left:8px;">&middot; %s</span>
                        </td>
                      </tr>
                    </table>
                    <div style="font-size:15px;line-height:1.6;">%s</div>
                    <hr style="border:none;border-top:1px solid #ecece9;margin:24px 0 16px;"/>
                    <div style="font-size:12px;color:#737373;">Every agreement. Every obligation. Always in control.</div>
                  </div>
                </div>
                """.formatted(escape(heading), innerHtml);
    }

    private String escape(String text) {
        if (text == null) return "";
        return text.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;");
    }
}
