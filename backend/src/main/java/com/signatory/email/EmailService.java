package com.signatory.email;

import com.signatory.config.AppProperties;
import jakarta.mail.internet.MimeMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;

/**
 * Sends exactly the three required email categories using a single configured sender account:
 * 1. Registration email verification
 * 2. Contract renewal and expiry reminders
 * 3. Contract approval notifications
 */
@Service
public class EmailService {

    private static final Logger log = LoggerFactory.getLogger(EmailService.class);

    private final JavaMailSender mailSender;
    private final AppProperties properties;

    public EmailService(JavaMailSender mailSender, AppProperties properties) {
        this.mailSender = mailSender;
        this.properties = properties;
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

        if (!properties.mail().enabled()) {
            log.info("[MAIL-DISABLED] Registration verification for {} -> {}", toEmail, verifyUrl);
            return;
        }
        sendHtml(toEmail, subject, wrapTemplate("Verify your email", body));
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

        if (!properties.mail().enabled()) {
            log.info("[MAIL-DISABLED] Renewal/expiry reminder to {} for {} ({} days)", toEmail, contractNumber, daysRemaining);
            return;
        }
        sendHtml(toEmail, subject, wrapTemplate(reminderType + " reminder", body));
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

        if (!properties.mail().enabled()) {
            log.info("[MAIL-DISABLED] Approval notification to {} for {}: {}", toEmail, contractNumber, eventTitle);
            return;
        }
        sendHtml(toEmail, subject, wrapTemplate("Contract approval update", body));
    }

    private void sendHtml(String to, String subject, String htmlContent) {
        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, StandardCharsets.UTF_8.name());
            helper.setFrom(properties.mail().from());
            helper.setTo(to);
            helper.setSubject(subject);
            helper.setText(htmlContent, true);
            mailSender.send(message);
        } catch (Exception ex) {
            log.error("Failed to send email '{}' to {}: {}", subject, to, ex.getMessage());
        }
    }

    private String wrapTemplate(String heading, String innerHtml) {
        return """
                <div style="background:#f7f7f5;padding:32px 16px;font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,sans-serif;color:#171717;">
                  <div style="max-width:560px;margin:0 auto;background:#ffffff;border:1px solid #e5e5e2;border-radius:10px;padding:28px;">
                    <div style="font-size:13px;font-weight:600;color:#525252;margin-bottom:16px;">SIGNATORY &middot; %s</div>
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
