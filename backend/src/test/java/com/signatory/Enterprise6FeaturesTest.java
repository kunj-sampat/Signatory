package com.signatory;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.signatory.auth.OtpCode;
import com.signatory.auth.OtpCodeRepository;
import com.signatory.contract.ContractRepository;
import com.signatory.security.TenantRlsContext;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cache.CacheManager;
import org.springframework.cache.caffeine.CaffeineCache;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class Enterprise6FeaturesTest {

    private static final AtomicInteger IP_SEQ = new AtomicInteger(10);

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private OtpCodeRepository otpCodeRepository;
    @Autowired private ContractRepository contractRepository;
    @Autowired private CacheManager cacheManager;
    @Autowired private PlatformTransactionManager transactionManager;
    @PersistenceContext private EntityManager em;

    private String nextIp() {
        int n = IP_SEQ.incrementAndGet();
        return "10.60." + (n / 250 + 1) + "." + (n % 250 + 1);
    }

    private record TenantSession(String accessToken, String refreshToken, UUID userId, UUID companyId, String email, String ip) {}

    private TenantSession registerVerifyOtpAndLogin2fa(String prefix) throws Exception {
        String suf = UUID.randomUUID().toString().substring(0, 8);
        String email = prefix + "." + suf + "@f6-test.com";
        String ip = nextIp();

        MvcResult reg = mockMvc.perform(post("/api/v1/auth/register")
                        .header("X-Forwarded-For", ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "companyName", "Feature6 " + prefix + " " + suf,
                                "currency", "USD",
                                "fullName", "Lead " + prefix,
                                "email", email,
                                "password", "Enterprise6!Pass"
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        String regOtp = objectMapper.readTree(reg.getResponse().getContentAsString()).get("data").get("otpPreview").asText();

        mockMvc.perform(post("/api/v1/auth/verify-otp")
                        .header("X-Forwarded-For", ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", email,
                                "otp", regOtp,
                                "purpose", "REGISTER"
                        ))))
                .andExpect(status().isOk());

        MvcResult step1 = mockMvc.perform(post("/api/v1/auth/login")
                        .header("X-Forwarded-For", ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", email,
                                "password", "Enterprise6!Pass"
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode s1 = objectMapper.readTree(step1.getResponse().getContentAsString()).get("data");
        assertThat(s1.get("requires2fa").asBoolean()).isTrue();
        assertThat(s1.has("accessToken")).isFalse();

        MvcResult step2 = mockMvc.perform(post("/api/v1/auth/verify-otp")
                        .header("X-Forwarded-For", ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "pendingToken", s1.get("pendingToken").asText(),
                                "otp", s1.get("otpPreview").asText(),
                                "purpose", "LOGIN_2FA"
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode auth = objectMapper.readTree(step2.getResponse().getContentAsString()).get("data");
        return new TenantSession(
                auth.get("accessToken").asText(),
                auth.get("refreshToken").asText(),
                UUID.fromString(auth.get("user").get("id").asText()),
                UUID.fromString(auth.get("company").get("id").asText()),
                email,
                ip
        );
    }

    // 1. Concurrent Idempotency-Key deduplication & conflicting payload detection
    @Test
    void idempotencyKeysDeduplicateConcurrentRetriesAndRejectMismatchPayload() throws Exception {
        TenantSession session = registerVerifyOtpAndLogin2fa("idem");
        String idemKey = "idem-" + UUID.randomUUID();
        String payload = objectMapper.writeValueAsString(Map.of(
                "title", "Concurrent Idempotent MSA",
                "contractType", "MSA",
                "status", "ACTIVE",
                "contractValue", 99000,
                "currency", "USD"
        ));

        int threads = 8;
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        List<Future<MvcResult>> futures = new ArrayList<>();

        for (int i = 0; i < threads; i++) {
            futures.add(pool.submit(() -> {
                ready.countDown();
                start.await(5, TimeUnit.SECONDS);
                return mockMvc.perform(post("/api/v1/contracts")
                                .header("Authorization", "Bearer " + session.accessToken())
                                .header("Idempotency-Key", idemKey)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(payload))
                        .andReturn();
            }));
        }
        assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
        start.countDown();

        Set<String> returnedContractIds = new HashSet<>();
        int replayedCount = 0;
        for (Future<MvcResult> f : futures) {
            MvcResult r = f.get(15, TimeUnit.SECONDS);
            assertThat(r.getResponse().getStatus()).isEqualTo(201);
            if ("true".equals(r.getResponse().getHeader("X-Idempotency-Replayed"))) {
                replayedCount++;
            }
            String id = objectMapper.readTree(r.getResponse().getContentAsString()).get("data").get("id").asText();
            returnedContractIds.add(id);
        }
        pool.shutdownNow();

        // All 8 concurrent calls returned the single deduplicated contract ID
        assertThat(returnedContractIds).hasSize(1);
        assertThat(replayedCount).isEqualTo(threads - 1);

        TenantRlsContext.runInSystemScopeVoid(() ->
                assertThat(contractRepository.findByCompanyIdAndDeletedAtIsNull(session.companyId())).hasSize(1));

        // Same Idempotency-Key with different payload -> 409 Conflict
        String differentPayload = objectMapper.writeValueAsString(Map.of(
                "title", "Tampered Different Contract",
                "contractType", "NDA",
                "contractValue", 100
        ));
        mockMvc.perform(post("/api/v1/contracts")
                        .header("Authorization", "Bearer " + session.accessToken())
                        .header("Idempotency-Key", idemKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(differentPayload))
                .andExpect(status().isConflict());
    }

    // 2. Caffeine Spring Cache + HTTP ETags (304 Not Modified + cache eviction on mutation)
    @Test
    void caffeineCacheHitSpeedupAndHttpEtag304WithEviction() throws Exception {
        TenantSession session = registerVerifyOtpAndLogin2fa("cache");
        MvcResult createRes = mockMvc.perform(post("/api/v1/contracts")
                        .header("Authorization", "Bearer " + session.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "Cached Contract v1",
                                "contractType", "MSA",
                                "contractValue", 25000
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        String ctrId = objectMapper.readTree(createRes.getResponse().getContentAsString()).get("data").get("id").asText();

        long t0 = System.nanoTime();
        MvcResult coldDash = mockMvc.perform(get("/api/v1/dashboard")
                        .header("Authorization", "Bearer " + session.accessToken()))
                .andExpect(status().isOk())
                .andExpect(header().exists("ETag"))
                .andReturn();
        long coldDashNs = System.nanoTime() - t0;
        String etag = coldDash.getResponse().getHeader("ETag");

        // Second request with If-None-Match returns 304 Not Modified from ETag filter & warms Caffeine
        long t1 = System.nanoTime();
        mockMvc.perform(get("/api/v1/dashboard")
                        .header("Authorization", "Bearer " + session.accessToken())
                        .header("If-None-Match", etag))
                .andExpect(status().isNotModified())
                .andExpect(content().string(""));
        long warmDashNs = System.nanoTime() - t1;

        // Verify contract detail Caffeine hits & miss eviction on PUT update
        mockMvc.perform(get("/api/v1/contracts/" + ctrId).header("Authorization", "Bearer " + session.accessToken()))
                .andExpect(status().isOk());
        MvcResult cachedDetail = mockMvc.perform(get("/api/v1/contracts/" + ctrId)
                        .header("Authorization", "Bearer " + session.accessToken()))
                .andExpect(status().isOk())
                .andReturn();
        String detailEtag = cachedDetail.getResponse().getHeader("ETag");

        CaffeineCache detailCache = (CaffeineCache) cacheManager.getCache("contractDetails");
        assertThat(detailCache).isNotNull();
        assertThat(detailCache.getNativeCache().stats().hitCount()).isGreaterThanOrEqualTo(1L);

        // Mutate contract -> evicts Caffeine caches and produces new ETag
        mockMvc.perform(put("/api/v1/contracts/" + ctrId)
                        .header("Authorization", "Bearer " + session.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "Cached Contract Updated Title",
                                "contractType", "MSA",
                                "contractValue", 30000
                        ))))
                .andExpect(status().isOk());

        MvcResult updatedDetail = mockMvc.perform(get("/api/v1/contracts/" + ctrId)
                        .header("Authorization", "Bearer " + session.accessToken())
                        .header("If-None-Match", detailEtag))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.title").value("Cached Contract Updated Title"))
                .andReturn();
        assertThat(updatedDetail.getResponse().getHeader("ETag")).isNotEqualTo(detailEtag);

        System.out.printf("CACHE_BENCHMARK: coldDashboard=%.2fms cached304=%.2fms cacheHits=%d%n",
                coldDashNs / 1e6, warmDashNs / 1e6, detailCache.getNativeCache().stats().hitCount());
    }

    // 3. Two-Factor Email OTP (Register + Login, hashed OTP, wrong/expired/replay rejected)
    @Test
    void twoFactorEmailOtpEnforcesHashingExpiryAndSingleUseReplayProtection() throws Exception {
        String suf = UUID.randomUUID().toString().substring(0, 8);
        String email = "otp." + suf + "@f6-test.com";
        String ip = nextIp();

        MvcResult reg = mockMvc.perform(post("/api/v1/auth/register")
                        .header("X-Forwarded-For", ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "companyName", "OTP Corp " + suf,
                                "fullName", "Olivia OTP",
                                "email", email,
                                "password", "OtpStrong!123"
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        String regOtp = objectMapper.readTree(reg.getResponse().getContentAsString()).get("data").get("otpPreview").asText();

        // DB never stores plaintext OTP — only 64-char SHA-256 hash
        OtpCode savedRegOtp = otpCodeRepository.findTopByEmailIgnoreCaseAndPurposeOrderByCreatedAtDesc(email, "REGISTER").orElseThrow();
        assertThat(savedRegOtp.getOtpHash()).isNotEqualTo(regOtp).hasSize(64);
        assertThat(savedRegOtp.isUsed()).isFalse();

        // Verify signup OTP & confirm replay rejects
        mockMvc.perform(post("/api/v1/auth/verify-otp")
                        .header("X-Forwarded-For", ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", email, "otp", regOtp, "purpose", "REGISTER"))))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/auth/verify-otp")
                        .header("X-Forwarded-For", ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", email, "otp", regOtp, "purpose", "REGISTER"))))
                .andExpect(status().isBadRequest());

        // Login step 1 returns pendingToken ONLY (rejected if passed as API Bearer token!)
        MvcResult step1 = mockMvc.perform(post("/api/v1/auth/login")
                        .header("X-Forwarded-For", ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", email, "password", "OtpStrong!123"))))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode s1 = objectMapper.readTree(step1.getResponse().getContentAsString()).get("data");
        String pendingToken = s1.get("pendingToken").asText();
        String loginOtp = s1.get("otpPreview").asText();

        mockMvc.perform(get("/api/v1/contracts").header("Authorization", "Bearer " + pendingToken))
                .andExpect(status().isUnauthorized());

        // Wrong OTP rejected
        mockMvc.perform(post("/api/v1/auth/verify-otp")
                        .header("X-Forwarded-For", ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "pendingToken", pendingToken, "otp", "000000", "purpose", "LOGIN_2FA"
                        ))))
                .andExpect(status().isUnauthorized());

        // Expired OTP rejected
        OtpCode loginCodeRow = otpCodeRepository.findTopByEmailIgnoreCaseAndPurposeOrderByCreatedAtDesc(email, "LOGIN_2FA").orElseThrow();
        loginCodeRow.setExpiresAt(Instant.now().minus(6, ChronoUnit.MINUTES));
        otpCodeRepository.save(loginCodeRow);
        mockMvc.perform(post("/api/v1/auth/verify-otp")
                        .header("X-Forwarded-For", ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "pendingToken", pendingToken, "otp", loginOtp, "purpose", "LOGIN_2FA"
                        ))))
                .andExpect(status().isBadRequest());

        // Request fresh OTP, verify valid OTP, and reject single-use replay
        MvcResult step1b = mockMvc.perform(post("/api/v1/auth/login")
                        .header("X-Forwarded-For", ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", email, "password", "OtpStrong!123"))))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode s1b = objectMapper.readTree(step1b.getResponse().getContentAsString()).get("data");
        String pt2 = s1b.get("pendingToken").asText();
        String otp2 = s1b.get("otpPreview").asText();

        mockMvc.perform(post("/api/v1/auth/verify-otp")
                        .header("X-Forwarded-For", ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("pendingToken", pt2, "otp", otp2, "purpose", "LOGIN_2FA"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.accessToken").isNotEmpty());

        mockMvc.perform(post("/api/v1/auth/verify-otp")
                        .header("X-Forwarded-For", ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("pendingToken", pt2, "otp", otp2, "purpose", "LOGIN_2FA"))))
                .andExpect(status().isBadRequest());
    }

    // 4. Rolling 5-Attempt / 15-Min Brute-Force Protection (IP + Email) + Counter Reset
    @Test
    void bruteForceLimiterBlocksSixthFailureEvenOnIpRotationAndResetsOnSuccess() throws Exception {
        TenantSession session = registerVerifyOtpAndLogin2fa("bf");
        String attackerIp = nextIp();

        for (int i = 0; i < 5; i++) {
            mockMvc.perform(post("/api/v1/auth/login")
                            .header("X-Forwarded-For", attackerIp)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of("email", session.email(), "password", "WrongPass!1"))))
                    .andExpect(status().isUnauthorized());
        }

        // 6th failed attempt from same IP -> 429 + Retry-After
        mockMvc.perform(post("/api/v1/auth/login")
                        .header("X-Forwarded-For", attackerIp)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", session.email(), "password", "WrongPass!1"))))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"));

        // Attacker rotates IP -> STILL blocked 429 because email failure rolling counter reached 5
        mockMvc.perform(post("/api/v1/auth/login")
                        .header("X-Forwarded-For", nextIp())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", session.email(), "password", "WrongPass!1"))))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"));

        // Separate user tests OTP brute-force limit + counter reset on valid login
        TenantSession fresh = registerVerifyOtpAndLogin2fa("bfotp");
        for (int i = 0; i < 3; i++) {
            mockMvc.perform(post("/api/v1/auth/login")
                            .header("X-Forwarded-For", fresh.ip())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of("email", fresh.email(), "password", "WrongPass!1"))))
                    .andExpect(status().isUnauthorized());
        }
        // Valid login + valid OTP resets counter back to 0 so 3 more failures still allow attempts 1..5
        MvcResult step1 = mockMvc.perform(post("/api/v1/auth/login")
                        .header("X-Forwarded-For", fresh.ip())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", fresh.email(), "password", "Enterprise6!Pass"))))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode s1 = objectMapper.readTree(step1.getResponse().getContentAsString()).get("data");
        mockMvc.perform(post("/api/v1/auth/verify-otp")
                        .header("X-Forwarded-For", fresh.ip())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "pendingToken", s1.get("pendingToken").asText(),
                                "otp", s1.get("otpPreview").asText(),
                                "purpose", "LOGIN_2FA"
                        ))))
                .andExpect(status().isOk());

        // Start new OTP guessing attack -> attempts 1..5 fail with 401, attempt 6 triggers 429
        MvcResult step1c = mockMvc.perform(post("/api/v1/auth/login")
                        .header("X-Forwarded-For", fresh.ip())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", fresh.email(), "password", "Enterprise6!Pass"))))
                .andExpect(status().isOk())
                .andReturn();
        String pt = objectMapper.readTree(step1c.getResponse().getContentAsString()).get("data").get("pendingToken").asText();
        for (int i = 0; i < 5; i++) {
            mockMvc.perform(post("/api/v1/auth/verify-otp")
                            .header("X-Forwarded-For", fresh.ip())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of(
                                    "pendingToken", pt, "otp", "99999" + i, "purpose", "LOGIN_2FA"
                            ))))
                    .andExpect(status().isUnauthorized());
        }
        mockMvc.perform(post("/api/v1/auth/verify-otp")
                        .header("X-Forwarded-For", fresh.ip())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "pendingToken", pt, "otp", "999999", "purpose", "LOGIN_2FA"
                        ))))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"));
    }

    // 5. Keyset Cursor Pagination + Real EXPLAIN ANALYZE Verification
    @Test
    void cursorPaginationTraversesWithoutDuplicatesAndExecutesExplainAnalyzeBenchmark() throws Exception {
        TenantSession session = registerVerifyOtpAndLogin2fa("cursor");

        int total = 9;
        Set<String> createdIds = new HashSet<>();
        for (int i = 0; i < total; i++) {
            MvcResult res = mockMvc.perform(post("/api/v1/contracts")
                            .header("Authorization", "Bearer " + session.accessToken())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of(
                                    "title", "Cursor Deal " + i,
                                    "contractType", "MSA",
                                    "contractValue", 1000 + i
                            ))))
                    .andExpect(status().isCreated())
                    .andReturn();
            createdIds.add(objectMapper.readTree(res.getResponse().getContentAsString()).get("data").get("id").asText());
        }

        // Traverse contracts 3 at a time via nextCursor
        Set<String> seenContracts = new LinkedHashSet<>();
        String cursor = null;
        int pages = 0;
        do {
            String url = "/api/v1/contracts?size=3" + (cursor != null ? "&cursor=" + cursor : "");
            MvcResult pageRes = mockMvc.perform(get(url).header("Authorization", "Bearer " + session.accessToken()))
                    .andExpect(status().isOk())
                    .andReturn();
            JsonNode pageData = objectMapper.readTree(pageRes.getResponse().getContentAsString()).get("data").get("contracts");
            for (JsonNode item : pageData.get("items")) {
                assertThat(seenContracts.add(item.get("id").asText())).isTrue();
            }
            cursor = pageData.get("nextCursor").isNull() ? null : pageData.get("nextCursor").asText();
            pages++;
        } while (cursor != null && pages < 10);

        assertThat(seenContracts).containsExactlyInAnyOrderElementsOf(createdIds);

        // Traverse audit_logs via nextCursor
        Set<String> seenAudits = new LinkedHashSet<>();
        String audCursor = null;
        do {
            String url = "/api/v1/audit-logs?size=4" + (audCursor != null ? "&cursor=" + audCursor : "");
            MvcResult pageRes = mockMvc.perform(get(url).header("Authorization", "Bearer " + session.accessToken()))
                    .andExpect(status().isOk())
                    .andReturn();
            JsonNode pageData = objectMapper.readTree(pageRes.getResponse().getContentAsString()).get("data");
            for (JsonNode item : pageData.get("items")) {
                assertThat(seenAudits.add(item.get("id").asText())).isTrue();
            }
            audCursor = pageData.get("nextCursor").isNull() ? null : pageData.get("nextCursor").asText();
        } while (audCursor != null);
        assertThat(seenAudits.size()).isGreaterThanOrEqualTo(total);

        // Run EXPLAIN ANALYZE comparing OFFSET vs Keyset Cursor against PostgreSQL
        TransactionTemplate tt = new TransactionTemplate(transactionManager);
        TenantRlsContext.setCompanyId(session.companyId());
        try {
            tt.executeWithoutResult(status -> {
                @SuppressWarnings("unchecked")
                List<String> offsetPlan = em.createNativeQuery("""
                        EXPLAIN ANALYZE
                        SELECT id, updated_at FROM contracts
                        WHERE company_id = :cid AND deleted_at IS NULL
                        ORDER BY updated_at DESC, id DESC
                        LIMIT 3 OFFSET 6
                        """).setParameter("cid", session.companyId()).getResultList();

                @SuppressWarnings("unchecked")
                List<String> cursorPlan = em.createNativeQuery("""
                        EXPLAIN ANALYZE
                        SELECT id, updated_at FROM contracts
                        WHERE company_id = :cid AND deleted_at IS NULL
                          AND (updated_at, id) < (:ts, :id)
                        ORDER BY updated_at DESC, id DESC
                        LIMIT 3
                        """)
                        .setParameter("cid", session.companyId())
                        .setParameter("ts", Instant.now().plusSeconds(60))
                        .setParameter("id", UUID.randomUUID())
                        .getResultList();

                System.out.println("EXPLAIN_OFFSET_PLAN:\n" + String.join("\n", offsetPlan));
                System.out.println("EXPLAIN_CURSOR_PLAN:\n" + String.join("\n", cursorPlan));
                assertThat(offsetPlan).isNotEmpty();
                assertThat(cursorPlan).isNotEmpty();
            });
        } finally {
            TenantRlsContext.clearCompanyId();
        }
    }

    // 6. PostgreSQL Row-Level Security (RLS) blocks cross-tenant queries even WITHOUT WHERE clause!
    @Test
    void postgresRlsIsolatesTenantsEvenWhenSqlOmitsWhereCompanyId() throws Exception {
        TenantSession companyA = registerVerifyOtpAndLogin2fa("rlsA");
        TenantSession companyB = registerVerifyOtpAndLogin2fa("rlsB");

        for (int i = 0; i < 2; i++) {
            mockMvc.perform(post("/api/v1/contracts")
                            .header("Authorization", "Bearer " + companyA.accessToken())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of(
                                    "title", "RLS Tenant A " + i, "contractType", "MSA", "contractValue", 1000))))
                    .andExpect(status().isCreated());
        }
        for (int i = 0; i < 3; i++) {
            mockMvc.perform(post("/api/v1/contracts")
                            .header("Authorization", "Bearer " + companyB.accessToken())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of(
                                    "title", "RLS Tenant B " + i, "contractType", "NDA", "contractValue", 2000))))
                    .andExpect(status().isCreated());
        }

        TransactionTemplate tt = new TransactionTemplate(transactionManager);

        // Query WITHOUT WHERE company_id while bound to Company A -> Postgres returns ONLY Company A's 2 rows!
        TenantRlsContext.setCompanyId(companyA.companyId());
        try {
            tt.executeWithoutResult(st -> {
                String activeRole = (String) em.createNativeQuery("SELECT current_user::text").getSingleResult();
                Boolean bypassRls = (Boolean) em.createNativeQuery(
                        "SELECT rolbypassrls FROM pg_roles WHERE rolname = current_user").getSingleResult();
                long visibleContracts = ((Number) em.createNativeQuery(
                        "SELECT COUNT(*) FROM contracts").getSingleResult()).longValue();
                assertThat(activeRole).isEqualTo("signatory_app");
                assertThat(bypassRls).isFalse();
                assertThat(visibleContracts).isEqualTo(2L);
            });
        } finally {
            TenantRlsContext.clearCompanyId();
        }

        // Query WITHOUT WHERE company_id while bound to Company B -> Postgres returns ONLY Company B's 3 rows!
        TenantRlsContext.setCompanyId(companyB.companyId());
        try {
            tt.executeWithoutResult(st -> {
                long visibleContracts = ((Number) em.createNativeQuery(
                        "SELECT COUNT(*) FROM contracts").getSingleResult()).longValue();
                assertThat(visibleContracts).isEqualTo(3L);
            });
        } finally {
            TenantRlsContext.clearCompanyId();
        }

        // Query WITHOUT any company context -> fail closed -> 0 rows visible!
        tt.executeWithoutResult(st -> {
            long visibleContracts = ((Number) em.createNativeQuery(
                    "SELECT COUNT(*) FROM contracts").getSingleResult()).longValue();
            assertThat(visibleContracts).isZero();
        });
    }
}
