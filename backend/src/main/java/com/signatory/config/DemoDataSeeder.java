package com.signatory.config;

import com.signatory.approval.ApprovalHistory;
import com.signatory.approval.ApprovalHistoryRepository;
import com.signatory.approval.ContractApproval;
import com.signatory.approval.ContractApprovalRepository;
import com.signatory.audit.AuditLogService;
import com.signatory.contract.Contract;
import com.signatory.contract.ContractComment;
import com.signatory.contract.ContractCommentRepository;
import com.signatory.contract.ContractRepository;
import com.signatory.contract.ContractVersion;
import com.signatory.contract.ContractVersionRepository;
import com.signatory.counterparty.Counterparty;
import com.signatory.counterparty.CounterpartyRepository;
import com.signatory.notification.NotificationService;
import com.signatory.obligation.Obligation;
import com.signatory.obligation.ObligationRepository;
import com.signatory.security.JwtService;
import com.signatory.security.SystemRlsScope;
import com.signatory.signature.SignatureRequest;
import com.signatory.signature.SignatureRequestRepository;
import com.signatory.storage.FileStorageService;
import com.signatory.template.ClauseLibraryItem;
import com.signatory.template.ClauseLibraryRepository;
import com.signatory.template.ContractTemplate;
import com.signatory.template.ContractTemplateRepository;
import com.signatory.workspace.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Seeds a realistic, idempotent demo workspace ("Northbridge Holdings") on startup
 * when app.demo.seed-enabled=true and the demo admin account does not yet exist.
 */
@Component
public class DemoDataSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DemoDataSeeder.class);

    private final AppProperties properties;
    private final CompanyRepository companyRepository;
    private final UserAccountRepository userRepository;
    private final SavedViewRepository savedViewRepository;
    private final CounterpartyRepository counterpartyRepository;
    private final ContractRepository contractRepository;
    private final ContractVersionRepository versionRepository;
    private final ContractApprovalRepository approvalRepository;
    private final ApprovalHistoryRepository historyRepository;
    private final ObligationRepository obligationRepository;
    private final NotificationService notificationService;
    private final AuditLogService auditLogService;
    private final FileStorageService storageService;
    private final PasswordEncoder passwordEncoder;
    private final ContractTemplateRepository templateRepository;
    private final ClauseLibraryRepository clauseRepository;
    private final SignatureRequestRepository signatureRepository;
    private final ContractCommentRepository commentRepository;

    public DemoDataSeeder(
            AppProperties properties,
            CompanyRepository companyRepository,
            UserAccountRepository userRepository,
            SavedViewRepository savedViewRepository,
            CounterpartyRepository counterpartyRepository,
            ContractRepository contractRepository,
            ContractVersionRepository versionRepository,
            ContractApprovalRepository approvalRepository,
            ApprovalHistoryRepository historyRepository,
            ObligationRepository obligationRepository,
            NotificationService notificationService,
            AuditLogService auditLogService,
            FileStorageService storageService,
            PasswordEncoder passwordEncoder,
            ContractTemplateRepository templateRepository,
            ClauseLibraryRepository clauseRepository,
            SignatureRequestRepository signatureRepository,
            ContractCommentRepository commentRepository
    ) {
        this.properties = properties;
        this.companyRepository = companyRepository;
        this.userRepository = userRepository;
        this.savedViewRepository = savedViewRepository;
        this.counterpartyRepository = counterpartyRepository;
        this.contractRepository = contractRepository;
        this.versionRepository = versionRepository;
        this.approvalRepository = approvalRepository;
        this.historyRepository = historyRepository;
        this.obligationRepository = obligationRepository;
        this.notificationService = notificationService;
        this.auditLogService = auditLogService;
        this.storageService = storageService;
        this.passwordEncoder = passwordEncoder;
        this.templateRepository = templateRepository;
        this.clauseRepository = clauseRepository;
        this.signatureRepository = signatureRepository;
        this.commentRepository = commentRepository;
    }

    @Override
    @SystemRlsScope
    @Transactional
    public void run(ApplicationArguments args) {
        if (!properties.demo().seedEnabled()) {
            return;
        }
        UserAccount existingAdmin = userRepository.findByEmailIgnoreCase("admin@signatory.demo").orElse(null);
        if (existingAdmin != null) {
            seedRichEnterpriseFixtures(existingAdmin.getCompanyId(), existingAdmin);
            return;
        }

        log.info("Seeding Signatory demo workspace (Northbridge Holdings)...");
        String demoPasswordHash = passwordEncoder.encode("SignatoryDemo!1");
        Instant now = Instant.now();
        LocalDate today = LocalDate.now();

        Company company = new Company();
        company.setName("Northbridge Holdings");
        company.setSlug("northbridge-holdings");
        company.setIndustry("Enterprise Infrastructure & Services");
        company.setDefaultCurrency("USD");
        company.setDefaultNoticeDays(30);
        companyRepository.save(company);
        UUID cid = company.getId();

        UserAccount admin = createUser(cid, "admin@signatory.demo", "Nizam Rahman", "VP Operations", "ADMIN", demoPasswordHash, now);
        UserAccount legal = createUser(cid, "legal@signatory.demo", "Lucy Hart", "Head of Legal", "LEGAL_MANAGER", demoPasswordHash, now);
        UserAccount approver = createUser(cid, "approver@signatory.demo", "Odile Marlowe", "Finance Director", "APPROVER", demoPasswordHash, now);
        UserAccount employee = createUser(cid, "employee@signatory.demo", "Emrys Penvose", "Procurement Lead", "EMPLOYEE", demoPasswordHash, now);
        createUser(cid, "viewer@signatory.demo", "Clemency Quayle", "Compliance Auditor", "VIEWER", demoPasswordHash, now);

        seedViews(cid, admin.getId());

        Counterparty cp1 = createCounterparty(cid, admin.getId(), "Greyfriar Environmental", "SUPPLIER", "LOW", "Marcus Vance", "mvance@greyfriar.example", "United Kingdom");
        Counterparty cp2 = createCounterparty(cid, admin.getId(), "Kestle Cloud Systems", "VENDOR", "MEDIUM", "Priya Nair", "priya@kestlecloud.example", "United States");
        Counterparty cp3 = createCounterparty(cid, admin.getId(), "Lydcott Logistics Group", "PARTNER", "LOW", "Hannah Cole", "hcole@lydcott.example", "United Kingdom");
        Counterparty cp4 = createCounterparty(cid, admin.getId(), "Ambermoor Care Partnership", "CLIENT", "HIGH", "David Brooks", "dbrooks@ambermoor.example", "Canada");

        Contract c1 = createContract(cid, admin.getId(), cp2.getId(), "CTR-2026-101",
                "Enterprise Cloud Infrastructure MSA", "MSA", "ACTIVE", new BigDecimal("420000.00"),
                today.minusMonths(8), today.plusMonths(4), today.minusMonths(8), "AUTO_RENEW", 30, "IT Infrastructure",
                "Core cloud compute, storage, and 99.95% uptime SLA commitment.");
        attachDocVersion(cid, c1, 1, admin.getId(), "kestle-msa-v1.txt", "Initial executed draft",
                "MASTER SERVICES AGREEMENT\n1. Term: 12 months from effective date.\n2. Service Availability SLA: 99.9% monthly uptime.\n3. Payment Terms: Net 30 days from invoice.\n4. Liability Cap: 12 months fees paid.\n5. Governing Law: State of Delaware.");
        attachDocVersion(cid, c1, 2, legal.getId(), "kestle-msa-v2.txt", "Upgraded SLA and extended 45-day notice period",
                "MASTER SERVICES AGREEMENT\n1. Term: 12 months from effective date with auto-renewal.\n2. Service Availability SLA: 99.95% monthly uptime with service credits.\n3. Payment Terms: Net 30 days from invoice.\n4. Liability Cap: 24 months fees paid.\n5. Data Processing: SOC2 Type II annual certification required.\n6. Governing Law: State of Delaware.");

        Contract c2 = createContract(cid, legal.getId(), cp1.getId(), "CTR-2026-102",
                "Regional Waste & Sustainability Services", "VENDOR_AGREEMENT", "EXPIRING_SOON", new BigDecimal("185000.00"),
                today.minusMonths(11), today.plusDays(18), today.minusMonths(11), "MANUAL", 30, "Facilities",
                "Multi-site sustainability compliance and waste collection agreement.");
        attachDocVersion(cid, c2, 1, legal.getId(), "greyfriar-vendor-v1.txt", "Executed vendor agreement",
                "VENDOR SERVICES AGREEMENT\n1. Scope: Regional facilities waste management.\n2. Notice Period: 30 days prior to expiry.\n3. Quarterly ESG reporting due 15 days post quarter-end.");

        Contract c3 = createContract(cid, employee.getId(), cp3.getId(), "CTR-2026-103",
                "Fleet & Distribution Call-Off SOW", "SOW", "PENDING_APPROVAL", new BigDecimal("96000.00"),
                today.plusDays(5), today.plusMonths(12), null, "MANUAL", 30, "Operations",
                "Statement of work for Q1–Q4 regional distribution routes.");
        attachDocVersion(cid, c3, 1, employee.getId(), "lydcott-sow-v1.txt", "Submitted for finance & legal approval",
                "STATEMENT OF WORK - LYDCOTT LOGISTICS\n1. Routes: North and Midlands distribution hubs.\n2. Rate Card: Fixed $8,000 monthly retainer plus mileage.\n3. Insurance: $5M commercial liability coverage.");

        Contract c4 = createContract(cid, admin.getId(), cp4.getId(), "CTR-2026-104",
                "Managed Data Hosting & Analytics SLA", "SLA", "EXPIRED", new BigDecimal("64000.00"),
                today.minusMonths(14), today.minusDays(10), today.minusMonths(14), "MANUAL", 30, "Client Delivery",
                "Legacy client SLA awaiting formal renewal addendum.");

        Contract c5 = createContract(cid, legal.getId(), null, "CTR-2026-105",
                "Mutual Non-Disclosure Template (2026)", "NDA", "DRAFT", new BigDecimal("0.00"),
                today, null, null, "NONE", 15, "Legal",
                "Draft mutual NDA awaiting counterparty assignment and expiry term.");

        // Approvals
        ContractApproval pendingApp = new ContractApproval();
        pendingApp.setCompanyId(cid);
        pendingApp.setContractId(c3.getId());
        pendingApp.setVersionId(c3.getCurrentVersionId());
        pendingApp.setApproverId(approver.getId());
        pendingApp.setAssignedBy(employee.getId());
        pendingApp.setSequenceOrder(1);
        pendingApp.setStatus("PENDING");
        pendingApp.setDueDate(today.plusDays(3));
        pendingApp.setNotifiedAt(now);
        approvalRepository.save(pendingApp);

        ContractApproval doneApp = new ContractApproval();
        doneApp.setCompanyId(cid);
        doneApp.setContractId(c1.getId());
        doneApp.setVersionId(c1.getCurrentVersionId());
        doneApp.setApproverId(legal.getId());
        doneApp.setAssignedBy(admin.getId());
        doneApp.setSequenceOrder(1);
        doneApp.setStatus("APPROVED");
        doneApp.setDueDate(today.minusDays(4));
        doneApp.setDecisionComment("Approved updated SLA credits and SOC2 clause.");
        doneApp.setDecidedAt(now.minusSeconds(86400L * 2));
        approvalRepository.save(doneApp);

        recordApprovalHistory(cid, c3.getId(), pendingApp.getId(), employee.getId(), "ASSIGNED", "Assigned to Odile Marlowe for budget sign-off.");
        recordApprovalHistory(cid, c1.getId(), doneApp.getId(), legal.getId(), "APPROVED", "Approved updated SLA credits and SOC2 clause.");

        // Obligations
        createObligation(cid, c1.getId(), "Deliver Q4 SOC2 Type II Attestation", "COMPLIANCE", "HIGH", legal.getId(), admin.getId(), today.plusDays(4), "IN_PROGRESS", 65, null);
        createObligation(cid, c2.getId(), "Issue 30-day renewal notice or non-renewal letter", "REPORTING", "CRITICAL", admin.getId(), legal.getId(), today.minusDays(2), "OVERDUE", 25, null);
        createObligation(cid, c1.getId(), "Quarterly SLA uptime review", "SLA", "MEDIUM", employee.getId(), admin.getId(), today.minusDays(1), "COMPLETED", 100, now.minusSeconds(86400L));
        createObligation(cid, c3.getId(), "Verify $5M fleet insurance certificate", "COMPLIANCE", "HIGH", approver.getId(), employee.getId(), today.plusDays(6), "OPEN", 0, null);
        createObligation(cid, c4.getId(), "Confirm client renewal or closeout invoice", "PAYMENT", "MEDIUM", admin.getId(), legal.getId(), today.minusDays(5), "OVERDUE", 40, null);

        notificationService.notifyUser(cid, admin.getId(), "RENEWAL", "Renewal notice window open: CTR-2026-102",
                "Regional Waste & Sustainability Services expires in 18 days.", "CONTRACT", c2.getId());
        notificationService.notifyUser(cid, approver.getId(), "APPROVAL", "Approval requested: CTR-2026-103",
                "Emrys Penvose assigned Fleet & Distribution Call-Off SOW for your review.", "CONTRACT", c3.getId());

        auditLogService.record(cid, admin.getId(), admin.getEmail(), admin.getFullName(),
                "DEMO_WORKSPACE_SEEDED", "COMPANY", cid, company.getName(), Map.of("contracts", 5, "users", 5));

        seedRichEnterpriseFixtures(cid, admin);
        log.info("Demo workspace seeded. Login with admin@signatory.demo / SignatoryDemo!1");
    }

    private void seedRichEnterpriseFixtures(UUID cid, UserAccount admin) {
        Instant now = Instant.now();
        UserAccount legal = userRepository.findByEmailIgnoreCase("legal@signatory.demo").orElse(admin);
        UserAccount approver = userRepository.findByEmailIgnoreCase("approver@signatory.demo").orElse(admin);

        if (!templateRepository.existsByCompanyId(cid)) {
            ContractTemplate t1 = new ContractTemplate();
            t1.setCompanyId(cid);
            t1.setName("Enterprise Cloud MSA (Standard)");
            t1.setContractType("MSA");
            t1.setDescription("Standard master services agreement with 99.95% SLA, annual liability cap, and mutual indemnification.");
            t1.setDefaultNoticeDays(45);
            t1.setDefaultValue(new BigDecimal("180000.00"));
            t1.setDefaultCurrency("USD");
            t1.setBodyTemplate("MASTER SERVICES AGREEMENT\nPrepared for: {{party_name}}\nEffective: {{effective_date}}\nContract Value: {{currency}} {{contract_value}}\nNotice Period: {{notice_days}} days\n\n1. Services & SLA: Vendor guarantees 99.95% monthly platform availability.\n2. Fees & Payment: Invoices payable Net 30 from receipt.\n3. Governing Law: State of Delaware.");
            t1.setVariables(List.of("party_name", "effective_date", "contract_value", "currency", "notice_days"));
            t1.setCreatedBy(legal.getId());

            ContractTemplate t2 = new ContractTemplate();
            t2.setCompanyId(cid);
            t2.setName("Mutual Non-Disclosure Agreement");
            t2.setContractType("NDA");
            t2.setDescription("Two-way confidentiality agreement with 3-year survival period.");
            t2.setDefaultNoticeDays(30);
            t2.setDefaultValue(BigDecimal.ZERO);
            t2.setDefaultCurrency("USD");
            t2.setBodyTemplate("MUTUAL NON-DISCLOSURE AGREEMENT\nBetween Northbridge Holdings and {{party_name}}\nEffective: {{effective_date}}\n\n1. Confidential Information: Strictly protected for 36 months.\n2. Permitted Use: Solely for evaluating the proposed commercial relationship.");
            t2.setVariables(List.of("party_name", "effective_date"));
            t2.setCreatedBy(legal.getId());

            ContractTemplate t3 = new ContractTemplate();
            t3.setCompanyId(cid);
            t3.setName("Vendor Data Processing Addendum");
            t3.setContractType("VENDOR_AGREEMENT");
            t3.setDescription("GDPR & SOC2-aligned security schedule for sub-processors.");
            t3.setDefaultNoticeDays(60);
            t3.setDefaultValue(new BigDecimal("50000.00"));
            t3.setDefaultCurrency("USD");
            t3.setBodyTemplate("DATA PROCESSING ADDENDUM\nProcessor: {{party_name}}\nEffective: {{effective_date}}\nValue Cap: {{currency}} {{contract_value}}\n\n1. Security Controls: Processor maintains SOC2 Type II certification and AES-256 encryption.\n2. Breach Notification: Within 48 hours of discovery.");
            t3.setVariables(List.of("party_name", "effective_date", "contract_value", "currency"));
            t3.setCreatedBy(legal.getId());

            templateRepository.saveAll(List.of(t1, t2, t3));
        }

        if (!clauseRepository.existsByCompanyId(cid)) {
            ClauseLibraryItem cl1 = createClause(cid, legal.getId(), "Mutual Limitation of Liability (12M Fees)", "LIABILITY", "HIGH",
                    "Except for confidentiality breaches or indemnification claims, each party's aggregate liability shall not exceed twelve (12) months of fees paid prior to the claim.",
                    "Super-cap of 24 months fees for data protection or IP infringement.", "Require General Counsel sign-off before waiving liability cap.", 14, now);
            ClauseLibraryItem cl2 = createClause(cid, legal.getId(), "SOC2 & Breach Notification Covenant", "DATA_PROTECTION", "HIGH",
                    "Vendor shall maintain annual SOC2 Type II attestation and notify Customer without undue delay and within 48 hours upon confirming any security incident.",
                    "ISO 27001 certification acceptable for EU/UK suppliers.", "Mandatory for all SaaS and hosted vendors handling customer records.", 9, now);
            ClauseLibraryItem cl3 = createClause(cid, legal.getId(), "Standard Termination for Convenience", "TERMINATION", "MEDIUM",
                    "Either party may terminate this Agreement for convenience upon providing written notice matching the designated notice period prior to renewal.",
                    "90-day termination notice for strategic infrastructure providers.", "Check auto-renewal cutoff before approving.", 11, now);
            ClauseLibraryItem cl4 = createClause(cid, legal.getId(), "Net 30 Commercial Payment Terms", "PAYMENT", "LOW",
                    "Customer shall remit undisputed invoice amounts within thirty (30) calendar days of invoice date; disputed amounts must be notified within 10 business days.",
                    "Net 45 permitted for enterprise procurement orders.", "Finance standard.", 19, now);
            ClauseLibraryItem cl5 = createClause(cid, legal.getId(), "Mutual Confidentiality Survival (3 Years)", "CONFIDENTIALITY", "LOW",
                    "All Confidential Information disclosed hereunder shall remain protected for three (3) years following expiration or termination of this Agreement.",
                    null, "Do not reduce below 2 years.", 16, now);

            clauseRepository.saveAll(List.of(cl1, cl2, cl3, cl4, cl5));
        }

        if (!signatureRepository.existsByCompanyId(cid) || !commentRepository.existsByCompanyId(cid)) {
            List<Contract> demoContracts = contractRepository.findByCompanyIdAndDeletedAtIsNull(cid);
            Contract activeContract = demoContracts.stream().filter(c -> "CTR-2026-101".equals(c.getContractNumber())).findFirst().orElse(null);
            Contract pendingContract = demoContracts.stream().filter(c -> "CTR-2026-103".equals(c.getContractNumber())).findFirst().orElse(null);

            if (!signatureRepository.existsByCompanyId(cid) && activeContract != null) {
                SignatureRequest signedDemo = new SignatureRequest();
                signedDemo.setCompanyId(cid);
                signedDemo.setContractId(activeContract.getId());
                signedDemo.setVersionId(activeContract.getCurrentVersionId());
                signedDemo.setSignerName("Priya Nair");
                signedDemo.setSignerEmail("priya@kestlecloud.example");
                signedDemo.setRequestedBy(legal.getId());
                signedDemo.setTokenHash(JwtService.sha256Hex("demo-signed-" + UUID.randomUUID()));
                signedDemo.setStatus("SIGNED");
                signedDemo.setSignedName("Priya Nair");
                signedDemo.setSignatureNote("Countersigned on behalf of Kestle Cloud Systems.");
                signedDemo.setSignerIp("198.51.100.42");
                signedDemo.setSignedUserAgent("Signatory Enterprise Signing Portal");
                if (activeContract.getCurrentVersionId() != null) {
                    versionRepository.findByIdAndCompanyId(activeContract.getCurrentVersionId(), cid)
                            .ifPresent(v -> signedDemo.setDocumentSha256(v.getFileChecksumSha256()));
                }
                signedDemo.setSignedAt(now.minusSeconds(86400L * 5));
                signedDemo.setExpiresAt(now.plusSeconds(86400L * 9));
                signatureRepository.save(signedDemo);

                if (pendingContract != null) {
                    SignatureRequest pendingDemo = new SignatureRequest();
                    pendingDemo.setCompanyId(cid);
                    pendingDemo.setContractId(pendingContract.getId());
                    pendingDemo.setVersionId(pendingContract.getCurrentVersionId());
                    pendingDemo.setSignerName("Hannah Cole");
                    pendingDemo.setSignerEmail("hcole@lydcott.example");
                    pendingDemo.setRequestedBy(admin.getId());
                    pendingDemo.setTokenHash(JwtService.sha256Hex("demo-pending-" + UUID.randomUUID()));
                    pendingDemo.setStatus("PENDING");
                    pendingDemo.setExpiresAt(now.plusSeconds(86400L * 10));
                    signatureRepository.save(pendingDemo);
                }
            }

            if (!commentRepository.existsByCompanyId(cid)) {
                if (activeContract != null) {
                    ContractComment cm1 = new ContractComment();
                    cm1.setCompanyId(cid);
                    cm1.setContractId(activeContract.getId());
                    cm1.setAuthorId(legal.getId());
                    cm1.setBody("Confirmed SOC2 Type II addendum and 24-month liability cap. @" + admin.getEmail() + " ready for ongoing SLA tracking.");
                    cm1.setMentionedUserIds(List.of(admin.getId()));
                    commentRepository.save(cm1);
                }
                if (pendingContract != null) {
                    ContractComment cm2 = new ContractComment();
                    cm2.setCompanyId(cid);
                    cm2.setContractId(pendingContract.getId());
                    cm2.setAuthorId(admin.getId());
                    cm2.setBody("@" + approver.getEmail() + " please verify Q1–Q4 fleet insurance attachment prior to final sign-off.");
                    cm2.setMentionedUserIds(List.of(approver.getId()));
                    commentRepository.save(cm2);
                }
            }
        }
    }

    private ClauseLibraryItem createClause(
            UUID cid, UUID legalId, String title, String category, String risk,
            String stdText, String fallback, String guidance, int usageCount, Instant now
    ) {
        ClauseLibraryItem cl = new ClauseLibraryItem();
        cl.setCompanyId(cid);
        cl.setTitle(title);
        cl.setCategory(category);
        cl.setRiskLevel(risk);
        cl.setStandardText(stdText);
        cl.setFallbackText(fallback);
        cl.setGuidance(guidance);
        cl.setUsageCount(usageCount);
        cl.setApprovedBy(legalId);
        cl.setApprovedAt(now);
        cl.setCreatedBy(legalId);
        return cl;
    }

    private UserAccount createUser(UUID cid, String email, String name, String title, String role, String hash, Instant now) {
        UserAccount u = new UserAccount();
        u.setCompanyId(cid);
        u.setEmail(email);
        u.setFullName(name);
        u.setJobTitle(title);
        u.setRole(role);
        u.setPasswordHash(hash);
        u.setEmailVerified(true);
        u.setEmailVerifiedAt(now);
        u.setStatus("ACTIVE");
        return userRepository.save(u);
    }

    private void seedViews(UUID cid, UUID userId) {
        SavedView v1 = new SavedView();
        v1.setCompanyId(cid);
        v1.setCreatedBy(userId);
        v1.setName("Pending approvals");
        v1.setColor("blue");
        v1.setTargetPage("contracts");
        v1.setFilterParams(Map.of("status", "PENDING_APPROVAL"));

        SavedView v2 = new SavedView();
        v2.setCompanyId(cid);
        v2.setCreatedBy(userId);
        v2.setName("Expiring soon");
        v2.setColor("orange");
        v2.setTargetPage("contracts");
        v2.setFilterParams(Map.of("status", "EXPIRING_SOON"));

        SavedView v3 = new SavedView();
        v3.setCompanyId(cid);
        v3.setCreatedBy(userId);
        v3.setName("Active portfolio");
        v3.setColor("gray");
        v3.setTargetPage("contracts");
        v3.setFilterParams(Map.of("status", "ACTIVE"));

        savedViewRepository.saveAll(List.of(v1, v2, v3));
    }

    private Counterparty createCounterparty(UUID cid, UUID createdBy, String name, String type, String risk, String contact, String email, String country) {
        Counterparty cp = new Counterparty();
        cp.setCompanyId(cid);
        cp.setCreatedBy(createdBy);
        cp.setName(name);
        cp.setType(type);
        cp.setRiskRating(risk);
        cp.setPrimaryContactName(contact);
        cp.setPrimaryContactEmail(email);
        cp.setCountry(country);
        cp.setStatus("ACTIVE");
        return counterpartyRepository.save(cp);
    }

    private Contract createContract(
            UUID cid, UUID ownerId, UUID cpId, String number, String title, String type, String status,
            BigDecimal value, LocalDate eff, LocalDate exp, LocalDate signed, String renType, int notice, String dept, String summary
    ) {
        Contract c = new Contract();
        c.setCompanyId(cid);
        c.setContractNumber(number);
        c.setTitle(title);
        c.setCounterpartyId(cpId);
        c.setOwnerId(ownerId);
        c.setCreatedBy(ownerId);
        c.setContractType(type);
        c.setStatus(status);
        c.setContractValue(value);
        c.setCurrency("USD");
        c.setEffectiveDate(eff);
        c.setExpiryDate(exp);
        c.setRenewalDate(exp);
        c.setSignedDate(signed);
        c.setRenewalType(renType);
        c.setNoticePeriodDays(notice);
        c.setDepartment(dept);
        c.setSummary(summary);
        return contractRepository.save(c);
    }

    private void attachDocVersion(UUID cid, Contract c, int verNum, UUID uploadedBy, String fileName, String summary, String content) {
        FileStorageService.StoredFileResult stored = storageService.storeTextDocument(cid, c.getId(), verNum, fileName, content);
        ContractVersion v = new ContractVersion();
        v.setCompanyId(cid);
        v.setContractId(c.getId());
        v.setVersionNumber(verNum);
        v.setFileName(stored.fileName());
        v.setStoredFilePath(stored.storedRelativePath());
        v.setMimeType(stored.mimeType());
        v.setFileSizeBytes(stored.fileSizeBytes());
        v.setFileChecksumSha256(stored.sha256());
        v.setExtractedText(stored.extractedText());
        v.setChangeSummary(summary);
        v.setUploadedBy(uploadedBy);
        versionRepository.save(v);

        c.setCurrentVersionId(v.getId());
        c.setCurrentVersionNumber(verNum);
        contractRepository.save(c);
    }

    private void recordApprovalHistory(UUID cid, UUID contractId, UUID approvalId, UUID actorId, String action, String comment) {
        ApprovalHistory h = new ApprovalHistory();
        h.setCompanyId(cid);
        h.setContractId(contractId);
        h.setApprovalId(approvalId);
        h.setActorId(actorId);
        h.setAction(action);
        h.setComment(comment);
        historyRepository.save(h);
    }

    private void createObligation(UUID cid, UUID contractId, String title, String type, String priority,
                                  UUID assigneeId, UUID createdBy, LocalDate dueDate, String status, int progress, Instant completedAt) {
        Obligation ob = new Obligation();
        ob.setCompanyId(cid);
        ob.setContractId(contractId);
        ob.setTitle(title);
        ob.setObligationType(type);
        ob.setPriority(priority);
        ob.setAssignedTo(assigneeId);
        ob.setCreatedBy(createdBy);
        ob.setDueDate(dueDate);
        ob.setStatus(status);
        ob.setProgressPercent((short) progress);
        ob.setCompletedAt(completedAt);
        if (completedAt != null) {
            ob.setCompletedBy(assigneeId);
        }
        obligationRepository.save(ob);
    }
}
