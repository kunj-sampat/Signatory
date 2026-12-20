package com.signatory.analytics;

import com.signatory.audit.AuditLogService;
import com.signatory.contract.ContractService;
import com.signatory.obligation.ObligationService;
import com.signatory.renewal.RenewalService;
import com.signatory.security.SecurityUtils;
import com.signatory.security.UserPrincipal;
import com.signatory.workspace.Company;
import com.signatory.workspace.CompanyRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class ExcelExportService {

    private final ContractService contractService;
    private final ObligationService obligationService;
    private final RenewalService renewalService;
    private final AuditLogService auditLogService;
    private final AnalyticsService analyticsService;
    private final CompanyRepository companyRepository;

    public ExcelExportService(
            ContractService contractService,
            ObligationService obligationService,
            RenewalService renewalService,
            AuditLogService auditLogService,
            AnalyticsService analyticsService,
            CompanyRepository companyRepository
    ) {
        this.contractService = contractService;
        this.obligationService = obligationService;
        this.renewalService = renewalService;
        this.auditLogService = auditLogService;
        this.analyticsService = analyticsService;
        this.companyRepository = companyRepository;
    }

    @Transactional(readOnly = true)
    public byte[] exportContractsWorkbook(String status, String contractType, boolean missingData, String query) {
        UserPrincipal user = SecurityUtils.currentUser();
        String companyName = workspaceName(user.companyId());

        var bundle = contractService.list(
                status, contractType, null, null,
                "ARCHIVED".equals(status), missingData, query,
                "updatedAt", "desc", 0, 100
        );
        List<ContractService.ContractSummaryDto> items = bundle.contracts().items();

        List<ExcelReportBuilder.ColumnDef> cols = List.of(
                new ExcelReportBuilder.ColumnDef("Contract #", 18, ExcelReportBuilder.ColumnType.TEXT),
                new ExcelReportBuilder.ColumnDef("Title", 34, ExcelReportBuilder.ColumnType.TEXT),
                new ExcelReportBuilder.ColumnDef("Counterparty", 26, ExcelReportBuilder.ColumnType.TEXT),
                new ExcelReportBuilder.ColumnDef("Owner", 20, ExcelReportBuilder.ColumnType.TEXT),
                new ExcelReportBuilder.ColumnDef("Type", 16, ExcelReportBuilder.ColumnType.TEXT),
                new ExcelReportBuilder.ColumnDef("Status", 18, ExcelReportBuilder.ColumnType.STATUS),
                new ExcelReportBuilder.ColumnDef("Value", 16, ExcelReportBuilder.ColumnType.CURRENCY),
                new ExcelReportBuilder.ColumnDef("Currency", 10, ExcelReportBuilder.ColumnType.TEXT),
                new ExcelReportBuilder.ColumnDef("Effective Date", 14, ExcelReportBuilder.ColumnType.DATE),
                new ExcelReportBuilder.ColumnDef("Expiry / Renewal", 16, ExcelReportBuilder.ColumnType.DATE),
                new ExcelReportBuilder.ColumnDef("Notice (Days)", 13, ExcelReportBuilder.ColumnType.INTEGER),
                new ExcelReportBuilder.ColumnDef("Department", 18, ExcelReportBuilder.ColumnType.TEXT)
        );

        List<List<Object>> rows = items.stream().map(c -> List.<Object>of(
                c.contractNumber(),
                c.title(),
                c.counterpartyName(),
                c.ownerName(),
                c.contractType().replace('_', ' '),
                c.status(),
                c.contractValue() != null ? c.contractValue() : BigDecimal.ZERO,
                c.currency(),
                c.effectiveDate() != null ? c.effectiveDate() : "",
                c.renewalDate() != null ? c.renewalDate() : (c.expiryDate() != null ? c.expiryDate() : ""),
                c.noticePeriodDays(),
                c.department() != null ? c.department() : "—"
        )).toList();

        String filters = buildFilterText(
                pair("Status", status),
                pair("Type", contractType),
                pair("Missing Data", missingData ? "Yes" : null),
                pair("Search", query)
        );

        return ExcelReportBuilder.buildSingleSheetReport(
                "Contracts",
                "Contract Register Report",
                companyName,
                user.fullName(),
                filters,
                cols,
                rows,
                Map.of(6, BigDecimal.ZERO),
                "Total Contracts: " + rows.size()
        );
    }

    @Transactional(readOnly = true)
    public byte[] exportAnalyticsWorkbook() {
        UserPrincipal user = SecurityUtils.currentUser();
        String companyName = workspaceName(user.companyId());
        var report = analyticsService.getReport();
        return ExcelReportBuilder.buildMultiSectionAnalyticsReport(companyName, user.fullName(), report);
    }

    @Transactional(readOnly = true)
    public byte[] exportObligationsWorkbook(String status, String priority, boolean mineOnly, String query) {
        UserPrincipal user = SecurityUtils.currentUser();
        String companyName = workspaceName(user.companyId());

        var bundle = obligationService.list(null, mineOnly, status, priority, query, 0, 100);
        var items = bundle.obligations().items();

        List<ExcelReportBuilder.ColumnDef> cols = List.of(
                new ExcelReportBuilder.ColumnDef("Contract #", 18, ExcelReportBuilder.ColumnType.TEXT),
                new ExcelReportBuilder.ColumnDef("Contract Title", 30, ExcelReportBuilder.ColumnType.TEXT),
                new ExcelReportBuilder.ColumnDef("Obligation", 34, ExcelReportBuilder.ColumnType.TEXT),
                new ExcelReportBuilder.ColumnDef("Type", 15, ExcelReportBuilder.ColumnType.TEXT),
                new ExcelReportBuilder.ColumnDef("Assignee", 20, ExcelReportBuilder.ColumnType.TEXT),
                new ExcelReportBuilder.ColumnDef("Due Date", 14, ExcelReportBuilder.ColumnType.DATE),
                new ExcelReportBuilder.ColumnDef("Priority", 13, ExcelReportBuilder.ColumnType.STATUS),
                new ExcelReportBuilder.ColumnDef("Progress (%)", 13, ExcelReportBuilder.ColumnType.INTEGER),
                new ExcelReportBuilder.ColumnDef("Status", 16, ExcelReportBuilder.ColumnType.STATUS)
        );

        List<List<Object>> rows = items.stream().map(o -> List.<Object>of(
                o.contractNumber(),
                o.contractTitle(),
                o.title(),
                o.obligationType(),
                o.assignedToName(),
                o.dueDate(),
                o.priority(),
                (int) o.progressPercent(),
                o.status()
        )).toList();

        String filters = buildFilterText(
                pair("Status", status),
                pair("Priority", priority),
                pair("Scope", mineOnly ? "Assigned to me" : null),
                pair("Search", query)
        );

        return ExcelReportBuilder.buildSingleSheetReport(
                "Obligations",
                "Obligations & Deadlines Report",
                companyName,
                user.fullName(),
                filters,
                cols,
                rows,
                Map.of(),
                "Total Obligations: " + rows.size()
        );
    }

    @Transactional(readOnly = true)
    public byte[] exportRenewalsWorkbook(String window, String query) {
        UserPrincipal user = SecurityUtils.currentUser();
        String companyName = workspaceName(user.companyId());

        var bundle = renewalService.listRenewals(window, query, 0, 100);
        var items = bundle.renewals().items();

        List<ExcelReportBuilder.ColumnDef> cols = List.of(
                new ExcelReportBuilder.ColumnDef("Contract #", 18, ExcelReportBuilder.ColumnType.TEXT),
                new ExcelReportBuilder.ColumnDef("Contract Title", 32, ExcelReportBuilder.ColumnType.TEXT),
                new ExcelReportBuilder.ColumnDef("Counterparty", 26, ExcelReportBuilder.ColumnType.TEXT),
                new ExcelReportBuilder.ColumnDef("Owner", 20, ExcelReportBuilder.ColumnType.TEXT),
                new ExcelReportBuilder.ColumnDef("Renewal Type", 16, ExcelReportBuilder.ColumnType.TEXT),
                new ExcelReportBuilder.ColumnDef("Notice Deadline", 16, ExcelReportBuilder.ColumnType.DATE),
                new ExcelReportBuilder.ColumnDef("Renewal / Expiry", 16, ExcelReportBuilder.ColumnType.DATE),
                new ExcelReportBuilder.ColumnDef("Days Remaining", 15, ExcelReportBuilder.ColumnType.INTEGER),
                new ExcelReportBuilder.ColumnDef("Value", 16, ExcelReportBuilder.ColumnType.CURRENCY),
                new ExcelReportBuilder.ColumnDef("Status", 16, ExcelReportBuilder.ColumnType.STATUS)
        );

        List<List<Object>> rows = items.stream().map(r -> List.<Object>of(
                r.contractNumber(),
                r.title(),
                r.counterpartyName(),
                r.ownerName(),
                r.renewalType().replace('_', ' '),
                r.noticeDeadline() != null ? r.noticeDeadline() : "",
                r.renewalDate() != null ? r.renewalDate() : (r.expiryDate() != null ? r.expiryDate() : ""),
                r.daysRemaining(),
                r.contractValue() != null ? r.contractValue() : BigDecimal.ZERO,
                r.status()
        )).toList();

        String filters = buildFilterText(
                pair("Window", "ALL".equalsIgnoreCase(window) ? null : window),
                pair("Search", query)
        );

        return ExcelReportBuilder.buildSingleSheetReport(
                "Renewals",
                "Renewals & Expiry Schedule",
                companyName,
                user.fullName(),
                filters,
                cols,
                rows,
                Map.of(8, BigDecimal.ZERO),
                "Tracked Renewals: " + rows.size()
        );
    }

    @Transactional(readOnly = true)
    public byte[] exportAuditWorkbook(String entityType, String query) {
        UserPrincipal user = SecurityUtils.currentUser();
        String companyName = workspaceName(user.companyId());

        var page = auditLogService.list(entityType, null, null, null, query, null, null, 0, 100);
        var items = page.items();

        List<ExcelReportBuilder.ColumnDef> cols = List.of(
                new ExcelReportBuilder.ColumnDef("Timestamp (UTC)", 22, ExcelReportBuilder.ColumnType.DATE),
                new ExcelReportBuilder.ColumnDef("Actor", 22, ExcelReportBuilder.ColumnType.TEXT),
                new ExcelReportBuilder.ColumnDef("Actor Email", 28, ExcelReportBuilder.ColumnType.TEXT),
                new ExcelReportBuilder.ColumnDef("Action", 24, ExcelReportBuilder.ColumnType.TEXT),
                new ExcelReportBuilder.ColumnDef("Entity Type", 15, ExcelReportBuilder.ColumnType.TEXT),
                new ExcelReportBuilder.ColumnDef("Target", 32, ExcelReportBuilder.ColumnType.TEXT),
                new ExcelReportBuilder.ColumnDef("SHA-256 Chain Hash", 22, ExcelReportBuilder.ColumnType.TEXT)
        );

        List<List<Object>> rows = items.stream().map(a -> List.<Object>of(
                a.createdAt(),
                a.actorName() != null ? a.actorName() : "System",
                a.actorEmail() != null ? a.actorEmail() : "—",
                a.action(),
                a.entityType(),
                a.entityLabel() != null ? a.entityLabel() : "—",
                a.entryHash() != null ? a.entryHash().substring(0, Math.min(16, a.entryHash().length())) + "..." : "legacy"
        )).toList();

        String filters = buildFilterText(
                pair("Entity Type", entityType),
                pair("Search", query)
        );

        return ExcelReportBuilder.buildSingleSheetReport(
                "Audit Log",
                "Compliance Audit Trail Report",
                companyName,
                user.fullName(),
                filters,
                cols,
                rows,
                Map.of(),
                "Total Entries: " + rows.size()
        );
    }

    private String workspaceName(UUID companyId) {
        return companyRepository.findById(companyId).map(Company::getName).orElse("Signatory");
    }

    private String pair(String k, String v) {
        return (v != null && !v.isBlank()) ? (k + "=" + v.trim()) : null;
    }

    private String buildFilterText(String... parts) {
        List<String> active = new ArrayList<>();
        for (String p : parts) {
            if (p != null) active.add(p);
        }
        return active.isEmpty() ? "None (All records)" : String.join(", ", active);
    }
}
