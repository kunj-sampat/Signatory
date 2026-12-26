package com.signatory;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.signatory.workspace.UserAccount;
import com.signatory.workspace.UserAccountRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class Round4NextFeaturesTest {

    private static final AtomicInteger IP_SEQ = new AtomicInteger(10);

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserAccountRepository userRepository;

    private String nextIp() {
        int n = IP_SEQ.incrementAndGet();
        return "10.40." + (n / 250 + 1) + "." + (n % 250 + 1);
    }

    private record TenantUser(String token, UUID userId, UUID companyId, String email) {}

    private TenantUser registerWorkspace(String prefix) throws Exception {
        String suf = UUID.randomUUID().toString().substring(0, 8);
        String email = prefix + "." + suf + "@round4-test.com";
        String ip = nextIp();

        mockMvc.perform(post("/api/v1/auth/register")
                        .header("X-Forwarded-For", ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "companyName", "Round4 " + prefix + " " + suf,
                                "currency", "USD",
                                "fullName", "Admin " + prefix,
                                "email", email,
                                "password", "RoundFour!123"
                        ))))
                .andExpect(status().isCreated());

        UserAccount u = userRepository.findByEmailIgnoreCase(email).orElseThrow();
        u.setEmailVerified(true);
        u.setEmailVerifiedAt(Instant.now());
        u.setStatus("ACTIVE");
        userRepository.save(u);

        JsonNode data = complete2faLogin(email, "RoundFour!123", ip);
        return new TenantUser(
                data.get("accessToken").asText(),
                UUID.fromString(data.get("user").get("id").asText()),
                UUID.fromString(data.get("company").get("id").asText()),
                email.toLowerCase()
        );
    }

    private TenantUser createMember(TenantUser admin, String role) throws Exception {
        String email = role.toLowerCase() + "." + UUID.randomUUID().toString().substring(0, 6) + "@round4-test.com";
        mockMvc.perform(post("/api/v1/workspace/users")
                        .header("Authorization", "Bearer " + admin.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", email,
                                "fullName", role + " Member",
                                "role", role,
                                "temporaryPassword", "MemberPass!123"
                        ))))
                .andExpect(status().isOk());

        JsonNode data = complete2faLogin(email, "MemberPass!123", nextIp());
        return new TenantUser(
                data.get("accessToken").asText(),
                UUID.fromString(data.get("user").get("id").asText()),
                admin.companyId(),
                email
        );
    }

    private JsonNode complete2faLogin(String email, String password, String ip) throws Exception {
        MvcResult login = mockMvc.perform(post("/api/v1/auth/login")
                        .header("X-Forwarded-For", ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", email, "password", password))))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode s1 = objectMapper.readTree(login.getResponse().getContentAsString()).get("data");
        MvcResult v = mockMvc.perform(post("/api/v1/auth/verify-otp")
                        .header("X-Forwarded-For", ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "pendingToken", s1.get("pendingToken").asText(),
                                "otp", s1.get("otpPreview").asText(),
                                "purpose", "LOGIN_2FA"
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(v.getResponse().getContentAsString()).get("data");
    }

    private UUID createSimpleContract(String token, String suffix, String renewalType, LocalDate expiryDate) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/contracts")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "contractNumber", "R4-" + suffix,
                                "title", "Round4 Agreement " + suffix,
                                "contractType", "MSA",
                                "status", "ACTIVE",
                                "contractValue", 50000,
                                "currency", "USD",
                                "renewalType", renewalType,
                                "expiryDate", expiryDate.toString(),
                                "renewalDate", expiryDate.toString()
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).get("data").get("id").asText());
    }

    @Test
    void approvalSlaTrackingEscalationAndTenantIsolation() throws Exception {
        TenantUser companyA = registerWorkspace("slaA");
        TenantUser companyB = registerWorkspace("slaB");
        TenantUser approverA = createMember(companyA, "APPROVER");
        TenantUser employeeA = createMember(companyA, "EMPLOYEE");
        UUID contractId = createSimpleContract(companyA.token(), UUID.randomUUID().toString().substring(0, 6), "MANUAL", LocalDate.now().plusDays(90));

        // Assign approver with dueDate in the past and 24h SLA -> immediate BREACHED status
        MvcResult assignRes = mockMvc.perform(post("/api/v1/approvals/contracts/" + contractId + "/assign")
                        .header("Authorization", "Bearer " + companyA.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "approverIds", List.of(approverA.userId()),
                                "dueDate", LocalDate.now().minusDays(1).toString(),
                                "slaHours", 24,
                                "note", "Urgent review"
                        ))))
                .andExpect(status().isOk())
                .andReturn();

        JsonNode assignedItem = objectMapper.readTree(assignRes.getResponse().getContentAsString()).get("data").get(0);
        assertThat(assignedItem.get("slaHours").asInt()).isEqualTo(24);
        assertThat(assignedItem.get("slaStatus").asText()).isEqualTo("BREACHED");

        // Employee cannot run workspace SLA sweep
        mockMvc.perform(post("/api/v1/approvals/run-sla-check")
                        .header("Authorization", "Bearer " + employeeA.token()))
                .andExpect(status().isForbidden());

        // Tenant B's admin sweep must NOT escalate Tenant A's breached approval
        MvcResult sweepB = mockMvc.perform(post("/api/v1/approvals/run-sla-check")
                        .header("Authorization", "Bearer " + companyB.token()))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(objectMapper.readTree(sweepB.getResponse().getContentAsString()).get("data").get("escalatedCount").asInt()).isZero();

        // Tenant A admin escalates idempotently
        MvcResult sweepA1 = mockMvc.perform(post("/api/v1/approvals/run-sla-check")
                        .header("Authorization", "Bearer " + companyA.token()))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(objectMapper.readTree(sweepA1.getResponse().getContentAsString()).get("data").get("escalatedCount").asInt()).isEqualTo(1);

        // Second sweep in Tenant A must NOT duplicate escalation
        MvcResult sweepA2 = mockMvc.perform(post("/api/v1/approvals/run-sla-check")
                        .header("Authorization", "Bearer " + companyA.token()))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(objectMapper.readTree(sweepA2.getResponse().getContentAsString()).get("data").get("escalatedCount").asInt()).isZero();

        // Queue now shows ESCALATED
        MvcResult queueRes = mockMvc.perform(get("/api/v1/approvals/contracts/" + contractId)
                        .header("Authorization", "Bearer " + companyA.token()))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode itemAfter = objectMapper.readTree(queueRes.getResponse().getContentAsString()).get("data").get("approvals").get(0);
        assertThat(itemAfter.get("slaStatus").asText()).isEqualTo("ESCALATED");
        assertThat(itemAfter.get("escalatedAt").asText()).isNotBlank();
    }

    @Test
    void obligationEvidenceUploadDownloadMagicByteAndIsolation() throws Exception {
        TenantUser companyA = registerWorkspace("evA");
        TenantUser companyB = registerWorkspace("evB");
        TenantUser viewerA = createMember(companyA, "VIEWER");
        UUID contractId = createSimpleContract(companyA.token(), UUID.randomUUID().toString().substring(0, 6), "MANUAL", LocalDate.now().plusDays(120));

        MvcResult obRes = mockMvc.perform(post("/api/v1/obligations")
                        .header("Authorization", "Bearer " + companyA.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "contractId", contractId,
                                "title", "Deliver ISO-27001 Certificate",
                                "obligationType", "COMPLIANCE",
                                "priority", "HIGH",
                                "assignedTo", companyA.userId(),
                                "dueDate", LocalDate.now().plusDays(7).toString()
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID obId = UUID.fromString(objectMapper.readTree(obRes.getResponse().getContentAsString()).get("data").get("id").asText());

        // Fake PDF without %PDF magic bytes rejected
        MockMultipartFile badPdf = new MockMultipartFile("file", "spoof.pdf", "application/pdf", "not-actually-pdf".getBytes(StandardCharsets.UTF_8));
        mockMvc.perform(multipart("/api/v1/obligations/" + obId + "/evidence")
                        .file(badPdf)
                        .header("Authorization", "Bearer " + companyA.token()))
                .andExpect(status().isBadRequest());

        // Viewer denied upload
        byte[] validPdf = "%PDF-1.4\n1 0 obj\n<<>>\nendobj\n%%EOF\n".getBytes(StandardCharsets.US_ASCII);
        MockMultipartFile goodPdf = new MockMultipartFile("file", "iso27001-proof.pdf", "application/pdf", validPdf);
        mockMvc.perform(multipart("/api/v1/obligations/" + obId + "/evidence")
                        .file(goodPdf)
                        .header("Authorization", "Bearer " + viewerA.token()))
                .andExpect(status().isForbidden());

        // Valid upload succeeds
        MvcResult upRes = mockMvc.perform(multipart("/api/v1/obligations/" + obId + "/evidence")
                        .file(goodPdf)
                        .header("Authorization", "Bearer " + companyA.token()))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(objectMapper.readTree(upRes.getResponse().getContentAsString()).get("data").get("evidenceFileName").asText())
                .isEqualTo("iso27001-proof.pdf");

        // Download verifies headers & bytes
        MvcResult dlRes = mockMvc.perform(get("/api/v1/obligations/" + obId + "/evidence/download")
                        .header("Authorization", "Bearer " + companyA.token()))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andReturn();
        assertThat(dlRes.getResponse().getContentAsByteArray()).isEqualTo(validPdf);

        // Tenant B cannot access Tenant A obligation evidence
        mockMvc.perform(get("/api/v1/obligations/" + obId + "/evidence/download")
                        .header("Authorization", "Bearer " + companyB.token()))
                .andExpect(status().isNotFound());
    }

    @Test
    void signatureReminderAndCompletionCertificatePdfWithIsolation() throws Exception {
        TenantUser companyA = registerWorkspace("sigA");
        TenantUser companyB = registerWorkspace("sigB");
        UUID contractId = createSimpleContract(companyA.token(), UUID.randomUUID().toString().substring(0, 6), "MANUAL", LocalDate.now().plusDays(90));

        MvcResult createSig = mockMvc.perform(post("/api/v1/signatures/contracts/" + contractId)
                        .header("Authorization", "Bearer " + companyA.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "signerName", "Jordan Sterling",
                                "signerEmail", "jordan@counterparty.example"
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID sigId = UUID.fromString(objectMapper.readTree(createSig.getResponse().getContentAsString()).get("data").get("id").asText());

        // Certificate before signing must fail cleanly
        mockMvc.perform(get("/api/v1/signatures/" + sigId + "/certificate.pdf")
                        .header("Authorization", "Bearer " + companyA.token()))
                .andExpect(status().isBadRequest());

        // Send manual reminder -> increments reminder count and rotates public token
        MvcResult remindRes = mockMvc.perform(post("/api/v1/signatures/" + sigId + "/remind")
                        .header("Authorization", "Bearer " + companyA.token()))
                .andExpect(status().isOk())
                .andReturn();
        String previewUrl = objectMapper.readTree(remindRes.getResponse().getContentAsString()).get("data").get("signingLinkPreview").asText();
        String rawToken = previewUrl.substring(previewUrl.indexOf("token=") + 6);

        // Sign via public endpoint using the reminded token
        mockMvc.perform(post("/api/v1/signatures/public/" + rawToken + "/sign")
                        .header("X-Forwarded-For", nextIp())
                        .header("User-Agent", "SignatoryJUnit/1.0")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "signedName", "Jordan Sterling",
                                "note", "Executed with reminder"
                        ))))
                .andExpect(status().isOk());

        // Download completion certificate PDF
        MvcResult certRes = mockMvc.perform(get("/api/v1/signatures/" + sigId + "/certificate.pdf")
                        .header("Authorization", "Bearer " + companyA.token()))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andReturn();
        assertThat(certRes.getResponse().getContentType()).contains("application/pdf");
        byte[] pdfBytes = certRes.getResponse().getContentAsByteArray();
        assertThat(new String(pdfBytes, 0, 5, StandardCharsets.US_ASCII)).isEqualTo("%PDF-");

        // Cross-tenant certificate download denied
        mockMvc.perform(get("/api/v1/signatures/" + sigId + "/certificate.pdf")
                        .header("Authorization", "Bearer " + companyB.token()))
                .andExpect(status().isNotFound());
    }

    @Test
    void riskDashboardAuditCsvExportAndContractCommentsWithMentions() throws Exception {
        TenantUser companyA = registerWorkspace("riskA");
        TenantUser companyB = registerWorkspace("riskB");
        TenantUser legalA = createMember(companyA, "LEGAL_MANAGER");
        TenantUser viewerA = createMember(companyA, "VIEWER");

        // Expiring contract within 60d + MANUAL renewal + overdue obligation + HIGH-risk clause
        UUID contractId = createSimpleContract(companyA.token(), UUID.randomUUID().toString().substring(0, 6), "MANUAL", LocalDate.now().plusDays(20));

        mockMvc.perform(post("/api/v1/obligations")
                        .header("Authorization", "Bearer " + companyA.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "contractId", contractId,
                                "title", "Overdue SLA audit",
                                "obligationType", "SLA",
                                "priority", "CRITICAL",
                                "assignedTo", companyA.userId(),
                                "dueDate", LocalDate.now().minusDays(3).toString()
                        ))))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/v1/clauses")
                        .header("Authorization", "Bearer " + legalA.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "Uncapped Indemnity Risk Clause",
                                "category", "LIABILITY",
                                "riskLevel", "HIGH",
                                "standardText", "Supplier provides uncapped indemnity."
                        ))))
                .andExpect(status().isCreated());

        // Risk dashboard reflects Tenant A signals while Tenant B stays isolated at 0
        MvcResult riskARes = mockMvc.perform(get("/api/v1/analytics/risk-dashboard")
                        .header("Authorization", "Bearer " + companyA.token()))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode riskA = objectMapper.readTree(riskARes.getResponse().getContentAsString()).get("data");
        assertThat(riskA.get("riskIndex").asLong()).isGreaterThan(0);
        assertThat(riskA.get("expiringWithoutRenewalPlanCount").asLong()).isGreaterThanOrEqualTo(1);
        assertThat(riskA.get("overdueObligationsCount").asLong()).isGreaterThanOrEqualTo(1);
        assertThat(riskA.get("highRiskClausesCount").asLong()).isGreaterThanOrEqualTo(1);

        MvcResult riskBRes = mockMvc.perform(get("/api/v1/analytics/risk-dashboard")
                        .header("Authorization", "Bearer " + companyB.token()))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(objectMapper.readTree(riskBRes.getResponse().getContentAsString()).get("data").get("riskIndex").asLong()).isZero();

        // Comments + @mention
        mockMvc.perform(post("/api/v1/contracts/" + contractId + "/comments")
                        .header("Authorization", "Bearer " + companyA.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "body", "Please review indemnity exposure @" + legalA.email()
                        ))))
                .andExpect(status().isCreated());

        MvcResult commentsRes = mockMvc.perform(get("/api/v1/contracts/" + contractId + "/comments")
                        .header("Authorization", "Bearer " + companyA.token()))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(objectMapper.readTree(commentsRes.getResponse().getContentAsString()).get("data").size()).isEqualTo(1);

        // Viewer cannot post comment or export audit CSV
        mockMvc.perform(post("/api/v1/contracts/" + contractId + "/comments")
                        .header("Authorization", "Bearer " + viewerA.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("body", "Viewer attempt"))))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/v1/audit-logs/export.csv")
                        .header("Authorization", "Bearer " + viewerA.token()))
                .andExpect(status().isForbidden());

        // Admin audit CSV export includes UTF-8 BOM + clean filename
        MvcResult csvRes = mockMvc.perform(get("/api/v1/audit-logs/export.csv")
                        .header("Authorization", "Bearer " + companyA.token()))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(csvRes.getResponse().getHeader("Content-Disposition")).contains("signatory-audit-export-");
        byte[] csvBytes = csvRes.getResponse().getContentAsByteArray();
        assertThat(csvBytes[0]).isEqualTo((byte) 0xEF);
        assertThat(csvBytes[1]).isEqualTo((byte) 0xBB);
        assertThat(csvBytes[2]).isEqualTo((byte) 0xBF);
        String csvText = new String(csvBytes, 3, csvBytes.length - 3, StandardCharsets.UTF_8);
        assertThat(csvText).startsWith("Timestamp,Actor,Actor Email,Action,Entity Type,Target,Entry Hash");
    }
}
