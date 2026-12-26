package com.signatory;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.signatory.contract.ContractRepository;
import com.signatory.security.TenantRlsContext;
import com.signatory.signature.SignatureRequest;
import com.signatory.signature.SignatureRequestRepository;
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
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class EnterpriseBackendTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserAccountRepository userRepository;

    @Autowired
    private ContractRepository contractRepository;

    @Autowired
    private SignatureRequestRepository signatureRepository;

    private static final java.util.concurrent.atomic.AtomicInteger IP_SEQ = new java.util.concurrent.atomic.AtomicInteger(10);

    private String nextClientIp() {
        int n = IP_SEQ.incrementAndGet();
        return "10.20." + (n / 250 + 1) + "." + (n % 250 + 1);
    }

    private record TenantAuth(String accessToken, String refreshToken, UUID userId, UUID companyId, String email, String clientIp) {}

    private TenantAuth registerAndLogin(String tag) throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String email = tag + "." + suffix + "@enterprise-test.com";
        String clientIp = nextClientIp();
        mockMvc.perform(post("/api/v1/auth/register")
                        .header("X-Forwarded-For", clientIp)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "companyName", "Corp " + tag + " " + suffix,
                                "currency", "USD",
                                "fullName", "Admin " + tag,
                                "email", email,
                                "password", "Enterprise!123"
                        ))))
                .andExpect(status().isCreated());

        UserAccount u = userRepository.findByEmailIgnoreCase(email).orElseThrow();
        u.setEmailVerified(true);
        u.setEmailVerifiedAt(Instant.now());
        u.setStatus("ACTIVE");
        userRepository.save(u);

        JsonNode data = complete2faLogin(email, "Enterprise!123", clientIp);
        return new TenantAuth(
                data.get("accessToken").asText(),
                data.get("refreshToken").asText(),
                UUID.fromString(data.get("user").get("id").asText()),
                UUID.fromString(data.get("company").get("id").asText()),
                email,
                clientIp
        );
    }

    private JsonNode complete2faLogin(String email, String password, String clientIp) throws Exception {
        MvcResult login = mockMvc.perform(post("/api/v1/auth/login")
                        .header("X-Forwarded-For", clientIp)
                        .header("User-Agent", "Mozilla/5.0 Chrome Windows")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", email, "password", password))))
                .andExpect(status().isOk())
                .andExpect(header().exists("X-Request-Id"))
                .andReturn();
        JsonNode s1 = objectMapper.readTree(login.getResponse().getContentAsString()).get("data");
        MvcResult step2 = mockMvc.perform(post("/api/v1/auth/verify-otp")
                        .header("X-Forwarded-For", clientIp)
                        .header("User-Agent", "Mozilla/5.0 Chrome Windows")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "pendingToken", s1.get("pendingToken").asText(),
                                "otp", s1.get("otpPreview").asText(),
                                "purpose", "LOGIN_2FA"
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(step2.getResponse().getContentAsString()).get("data");
    }

    @Test
    void enforcesStrongPasswordComplexityOnRegister() throws Exception {
        mockMvc.perform(post("/api/v1/auth/register")
                        .header("X-Forwarded-For", nextClientIp())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "companyName", "Weak Pass Co",
                                "fullName", "Test User",
                                "email", "weak." + UUID.randomUUID().toString().substring(0, 6) + "@test.com",
                                "password", "simplepass"
                        ))))
                .andExpect(status().isBadRequest());
    }

    @Test
    void detectsRefreshTokenReuseAndRevokesFamily() throws Exception {
        TenantAuth tenant = registerAndLogin("reuse");

        // Rotate once cleanly
        MvcResult firstRotate = mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("refreshToken", tenant.refreshToken()))))
                .andExpect(status().isOk())
                .andReturn();
        String rotatedToken = objectMapper.readTree(firstRotate.getResponse().getContentAsString())
                .get("data").get("refreshToken").asText();

        // Replay already-used refresh token -> triggers family reuse detection
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("refreshToken", tenant.refreshToken()))))
                .andExpect(status().isUnauthorized());

        // Subsequent use of the rotated child token must ALSO fail because the entire family was revoked
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("refreshToken", rotatedToken))))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void listsAndRevokesActiveSessions() throws Exception {
        TenantAuth tenant = registerAndLogin("sessions");

        MvcResult listRes = mockMvc.perform(get("/api/v1/auth/sessions")
                        .header("Authorization", "Bearer " + tenant.accessToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].deviceLabel").value("Chrome on Windows"))
                .andReturn();

        String sessionId = objectMapper.readTree(listRes.getResponse().getContentAsString())
                .get("data").get(0).get("id").asText();

        mockMvc.perform(delete("/api/v1/auth/sessions/" + sessionId)
                        .header("Authorization", "Bearer " + tenant.accessToken()))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/auth/sessions")
                        .header("Authorization", "Bearer " + tenant.accessToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").isEmpty());
    }

    @Test
    void enforcesContractLifecycleSoftDeleteTagsBulkImportAndDelegation() throws Exception {
        TenantAuth companyA = registerAndLogin("lifecycleA");
        TenantAuth companyB = registerAndLogin("lifecycleB");

        // Create second approver in Company A for delegation test
        String delegateEmail = "approver2." + UUID.randomUUID().toString().substring(0, 6) + "@enterprise-test.com";
        MvcResult approverCreate = mockMvc.perform(post("/api/v1/workspace/users")
                        .header("Authorization", "Bearer " + companyA.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", delegateEmail,
                                "fullName", "Dana Delegate",
                                "role", "APPROVER",
                                "temporaryPassword", "Delegate!123"
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        String delegateId = objectMapper.readTree(approverCreate.getResponse().getContentAsString())
                .get("data").get("id").asText();

        // Bulk CSV import 2 contracts
        String csvBody = "title,contractType,status,contractValue,currency,department,expiryDate\n" +
                "Enterprise Master MSA,MSA,DRAFT,120000,USD,Legal," + LocalDate.now().plusDays(90) + "\n" +
                "Regional Carrier SLA,SLA,ACTIVE,45000,USD,Ops," + LocalDate.now().plusDays(15) + "\n";
        MockMultipartFile csvFile = new MockMultipartFile("file", "bulk.csv", "text/csv", csvBody.getBytes(StandardCharsets.UTF_8));

        MvcResult importRes = mockMvc.perform(multipart("/api/v1/contracts/import.csv")
                        .file(csvFile)
                        .header("Authorization", "Bearer " + companyA.accessToken()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.importedCount").value(2))
                .andReturn();
        String ctrId = objectMapper.readTree(importRes.getResponse().getContentAsString())
                .get("data").get("contractIds").get(0).asText();

        // Update with tags
        mockMvc.perform(put("/api/v1/contracts/" + ctrId)
                        .header("Authorization", "Bearer " + companyA.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "Enterprise Master MSA Updated",
                                "contractType", "MSA",
                                "contractValue", 125000,
                                "tags", List.of("tier-1", "gdpr")
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.tags[0]").value("tier-1"));

        // Filter by tag
        mockMvc.perform(get("/api/v1/contracts").param("tag", "gdpr")
                        .header("Authorization", "Bearer " + companyA.accessToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.contracts.items[0].id").value(ctrId));

        // Approval assign -> delegate -> delegated approver decides
        MvcResult assignRes = mockMvc.perform(post("/api/v1/approvals/contracts/" + ctrId + "/assign")
                        .header("Authorization", "Bearer " + companyA.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("approverIds", List.of(companyA.userId().toString())))))
                .andExpect(status().isOk())
                .andReturn();
        String approvalId = objectMapper.readTree(assignRes.getResponse().getContentAsString())
                .get("data").get(0).get("id").asText();

        mockMvc.perform(post("/api/v1/approvals/" + approvalId + "/delegate")
                        .header("Authorization", "Bearer " + companyA.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "newApproverId", delegateId,
                                "reason", "Out of office"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.approverId").value(delegateId));

        JsonNode delAuth = complete2faLogin(delegateEmail, "Delegate!123", nextClientIp());
        String delegateToken = delAuth.get("accessToken").asText();

        mockMvc.perform(post("/api/v1/approvals/" + approvalId + "/decide")
                        .header("Authorization", "Bearer " + delegateToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("decision", "APPROVED", "comment", "Delegated LGTM"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("APPROVED"));

        // Terminate & Soft-Delete
        mockMvc.perform(post("/api/v1/contracts/" + ctrId + "/terminate")
                        .header("Authorization", "Bearer " + companyA.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("reason", "Replaced by new agreement"))))
                .andExpect(status().isOk());

        mockMvc.perform(delete("/api/v1/contracts/" + ctrId)
                        .header("Authorization", "Bearer " + companyA.accessToken()))
                .andExpect(status().isOk());

        // Soft-deleted contract returns 404 everywhere (and Company B stays isolated)
        mockMvc.perform(get("/api/v1/contracts/" + ctrId)
                        .header("Authorization", "Bearer " + companyA.accessToken()))
                .andExpect(status().isNotFound());
        assertThat(contractRepository.findByIdAndCompanyId(UUID.fromString(ctrId), companyB.companyId())).isEmpty();
    }

    @Test
    void supportsCommentsMentionsTemplatesClausesRiskApiKeysAndGdprExport() throws Exception {
        TenantAuth companyA = registerAndLogin("entA");
        TenantAuth companyB = registerAndLogin("entB");

        // Create template + instantiate into Draft Contract + Clause library
        MvcResult tplRes = mockMvc.perform(post("/api/v1/templates")
                        .header("Authorization", "Bearer " + companyA.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Standard Mutual NDA",
                                "contractType", "NDA",
                                "defaultNoticeDays", 30,
                                "bodyTemplate", "Partner {{partner}} shall keep confidential data safe and deliver SOC-2 quarterly.",
                                "variables", List.of("partner")
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        String tplId = objectMapper.readTree(tplRes.getResponse().getContentAsString()).get("data").get("id").asText();

        // Cross-tenant isolation on templates
        mockMvc.perform(delete("/api/v1/templates/" + tplId)
                        .header("Authorization", "Bearer " + companyB.accessToken()))
                .andExpect(status().isNotFound());

        MvcResult instRes = mockMvc.perform(post("/api/v1/templates/" + tplId + "/instantiate")
                        .header("Authorization", "Bearer " + companyA.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "Helios Mutual NDA",
                                "contractValue", 300000,
                                "currency", "USD",
                                "variableValues", Map.of("partner", "Helios Corp")
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.currentVersionNumber").value(1))
                .andReturn();
        String contractId = objectMapper.readTree(instRes.getResponse().getContentAsString()).get("data").get("id").asText();

        // Clause library
        mockMvc.perform(post("/api/v1/clauses")
                        .header("Authorization", "Bearer " + companyA.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "Limitation of Liability",
                                "category", "Liability",
                                "riskLevel", "MEDIUM",
                                "standardText", "Liability capped at 12 months fees."
                        ))))
                .andExpect(status().isCreated());

        // Risk assessment & obligation extraction hooks
        mockMvc.perform(post("/api/v1/integrations/contracts/" + contractId + "/risk")
                        .header("Authorization", "Bearer " + companyA.accessToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.riskLevel").isNotEmpty());

        mockMvc.perform(get("/api/v1/integrations/contracts/" + contractId + "/extract-obligations")
                        .header("Authorization", "Bearer " + companyA.accessToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].obligationType").isNotEmpty());

        // Threaded comments & mentions
        mockMvc.perform(post("/api/v1/contracts/" + contractId + "/comments")
                        .header("Authorization", "Bearer " + companyA.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("body", "Reviewed template terms for Helios Corp."))))
                .andExpect(status().isCreated());

        // Scoped READ API key auth + enforcement
        MvcResult keyRes = mockMvc.perform(post("/api/v1/integrations/api-keys")
                        .header("Authorization", "Bearer " + companyA.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("name", "BI Reader", "scopes", List.of("READ")))))
                .andExpect(status().isCreated())
                .andReturn();
        String rawApiKey = objectMapper.readTree(keyRes.getResponse().getContentAsString()).get("data").get("rawKey").asText();
        String apiKeyId = objectMapper.readTree(keyRes.getResponse().getContentAsString()).get("data").get("apiKey").get("id").asText();

        mockMvc.perform(get("/api/v1/contracts").header("X-API-Key", rawApiKey))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/contracts")
                        .header("X-API-Key", rawApiKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("title", "Blocked", "contractType", "MSA", "contractValue", 100))))
                .andExpect(status().isForbidden());

        mockMvc.perform(delete("/api/v1/integrations/api-keys/" + apiKeyId)
                        .header("Authorization", "Bearer " + companyA.accessToken()))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/contracts").header("X-API-Key", rawApiKey))
                .andExpect(status().isUnauthorized());

        // Webhook validation + SSRF guard (link-local metadata IP must fail)
        mockMvc.perform(post("/api/v1/integrations/webhooks")
                        .header("Authorization", "Bearer " + companyA.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Blocked Metadata",
                                "targetUrl", "http://169.254.169.254/latest/meta-data/"
                        ))))
                .andExpect(status().isBadRequest());

        // Impersonation blocked by default
        mockMvc.perform(post("/api/v1/workspace/impersonate/" + companyA.userId())
                        .header("Authorization", "Bearer " + companyA.accessToken()))
                .andExpect(status().isForbidden());

        // GDPR personal data export + JSON export + OpenAPI spec
        mockMvc.perform(get("/api/v1/auth/export-my-data")
                        .header("Authorization", "Bearer " + companyA.accessToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.profile.email").value(companyA.email().toLowerCase()));

        mockMvc.perform(get("/api/v1/analytics/export.json")
                        .header("Authorization", "Bearer " + companyA.accessToken()))
                .andExpect(status().isOk());

        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.openapi").exists());
    }

    @Test
    void rejectsExpiredSignatureTokenAndMaliciousUploadBytes() throws Exception {
        TenantAuth tenant = registerAndLogin("sec");

        MvcResult ctrRes = mockMvc.perform(post("/api/v1/contracts")
                        .header("Authorization", "Bearer " + tenant.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "Security Test Agreement",
                                "contractType", "NDA",
                                "contractValue", 1000
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        String contractId = objectMapper.readTree(ctrRes.getResponse().getContentAsString()).get("data").get("id").asText();

        // EICAR disguised as .txt must be blocked by VirusScanService
        MockMultipartFile maliciousFile = new MockMultipartFile(
                "file", "bad.txt", "text/plain",
                "X5O!P%@AP[4\\PZX54(P^)7CC)7}$EICAR-STANDARD-ANTIVIRUS-TEST-FILE!".getBytes(StandardCharsets.UTF_8)
        );
        mockMvc.perform(multipart("/api/v1/contracts/" + contractId + "/versions")
                        .file(maliciousFile)
                        .header("Authorization", "Bearer " + tenant.accessToken()))
                .andExpect(status().isBadRequest());

        // Disguised Windows PE ("MZ") executable uploaded as .txt must fail
        MockMultipartFile peFile = new MockMultipartFile(
                "file", "payload.txt", "text/plain",
                new byte[]{'M', 'Z', 0x00, 0x01, 0x02}
        );
        mockMvc.perform(multipart("/api/v1/contracts/" + contractId + "/versions")
                        .file(peFile)
                        .header("Authorization", "Bearer " + tenant.accessToken()))
                .andExpect(status().isBadRequest());

        // Create signature request, expire it in DB, and verify public sign endpoint rejects
        MvcResult sigRes = mockMvc.perform(post("/api/v1/signatures/contracts/" + contractId)
                        .header("Authorization", "Bearer " + tenant.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "signerName", "External Counsel",
                                "signerEmail", "counsel@external.example"
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        String sigId = objectMapper.readTree(sigRes.getResponse().getContentAsString()).get("data").get("id").asText();
        String sigLink = objectMapper.readTree(sigRes.getResponse().getContentAsString()).get("data").get("signingLinkPreview").asText();
        String sigToken = sigLink.substring(sigLink.indexOf("token=") + 6);

        TenantRlsContext.runInSystemScopeVoid(() -> {
            SignatureRequest sr = signatureRepository.findById(UUID.fromString(sigId)).orElseThrow();
            sr.setExpiresAt(Instant.now().minus(1, ChronoUnit.HOURS));
            signatureRepository.save(sr);
        });

        mockMvc.perform(get("/api/v1/signatures/public/" + sigToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("EXPIRED"));

        mockMvc.perform(post("/api/v1/signatures/public/" + sigToken + "/sign")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("signedName", "External Counsel"))))
                .andExpect(status().isBadRequest());
    }

    @Test
    void enforcesBruteForceRateLimitingOnLogin() throws Exception {
        String attackerIp = nextClientIp();
        String body = objectMapper.writeValueAsString(Map.of(
                "email", "nonexistent@signatory-test.com",
                "password", "WrongPass!1"
        ));
        for (int i = 0; i < 5; i++) {
            mockMvc.perform(post("/api/v1/auth/login")
                            .header("X-Forwarded-For", attackerIp)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isUnauthorized());
        }
        mockMvc.perform(post("/api/v1/auth/login")
                        .header("X-Forwarded-For", attackerIp)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"));
    }
}
