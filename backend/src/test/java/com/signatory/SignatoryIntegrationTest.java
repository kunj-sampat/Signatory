package com.signatory;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.signatory.auth.EmailVerificationTokenRepository;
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
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class SignatoryIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserAccountRepository userRepository;

    @Test
    void fullMultiTenantLifecycleWorkflow() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String adminEmailA = "admin.a." + suffix + "@acme-test.com";
        String adminEmailB = "admin.b." + suffix + "@rival-test.com";

        // 1. Register Company A
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "companyName", "Acme Test " + suffix,
                                "industry", "Software",
                                "currency", "USD",
                                "fullName", "Alice Admin",
                                "email", adminEmailA,
                                "password", "StrongPass123!"
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.success").value(true));

        // Unverified login must be blocked
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", adminEmailA,
                                "password", "StrongPass123!"
                        ))))
                .andExpect(status().isForbidden());

        // Activate email verification for test user
        activateUserForTest(adminEmailA);

        // Login Company A
        MvcResult loginResA = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", adminEmailA,
                                "password", "StrongPass123!"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.accessToken").isNotEmpty())
                .andReturn();

        JsonNode authA = objectMapper.readTree(loginResA.getResponse().getContentAsString()).get("data");
        String tokenA = authA.get("accessToken").asText();
        String refreshA = authA.get("refreshToken").asText();

        // Register & activate Company B (tenant isolation verification)
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "companyName", "Rival Test " + suffix,
                                "fullName", "Bob Rival",
                                "email", adminEmailB,
                                "password", "StrongPass123!"
                        ))))
                .andExpect(status().isCreated());
        activateUserForTest(adminEmailB);

        MvcResult loginResB = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", adminEmailB,
                                "password", "StrongPass123!"
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        String tokenB = objectMapper.readTree(loginResB.getResponse().getContentAsString()).get("data").get("accessToken").asText();

        // 2. Create Counterparty in Company A
        MvcResult cpRes = mockMvc.perform(post("/api/v1/counterparties")
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Northwind Supplies " + suffix,
                                "type", "SUPPLIER",
                                "riskRating", "LOW",
                                "primaryContactName", "Jane Doe",
                                "primaryContactEmail", "jane@northwind.example"
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        String counterpartyId = objectMapper.readTree(cpRes.getResponse().getContentAsString()).get("data").get("id").asText();

        // 3. Create Contract with v1 TXT document
        MockMultipartFile contractJson = new MockMultipartFile(
                "contract", "", "application/json",
                objectMapper.writeValueAsBytes(Map.of(
                        "title", "Cloud Services Master Agreement",
                        "counterpartyId", counterpartyId,
                        "contractType", "MSA",
                        "status", "DRAFT",
                        "contractValue", 48000,
                        "currency", "USD",
                        "effectiveDate", LocalDate.now().toString(),
                        "expiryDate", LocalDate.now().plusDays(25).toString(),
                        "renewalType", "MANUAL",
                        "noticePeriodDays", 30
                ))
        );
        MockMultipartFile fileV1 = new MockMultipartFile(
                "file", "msa-v1.txt", "text/plain",
                "Clause 1: Term is 12 months.\nClause 2: Payment net 30 days.\nClause 3: Liability capped at $50,000."
                        .getBytes(StandardCharsets.UTF_8)
        );

        MvcResult ctrRes = mockMvc.perform(multipart("/api/v1/contracts")
                        .file(contractJson)
                        .file(fileV1)
                        .header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.currentVersionNumber").value(1))
                .andReturn();
        String contractId = objectMapper.readTree(ctrRes.getResponse().getContentAsString()).get("data").get("id").asText();
        String v1Id = objectMapper.readTree(ctrRes.getResponse().getContentAsString()).get("data").get("currentVersionId").asText();

        // Tenant Isolation: Company B cannot read or download Company A's contract
        mockMvc.perform(get("/api/v1/contracts/" + contractId)
                        .header("Authorization", "Bearer " + tokenB))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/contracts/" + contractId + "/download")
                        .header("Authorization", "Bearer " + tokenB))
                .andExpect(status().isNotFound());

        // 4. Upload v2 & Compare v1 vs v2
        MockMultipartFile fileV2 = new MockMultipartFile(
                "file", "msa-v2.txt", "text/plain",
                "Clause 1: Term is 24 months.\nClause 2: Payment net 30 days.\nClause 3: Liability capped at $100,000.\nClause 4: Data residency in US."
                        .getBytes(StandardCharsets.UTF_8)
        );
        MvcResult v2Res = mockMvc.perform(multipart("/api/v1/contracts/" + contractId + "/versions")
                        .file(fileV2)
                        .param("changeSummary", "Extended term and liability cap")
                        .header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.versionNumber").value(2))
                .andReturn();
        String v2Id = objectMapper.readTree(v2Res.getResponse().getContentAsString()).get("data").get("id").asText();

        mockMvc.perform(get("/api/v1/contracts/compare")
                        .param("leftVersionId", v1Id)
                        .param("rightVersionId", v2Id)
                        .header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.stats.addedLines").value(1))
                .andExpect(jsonPath("$.data.stats.modifiedLines").value(2));

        // 5. Role management: create VIEWER and verify read-only enforcement
        mockMvc.perform(post("/api/v1/workspace/users")
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", "viewer." + suffix + "@acme-test.com",
                                "fullName", "Victor Viewer",
                                "role", "VIEWER",
                                "temporaryPassword", "ViewerPass123!"
                        ))))
                .andExpect(status().isOk());

        MvcResult viewerLogin = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", "viewer." + suffix + "@acme-test.com",
                                "password", "ViewerPass123!"
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        String viewerToken = objectMapper.readTree(viewerLogin.getResponse().getContentAsString()).get("data").get("accessToken").asText();

        mockMvc.perform(post("/api/v1/counterparties")
                        .header("Authorization", "Bearer " + viewerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("name", "Blocked Corp", "type", "CLIENT"))))
                .andExpect(status().isForbidden());

        // 6. Approval Assignment & Approval Decision
        String adminUserIdA = authA.get("user").get("id").asText();
        MvcResult assignRes = mockMvc.perform(post("/api/v1/approvals/contracts/" + contractId + "/assign")
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "approverIds", new String[]{adminUserIdA},
                                "note", "Please approve final draft"
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        String approvalId = objectMapper.readTree(assignRes.getResponse().getContentAsString()).get("data").get(0).get("id").asText();

        mockMvc.perform(post("/api/v1/approvals/" + approvalId + "/decide")
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "decision", "APPROVED",
                                "comment", "Approved for execution"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("APPROVED"));

        // 7. Obligation, Dashboard, Analytics, CSV Export, Audit Logs, Notifications
        mockMvc.perform(post("/api/v1/obligations")
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "contractId", contractId,
                                "title", "Submit annual security certificate",
                                "obligationType", "COMPLIANCE",
                                "priority", "HIGH",
                                "dueDate", LocalDate.now().plusDays(5).toString()
                        ))))
                .andExpect(status().isCreated());

        mockMvc.perform(get("/api/v1/dashboard").header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.kpis.totalContractsCount").value(1));

        mockMvc.perform(get("/api/v1/analytics").header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk());

        MvcResult csvRes = mockMvc.perform(get("/api/v1/analytics/export.csv").header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(csvRes.getResponse().getContentAsString()).contains("Cloud Services Master Agreement");

        mockMvc.perform(get("/api/v1/contracts").header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.contracts.items").isArray());

        mockMvc.perform(get("/api/v1/counterparties").header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items").isArray());

        mockMvc.perform(get("/api/v1/approvals").header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items").isArray());

        mockMvc.perform(get("/api/v1/obligations").header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.obligations.items").isArray());

        mockMvc.perform(get("/api/v1/renewals").header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.renewals.items").isArray());

        mockMvc.perform(get("/api/v1/workspace/users").header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items").isArray());

        mockMvc.perform(get("/api/v1/audit-logs").header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items").isArray());

        mockMvc.perform(get("/api/v1/notifications").header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk());

        // 8. Refresh token & Logout
        MvcResult refRes = mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("refreshToken", refreshA))))
                .andExpect(status().isOk())
                .andReturn();
        String newRefresh = objectMapper.readTree(refRes.getResponse().getContentAsString()).get("data").get("refreshToken").asText();

        mockMvc.perform(post("/api/v1/auth/logout")
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("refreshToken", newRefresh))))
                .andExpect(status().isOk());
    }

    private void activateUserForTest(String email) {
        UserAccount user = userRepository.findByEmailIgnoreCase(email).orElseThrow();
        user.setEmailVerified(true);
        user.setEmailVerifiedAt(Instant.now());
        user.setStatus("ACTIVE");
        userRepository.save(user);
    }
}
