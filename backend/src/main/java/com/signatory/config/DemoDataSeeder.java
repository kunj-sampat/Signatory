package com.signatory.config;

import com.signatory.approval.ApprovalHistory;
import com.signatory.approval.ApprovalHistoryRepository;
import com.signatory.approval.ContractApproval;
import com.signatory.approval.ContractApprovalRepository;
import com.signatory.audit.AuditLogService;
import com.signatory.contract.Contract;
import com.signatory.contract.ContractRepository;
import com.signatory.contract.ContractVersion;
import com.signatory.contract.ContractVersionRepository;
import com.signatory.counterparty.Counterparty;
import com.signatory.counterparty.CounterpartyRepository;
import com.signatory.notification.NotificationService;
import com.signatory.obligation.Obligation;
import com.signatory.obligation.ObligationRepository;
import com.signatory.storage.FileStorageService;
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
            PasswordEncoder passwordEncoder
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
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (!properties.demo().seedEnabled()) {
            return;
        }
        if (userRepository.existsByEmailIgnoreCase("admin@signatory.demo")) {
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

        log.info("Demo workspace seeded. Login with admin@signatory.demo / SignatoryDemo!1");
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
