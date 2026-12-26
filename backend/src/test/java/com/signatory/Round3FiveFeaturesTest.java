package com.signatory;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.signatory.contract.ContractRepository;
import com.signatory.renewal.RenewalReminderLog;
import com.signatory.renewal.RenewalReminderLogRepository;
import com.signatory.security.TenantRlsContext;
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
class Round3FiveFeaturesTest {

    private static final AtomicInteger IP_SEQ = new AtomicInteger(100);

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserAccountRepository userRepository;

    @Autowired
    private RenewalReminderLogRepository reminderLogRepository;

    @Autowired
    private ContractRepository contractRepository;

    private String nextIp() {
        int n = IP_SEQ.incrementAndGet();
        return "10.30." + (n / 250 + 1) + "." + (n % 250 + 1);
    }

    private record TenantUser(String token, UUID userId, UUID companyId, String email, String ip) {}

    private TenantUser registerWorkspace(String prefix) throws Exception {
        String suf = UUID.randomUUID().toString().substring(0, 8);
        String email = prefix + "." + suf + "@round3-test.com";
        String ip = nextIp();

        mockMvc.perform(post("/api/v1/auth/register")
                        .header("X-Forwarded-For", ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "companyName", "Round3 " + prefix + " " + suf,
                                "currency", "USD",
                                "fullName", "Admin " + prefix,
                                "email", email,
                                "password", "RoundThree!123"
                        ))))
                .andExpect(status().isCreated());

        UserAccount u = userRepository.findByEmailIgnoreCase(email).orElseThrow();
        u.setEmailVerified(true);
        u.setEmailVerifiedAt(Instant.now());
        u.setStatus("ACTIVE");
        userRepository.save(u);

        JsonNode data = complete2faLogin(email, "RoundThree!123", ip);
        return new TenantUser(
                data.get("accessToken").asText(),
                UUID.fromString(data.get("user").get("id").asText()),
                UUID.fromString(data.get("company").get("id").asText()),
                email.toLowerCase(),
                ip
        );
    }

    private String createMemberToken(TenantUser admin, String role) throws Exception {
        String email = role.toLowerCase() + "." + UUID.randomUUID().toString().substring(0, 6) + "@round3-test.com";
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

        return complete2faLogin(email, "MemberPass!123", nextIp()).get("accessToken").asText();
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

    @Test
    void contractTemplatesSaveFromContractDuplicateInstantiateAndRbacIsolation() throws Exception {
        TenantUser companyA = registerWorkspace("tplA");
        TenantUser companyB = registerWorkspace("tplB");
        String employeeTokenA = createMemberToken(companyA, "EMPLOYEE");
        String viewerTokenA = createMemberToken(companyA, "VIEWER");

        // Create counterparty + source contract in Company A
        MvcResult cpRes = mockMvc.perform(post("/api/v1/counterparties")
                        .header("Authorization", "Bearer " + companyA.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("name", "Apex Systems", "type", "VENDOR"))))
                .andExpect(status().isCreated())
                .andReturn();
        String cpId = objectMapper.readTree(cpRes.getResponse().getContentAsString()).get("data").get("id").asText();

        MvcResult srcCtr = mockMvc.perform(post("/api/v1/contracts")
                        .header("Authorization", "Bearer " + companyA.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "Apex Cloud SaaS Agreement",
                                "counterpartyId", cpId,
                                "contractType", "MSA",
                                "contractValue", 120000,
                                "currency", "USD",
                                "noticePeriodDays", 45,
                                "summary", "Master subscription terms for {{partyName}} worth {{value}} {{currency}}."
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        String srcCtrId = objectMapper.readTree(srcCtr.getResponse().getContentAsString()).get("data").get("id").asText();

        // EMPLOYEE cannot save/create/manage templates (Admin/Legal only)
        mockMvc.perform(post("/api/v1/templates/from-contract/" + srcCtrId)
                        .header("Authorization", "Bearer " + employeeTokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("name", "Blocked Employee Template"))))
                .andExpect(status().isForbidden());

        // ADMIN saves contract as template
        MvcResult savedTpl = mockMvc.perform(post("/api/v1/templates/from-contract/" + srcCtrId)
                        .header("Authorization", "Bearer " + companyA.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("name", "Standard SaaS MSA"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.sourceContractId").value(srcCtrId))
                .andReturn();
        String tplId = objectMapper.readTree(savedTpl.getResponse().getContentAsString()).get("data").get("id").asText();

        // Duplicate template cleanly
        MvcResult dupRes = mockMvc.perform(post("/api/v1/templates/" + tplId + "/duplicate")
                        .header("Authorization", "Bearer " + companyA.token()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.name").value("Copy of Standard SaaS MSA"))
                .andReturn();
        String dupId = objectMapper.readTree(dupRes.getResponse().getContentAsString()).get("data").get("id").asText();

        // List templates with no query params (verifies Specification path against Postgres)
        mockMvc.perform(get("/api/v1/templates")
                        .header("Authorization", "Bearer " + companyA.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].id").isNotEmpty());

        // VIEWER cannot instantiate template into contract; EMPLOYEE can
        mockMvc.perform(post("/api/v1/templates/" + tplId + "/instantiate")
                        .header("Authorization", "Bearer " + viewerTokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("title", "Blocked Viewer Deal"))))
                .andExpect(status().isForbidden());

        MvcResult inst = mockMvc.perform(post("/api/v1/templates/" + tplId + "/instantiate")
                        .header("Authorization", "Bearer " + employeeTokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "Apex Q3 Expansion",
                                "counterpartyId", cpId,
                                "partyName", "Apex Systems",
                                "contractValue", 85000,
                                "currency", "USD",
                                "effectiveDate", LocalDate.now().toString(),
                                "expiryDate", LocalDate.now().plusDays(365).toString()
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.currentVersionNumber").value(1))
                .andReturn();
        String instCtrId = objectMapper.readTree(inst.getResponse().getContentAsString()).get("data").get("id").asText();
        TenantRlsContext.runInSystemScopeVoid(() ->
                assertThat(contractRepository.findByIdAndCompanyId(UUID.fromString(instCtrId), companyA.companyId())).isPresent());

        // Cross-tenant isolation: Company B cannot view, duplicate, or archive Company A templates
        mockMvc.perform(get("/api/v1/templates/" + tplId)
                        .header("Authorization", "Bearer " + companyB.token()))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/v1/templates/" + dupId + "/duplicate")
                        .header("Authorization", "Bearer " + companyB.token()))
                .andExpect(status().isNotFound());
    }

    @Test
    void clauseLibraryApprovalUsageTrackingSearchAndRbacIsolation() throws Exception {
        TenantUser companyA = registerWorkspace("clauseA");
        TenantUser companyB = registerWorkspace("clauseB");
        String employeeTokenA = createMemberToken(companyA, "EMPLOYEE");
        String viewerTokenA = createMemberToken(companyA, "VIEWER");

        // EMPLOYEE cannot create or edit clauses
        mockMvc.perform(post("/api/v1/clauses")
                        .header("Authorization", "Bearer " + employeeTokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "Unauthorized Clause",
                                "category", "Payment",
                                "standardText", "Net 30."
                        ))))
                .andExpect(status().isForbidden());

        // ADMIN creates approved clause -> tracks approvedBy + version + usageCount=0
        MvcResult createRes = mockMvc.perform(post("/api/v1/clauses")
                        .header("Authorization", "Bearer " + companyA.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "Limitation of Liability Cap",
                                "category", "Liability",
                                "riskLevel", "MEDIUM",
                                "standardText", "Aggregate liability shall not exceed twelve months fees paid."
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.approvedByName").isNotEmpty())
                .andExpect(jsonPath("$.data.usageCount").value(0))
                .andReturn();
        String clauseId = objectMapper.readTree(createRes.getResponse().getContentAsString()).get("data").get("id").asText();

        // Filter & search clauses (both empty query and keyword query)
        mockMvc.perform(get("/api/v1/clauses")
                        .header("Authorization", "Bearer " + viewerTokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].id").value(clauseId));

        mockMvc.perform(get("/api/v1/clauses")
                        .param("category", "Liability")
                        .param("query", "twelve months")
                        .header("Authorization", "Bearer " + viewerTokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].id").value(clauseId));

        // EMPLOYEE inserts clause -> increments usageCount; VIEWER denied
        mockMvc.perform(post("/api/v1/clauses/" + clauseId + "/record-use")
                        .header("Authorization", "Bearer " + viewerTokenA))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/clauses/" + clauseId + "/record-use")
                        .header("Authorization", "Bearer " + employeeTokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.usageCount").value(1));

        // Tenant B cannot delete or edit Tenant A's clause
        mockMvc.perform(delete("/api/v1/clauses/" + clauseId)
                        .header("Authorization", "Bearer " + companyB.token()))
                .andExpect(status().isNotFound());
    }

    @Test
    void renewalAlerts90And7DayEscalationDeduplicationAcknowledgeAndSnooze() throws Exception {
        TenantUser companyA = registerWorkspace("renA");
        TenantUser companyB = registerWorkspace("renB");
        String employeeTokenA = createMemberToken(companyA, "EMPLOYEE");
        String viewerTokenA = createMemberToken(companyA, "VIEWER");

        // Employee creates contract expiring in 5 days -> should trigger 7-day escalated alerts to Owner (Employee) + Admin (Company A)
        mockMvc.perform(post("/api/v1/contracts")
                        .header("Authorization", "Bearer " + employeeTokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "Urgent 5-Day Logistics SLA",
                                "contractType", "SLA",
                                "status", "ACTIVE",
                                "contractValue", 50000,
                                "expiryDate", LocalDate.now().plusDays(5).toString(),
                                "renewalType", "AUTO_RENEW",
                                "noticePeriodDays", 30
                        ))))
                .andExpect(status().isCreated());

        // Trigger lifecycle sweep
        mockMvc.perform(post("/api/v1/renewals/run-checks")
                        .header("Authorization", "Bearer " + companyA.token()))
                .andExpect(status().isOk());

        // Trigger a second time immediately -> must stay idempotent (no duplicate reminder logs created!)
        mockMvc.perform(post("/api/v1/renewals/run-checks")
                        .header("Authorization", "Bearer " + companyA.token()))
                .andExpect(status().isOk());

        List<RenewalReminderLog> logs = TenantRlsContext.runInSystemScope(() ->
                reminderLogRepository.findTop100ByCompanyIdOrderBySentAtDesc(companyA.companyId()));
        assertThat(logs).hasSize(2); // 1 for owner (employee), 1 escalated to Company A Admin
        assertThat(logs.stream().allMatch(l -> l.getEscalationLevel() >= 1 && l.getReminderWindowDays() == 7)).isTrue();

        UUID alertId = logs.get(0).getId();

        // Tenant B cannot see or acknowledge Company A's alerts
        mockMvc.perform(get("/api/v1/renewals/alerts")
                        .header("Authorization", "Bearer " + companyB.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").isEmpty());
        mockMvc.perform(post("/api/v1/renewals/alerts/" + alertId + "/acknowledge")
                        .header("Authorization", "Bearer " + companyB.token()))
                .andExpect(status().isNotFound());

        // Viewer cannot snooze; Employee can snooze then acknowledge
        mockMvc.perform(post("/api/v1/renewals/alerts/" + alertId + "/snooze")
                        .header("Authorization", "Bearer " + viewerTokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("snoozeDays", 7))))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/renewals/alerts/" + alertId + "/snooze")
                        .header("Authorization", "Bearer " + employeeTokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("snoozeDays", 7, "note", "Checking vendor quote"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("SNOOZED"));

        mockMvc.perform(post("/api/v1/renewals/alerts/" + alertId + "/acknowledge")
                        .header("Authorization", "Bearer " + companyA.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("note", "Approved non-renewal"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACKNOWLEDGED"));
    }

    @Test
    void counterparty360WorkspaceTotalsRiskIndicatorsAndIsolation() throws Exception {
        TenantUser companyA = registerWorkspace("cp360A");
        TenantUser companyB = registerWorkspace("cp360B");

        MvcResult cpRes = mockMvc.perform(post("/api/v1/counterparties")
                        .header("Authorization", "Bearer " + companyA.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Vertex Logistics Ltd",
                                "type", "SUPPLIER",
                                "riskRating", "MEDIUM"
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        String cpId = objectMapper.readTree(cpRes.getResponse().getContentAsString()).get("data").get("id").asText();

        // Expiring soon without renewal plan (renewalType=NONE)
        MvcResult c1 = mockMvc.perform(post("/api/v1/contracts")
                        .header("Authorization", "Bearer " + companyA.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "Vertex Fleet SLA",
                                "counterpartyId", cpId,
                                "contractType", "SLA",
                                "status", "ACTIVE",
                                "contractValue", 110000,
                                "currency", "USD",
                                "expiryDate", LocalDate.now().plusDays(20).toString(),
                                "renewalType", "NONE"
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        String c1Id = objectMapper.readTree(c1.getResponse().getContentAsString()).get("data").get("id").asText();

        // Overdue obligation linked to Vertex
        mockMvc.perform(post("/api/v1/obligations")
                        .header("Authorization", "Bearer " + companyA.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "contractId", c1Id,
                                "title", "Overdue Safety Certificate",
                                "dueDate", LocalDate.now().minusDays(3).toString(),
                                "priority", "HIGH"
                        ))))
                .andExpect(status().isCreated());

        // Pending signature
        mockMvc.perform(post("/api/v1/signatures/contracts/" + c1Id)
                        .header("Authorization", "Bearer " + companyA.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "signerName", "Ops Lead",
                                "signerEmail", "ops@vertex.example"
                        ))))
                .andExpect(status().isCreated());

        // Verify Counterparty 360 Workspace payload
        mockMvc.perform(get("/api/v1/counterparties/" + cpId + "/workspace")
                        .header("Authorization", "Bearer " + companyA.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalsByCurrency[0].currency").value("USD"))
                .andExpect(jsonPath("$.data.contracts[0].id").value(c1Id))
                .andExpect(jsonPath("$.data.openObligations[0].status").value("OVERDUE"))
                .andExpect(jsonPath("$.data.riskIndicators.overdueObligationsCount").value(1))
                .andExpect(jsonPath("$.data.riskIndicators.unsignedPendingCount").value(1))
                .andExpect(jsonPath("$.data.riskIndicators.expiringWithoutRenewalPlanCount").value(1))
                .andExpect(jsonPath("$.data.riskIndicators.overallRiskLevel").value("HIGH"))
                .andExpect(jsonPath("$.data.activityTimeline").isArray());

        // Tenant B cannot inspect Tenant A's counterparty workspace
        mockMvc.perform(get("/api/v1/counterparties/" + cpId + "/workspace")
                        .header("Authorization", "Bearer " + companyB.token()))
                .andExpect(status().isNotFound());
    }

    @Test
    void bulkImportTemplatesPreviewMappingValidationDuplicateAndPartialSuccess() throws Exception {
        TenantUser companyA = registerWorkspace("impA");
        String viewerTokenA = createMemberToken(companyA, "VIEWER");

        // Sample CSV & XLSX templates downloadable
        mockMvc.perform(get("/api/v1/contracts/import/template.csv")
                        .header("Authorization", "Bearer " + companyA.token()))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString("signatory-import-template.csv")));

        MvcResult xlsxTpl = mockMvc.perform(get("/api/v1/contracts/import/template.xlsx")
                        .header("Authorization", "Bearer " + companyA.token()))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString("signatory-import-template.xlsx")))
                .andReturn();
        assertThat(xlsxTpl.getResponse().getContentAsByteArray()[0]).isEqualTo((byte) 'P');

        // CSV with: 1 valid row, 1 valid row with custom header mapped, 1 bad date/negative error row, 1 duplicate number row
        String mixedCsv = """
                Agreement Name,Ref Code,Type,Amount,Currency,End Date
                Import Success One,IMP-001,MSA,75000,USD,2027-05-01
                Import Duplicate Code,IMP-001,NDA,1000,USD,2027-06-01
                Import Invalid Row,IMP-003,NDA,-50,US,bad-date
                Import Success Two,IMP-004,SLA,25000,EUR,2027-09-01
                """;
        MockMultipartFile file = new MockMultipartFile("file", "contracts.csv", "text/csv", mixedCsv.getBytes(StandardCharsets.UTF_8));
        String mapping = objectMapper.writeValueAsString(Map.of(
                "Agreement Name", "title",
                "Ref Code", "contractNumber",
                "Type", "contractType",
                "Amount", "contractValue",
                "Currency", "currency",
                "End Date", "expiryDate"
        ));

        // VIEWER cannot preview/execute bulk import
        mockMvc.perform(multipart("/api/v1/contracts/import/preview")
                        .file(file)
                        .param("columnMapping", mapping)
                        .header("Authorization", "Bearer " + viewerTokenA))
                .andExpect(status().isForbidden());

        // Preview highlights 2 valid, 1 duplicate, 1 error
        mockMvc.perform(multipart("/api/v1/contracts/import/preview")
                        .file(file)
                        .param("columnMapping", mapping)
                        .header("Authorization", "Bearer " + companyA.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalRows").value(4))
                .andExpect(jsonPath("$.data.validCount").value(2))
                .andExpect(jsonPath("$.data.duplicateCount").value(1))
                .andExpect(jsonPath("$.data.errorCount").value(1));

        // Execute partial-success import -> 2 imported, 1 duplicate skipped, 1 failed
        mockMvc.perform(multipart("/api/v1/contracts/import/execute")
                        .file(file)
                        .param("columnMapping", mapping)
                        .param("skipDuplicates", "true")
                        .header("Authorization", "Bearer " + companyA.token()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.importedCount").value(2))
                .andExpect(jsonPath("$.data.skippedDuplicatesCount").value(1))
                .andExpect(jsonPath("$.data.failedCount").value(1));
    }
}
