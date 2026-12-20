package com.signatory.contract;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.signatory.audit.AuditLogService;
import com.signatory.common.BusinessException;
import com.signatory.common.WorkspaceCacheService;
import com.signatory.counterparty.Counterparty;
import com.signatory.counterparty.CounterpartyRepository;
import com.signatory.security.SecurityUtils;
import com.signatory.security.UserPrincipal;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStreamReader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.*;

@Service
public class BulkImportService {

    private static final int MAX_IMPORT_ROWS = 500;
    private static final Set<String> VALID_TYPES = Set.of(
            "MSA", "NDA", "SLA", "SOW", "VENDOR_AGREEMENT", "EMPLOYMENT", "LEASE", "PARTNERSHIP", "OTHER"
    );
    private static final Set<String> VALID_STATUSES = Set.of(
            "DRAFT", "PENDING_APPROVAL", "APPROVED", "ACTIVE", "EXPIRING_SOON", "EXPIRED", "TERMINATED"
    );
    private static final Set<String> VALID_RENEWALS = Set.of("AUTO_RENEW", "MANUAL", "EVERGREEN", "NONE");

    private final ContractRepository contractRepository;
    private final CounterpartyRepository counterpartyRepository;
    private final AuditLogService auditLogService;
    private final WorkspaceCacheService cacheService;
    private final ObjectMapper objectMapper;

    public BulkImportService(
            ContractRepository contractRepository,
            CounterpartyRepository counterpartyRepository,
            AuditLogService auditLogService,
            WorkspaceCacheService cacheService,
            ObjectMapper objectMapper
    ) {
        this.contractRepository = contractRepository;
        this.counterpartyRepository = counterpartyRepository;
        this.auditLogService = auditLogService;
        this.cacheService = cacheService;
        this.objectMapper = objectMapper;
    }

    public String sampleCsvTemplate() {
        return """
                title,contractNumber,counterpartyName,contractType,status,contractValue,currency,effectiveDate,expiryDate,renewalType,noticePeriodDays,department,tags,summary
                Acme Cloud Hosting MSA,,Acme Cloud Corp,MSA,ACTIVE,185000,USD,2026-01-15,2027-01-15,AUTO_RENEW,60,IT & Infra,"cloud;tier-1",Enterprise production hosting agreement
                Northwind Mutual NDA,,Northwind Logistics,NDA,ACTIVE,0,USD,2026-03-01,2028-03-01,MANUAL,30,Legal,nda,Mutual confidentiality agreement for vendor onboarding
                """;
    }

    public byte[] sampleExcelTemplate() {
        try (Workbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = wb.createSheet("Contracts Import");
            String[] cols = {
                    "title", "contractNumber", "counterpartyName", "contractType", "status",
                    "contractValue", "currency", "effectiveDate", "expiryDate", "renewalType",
                    "noticePeriodDays", "department", "tags", "summary"
            };
            CellStyle hdrStyle = wb.createCellStyle();
            Font f = wb.createFont();
            f.setBold(true);
            hdrStyle.setFont(f);

            Row header = sheet.createRow(0);
            for (int i = 0; i < cols.length; i++) {
                Cell cell = header.createCell(i);
                cell.setCellValue(cols[i]);
                cell.setCellStyle(hdrStyle);
                sheet.setColumnWidth(i, 20 * 256);
            }

            Object[][] samples = {
                    {"Acme Cloud Hosting MSA", "", "Acme Cloud Corp", "MSA", "ACTIVE", 185000, "USD", "2026-01-15", "2027-01-15", "AUTO_RENEW", 60, "IT & Infra", "cloud;tier-1", "Enterprise production hosting agreement"},
                    {"Northwind Mutual NDA", "", "Northwind Logistics", "NDA", "ACTIVE", 0, "USD", "2026-03-01", "2028-03-01", "MANUAL", 30, "Legal", "nda", "Mutual confidentiality agreement"}
            };
            for (int r = 0; r < samples.length; r++) {
                Row row = sheet.createRow(r + 1);
                for (int c = 0; c < samples[r].length; c++) {
                    Object v = samples[r][c];
                    if (v instanceof Number num) row.createCell(c).setCellValue(num.doubleValue());
                    else row.createCell(c).setCellValue(v != null ? v.toString() : "");
                }
            }
            wb.write(out);
            return out.toByteArray();
        } catch (Exception e) {
            throw new BusinessException("Could not generate sample Excel template.");
        }
    }

    @Transactional(readOnly = true)
    public BulkImportPreviewDto preview(MultipartFile file, String mappingJson) {
        SecurityUtils.requireAnyRole("ADMIN", "LEGAL_MANAGER", "EMPLOYEE");
        UUID companyId = SecurityUtils.currentCompanyId();
        ParsedSheet parsed = parseSpreadsheet(file);
        Map<String, String> customMap = parseMappingJson(mappingJson);
        Map<String, String> mapping = buildColumnMapping(parsed.headers(), customMap);

        return evaluateRows(companyId, parsed, mapping);
    }

    @Transactional
    public BulkImportExecuteDto execute(MultipartFile file, String mappingJson, boolean skipDuplicates) {
        SecurityUtils.requireAnyRole("ADMIN", "LEGAL_MANAGER", "EMPLOYEE");
        UserPrincipal current = SecurityUtils.currentUser();
        UUID companyId = current.companyId();

        ParsedSheet parsed = parseSpreadsheet(file);
        Map<String, String> customMap = parseMappingJson(mappingJson);
        Map<String, String> mapping = buildColumnMapping(parsed.headers(), customMap);
        BulkImportPreviewDto preview = evaluateRows(companyId, parsed, mapping);

        Map<String, Counterparty> counterpartiesByName = new HashMap<>();
        for (Counterparty cp : counterpartyRepository.findByCompanyIdAndStatusOrderByNameAsc(companyId, "ACTIVE")) {
            counterpartiesByName.put(cp.getName().trim().toLowerCase(), cp);
        }

        int imported = 0;
        int skippedDuplicates = 0;
        int failed = 0;
        List<UUID> importedIds = new ArrayList<>();
        List<BulkImportRowResult> results = new ArrayList<>();

        for (BulkImportRowDto row : preview.rows()) {
            if ("DUPLICATE".equals(row.status())) {
                if (skipDuplicates) {
                    skippedDuplicates++;
                    results.add(new BulkImportRowResult(row.rowNumber(), "SKIPPED_DUPLICATE", null, row.errors()));
                    continue;
                }
                failed++;
                results.add(new BulkImportRowResult(row.rowNumber(), "FAILED", null, row.errors()));
                continue;
            }
            if (!"VALID".equals(row.status())) {
                failed++;
                results.add(new BulkImportRowResult(row.rowNumber(), "FAILED", null, row.errors()));
                continue;
            }

            try {
                Map<String, String> vals = row.mappedValues();
                String contractNumber = blankToNull(vals.get("contractNumber"));
                if (contractNumber == null) {
                    contractNumber = "CTR-" + LocalDate.now().getYear() + "-" + UUID.randomUUID().toString().substring(0, 6).toUpperCase();
                } else {
                    contractNumber = contractNumber.toUpperCase();
                }

                Contract c = new Contract();
                c.setCompanyId(companyId);
                c.setContractNumber(contractNumber);
                c.setCreatedBy(current.userId());
                c.setOwnerId(current.userId());
                c.setTitle(vals.get("title"));

                String cpName = blankToNull(vals.get("counterpartyName"));
                if (cpName != null) {
                    Counterparty matched = counterpartiesByName.get(cpName.toLowerCase());
                    if (matched != null) {
                        c.setCounterpartyId(matched.getId());
                    }
                }

                String type = blankToNull(vals.get("contractType"));
                c.setContractType(type != null && VALID_TYPES.contains(type.toUpperCase()) ? type.toUpperCase() : "OTHER");

                String status = blankToNull(vals.get("status"));
                c.setStatus(status != null && VALID_STATUSES.contains(status.toUpperCase()) ? status.toUpperCase() : "DRAFT");

                String rawVal = blankToNull(vals.get("contractValue"));
                c.setContractValue(rawVal != null ? new BigDecimal(rawVal) : BigDecimal.ZERO);

                String cur = blankToNull(vals.get("currency"));
                c.setCurrency(cur != null ? cur.toUpperCase() : "USD");

                LocalDate eff = parseDateOrNull(vals.get("effectiveDate"));
                LocalDate exp = parseDateOrNull(vals.get("expiryDate"));
                c.setEffectiveDate(eff);
                c.setExpiryDate(exp);
                c.setRenewalDate(exp);

                String renewal = blankToNull(vals.get("renewalType"));
                c.setRenewalType(renewal != null && VALID_RENEWALS.contains(renewal.toUpperCase()) ? renewal.toUpperCase() : "MANUAL");

                String notice = blankToNull(vals.get("noticePeriodDays"));
                c.setNoticePeriodDays(notice != null ? Integer.parseInt(notice) : 30);

                c.setDepartment(blankToNull(vals.get("department")));
                c.setSummary(blankToNull(vals.get("summary")));

                String rawTags = blankToNull(vals.get("tags"));
                if (rawTags != null) {
                    List<String> tagList = Arrays.stream(rawTags.split("[;,]"))
                            .map(String::trim)
                            .filter(s -> !s.isEmpty() && s.length() <= 40)
                            .distinct()
                            .limit(20)
                            .toList();
                    c.setTags(new ArrayList<>(tagList));
                }

                c = contractRepository.save(c);
                imported++;
                importedIds.add(c.getId());
                results.add(new BulkImportRowResult(row.rowNumber(), "IMPORTED", c.getId(), List.of()));
            } catch (Exception ex) {
                failed++;
                results.add(new BulkImportRowResult(row.rowNumber(), "FAILED", null, List.of(ex.getMessage())));
            }
        }

        if (imported > 0) {
            auditLogService.recordCurrent("CONTRACTS_BULK_IMPORTED", "CONTRACT", null,
                    imported + " imported (" + skippedDuplicates + " duplicates, " + failed + " failed)",
                    Map.of("imported", imported, "skippedDuplicates", skippedDuplicates, "failed", failed));
            cacheService.evictCompany(companyId);
        }

        return new BulkImportExecuteDto(
                preview.totalRows(), imported, skippedDuplicates, failed, importedIds, results
        );
    }

    private BulkImportPreviewDto evaluateRows(UUID companyId, ParsedSheet parsed, Map<String, String> mapping) {
        Set<String> seenNumbers = new HashSet<>();
        Set<String> seenTitlePairs = new HashSet<>();
        List<BulkImportRowDto> evaluated = new ArrayList<>();
        int validCount = 0;
        int errorCount = 0;
        int duplicateCount = 0;

        for (int i = 0; i < parsed.rows().size(); i++) {
            int rowNum = i + 2;
            List<String> rawRow = parsed.rows().get(i);
            Map<String, String> mapped = new LinkedHashMap<>();

            for (int c = 0; c < parsed.headers().size(); c++) {
                String hdr = parsed.headers().get(c);
                String target = mapping.get(hdr);
                if (target != null && !target.isBlank() && !"_ignore".equals(target)) {
                    String val = c < rawRow.size() ? rawRow.get(c) : "";
                    mapped.put(target, val != null ? val.trim() : "");
                }
            }

            List<String> errors = new ArrayList<>();
            boolean isDuplicate = false;

            String title = blankToNull(mapped.get("title"));
            if (title == null) {
                errors.add("Missing required contract title.");
            }

            String contractNumber = blankToNull(mapped.get("contractNumber"));
            if (contractNumber != null) {
                String normNum = contractNumber.toLowerCase();
                if (!seenNumbers.add(normNum) || contractRepository.existsByCompanyIdAndContractNumberIgnoreCase(companyId, contractNumber)) {
                    isDuplicate = true;
                    errors.add("Duplicate contract number: " + contractNumber);
                }
            } else if (title != null) {
                String cp = Optional.ofNullable(blankToNull(mapped.get("counterpartyName"))).orElse("").toLowerCase();
                String pair = title.toLowerCase() + "|" + cp;
                if (!seenTitlePairs.add(pair)) {
                    isDuplicate = true;
                    errors.add("Duplicate contract title in file: " + title);
                }
            }

            String type = blankToNull(mapped.get("contractType"));
            if (type != null && !VALID_TYPES.contains(type.toUpperCase())) {
                errors.add("Invalid contractType '" + type + "' (allowed: MSA, NDA, SLA, SOW, VENDOR_AGREEMENT, EMPLOYMENT, LEASE, PARTNERSHIP, OTHER).");
            }

            String status = blankToNull(mapped.get("status"));
            if (status != null && !VALID_STATUSES.contains(status.toUpperCase())) {
                errors.add("Invalid status '" + status + "'.");
            }

            String rawVal = blankToNull(mapped.get("contractValue"));
            if (rawVal != null) {
                try {
                    if (new BigDecimal(rawVal).compareTo(BigDecimal.ZERO) < 0) {
                        errors.add("Contract value cannot be negative.");
                    }
                } catch (Exception e) {
                    errors.add("Invalid numeric contractValue '" + rawVal + "'.");
                }
            }

            String cur = blankToNull(mapped.get("currency"));
            if (cur != null && !cur.matches("^[A-Za-z]{3}$")) {
                errors.add("Currency must be a 3-letter ISO code (e.g. USD).");
            }

            LocalDate eff = null;
            LocalDate exp = null;
            String rawEff = blankToNull(mapped.get("effectiveDate"));
            if (rawEff != null) {
                eff = parseDateOrNull(rawEff);
                if (eff == null) errors.add("Invalid effectiveDate '" + rawEff + "' (use YYYY-MM-DD).");
            }
            String rawExp = blankToNull(mapped.get("expiryDate"));
            if (rawExp != null) {
                exp = parseDateOrNull(rawExp);
                if (exp == null) errors.add("Invalid expiryDate '" + rawExp + "' (use YYYY-MM-DD).");
            }
            if (eff != null && exp != null && exp.isBefore(eff)) {
                errors.add("expiryDate cannot be before effectiveDate.");
            }

            String rawNotice = blankToNull(mapped.get("noticePeriodDays"));
            if (rawNotice != null) {
                try {
                    int n = Integer.parseInt(rawNotice);
                    if (n < 0 || n > 365) errors.add("noticePeriodDays must be between 0 and 365.");
                } catch (Exception e) {
                    errors.add("Invalid integer noticePeriodDays '" + rawNotice + "'.");
                }
            }

            String rowStatus;
            if (!errors.isEmpty() && !isDuplicate) {
                rowStatus = "ERROR";
                errorCount++;
            } else if (isDuplicate && errors.size() == 1) {
                rowStatus = "DUPLICATE";
                duplicateCount++;
            } else if (isDuplicate) {
                rowStatus = "ERROR";
                errorCount++;
            } else {
                rowStatus = "VALID";
                validCount++;
            }

            evaluated.add(new BulkImportRowDto(rowNum, rowStatus, errors, mapped));
        }

        return new BulkImportPreviewDto(
                parsed.headers(), mapping, evaluated.size(), validCount, duplicateCount, errorCount, evaluated
        );
    }

    private Map<String, String> buildColumnMapping(List<String> headers, Map<String, String> overrides) {
        Map<String, String> map = new LinkedHashMap<>();
        for (String h : headers) {
            if (overrides.containsKey(h)) {
                map.put(h, overrides.get(h));
                continue;
            }
            String norm = h.toLowerCase().replaceAll("[^a-z0-9]", "");
            String guessed = switch (norm) {
                case "title", "contracttitle", "name", "agreementname", "agreement" -> "title";
                case "contractnumber", "number", "contractno", "ref", "reference" -> "contractNumber";
                case "counterparty", "counterpartyname", "vendor", "client", "supplier", "partner", "party" -> "counterpartyName";
                case "contracttype", "type", "category" -> "contractType";
                case "status", "state" -> "status";
                case "contractvalue", "value", "amount", "totalvalue" -> "contractValue";
                case "currency", "curr" -> "currency";
                case "effectivedate", "startdate", "start" -> "effectiveDate";
                case "expirydate", "enddate", "expirationdate", "end" -> "expiryDate";
                case "renewaltype", "renewal" -> "renewalType";
                case "noticeperioddays", "noticedays", "notice" -> "noticePeriodDays";
                case "department", "dept", "team" -> "department";
                case "tags", "tag", "labels" -> "tags";
                case "summary", "notes", "description" -> "summary";
                default -> "_ignore";
            };
            map.put(h, guessed);
        }
        return map;
    }

    private ParsedSheet parseSpreadsheet(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException("Import file is empty.");
        }
        String name = Optional.ofNullable(file.getOriginalFilename()).orElse("").toLowerCase();
        if (name.endsWith(".xlsx") || name.endsWith(".xls")) {
            return parseExcel(file);
        }
        return parseCsv(file);
    }

    private ParsedSheet parseExcel(MultipartFile file) {
        try (Workbook wb = WorkbookFactory.create(file.getInputStream())) {
            Sheet sheet = wb.getSheetAt(0);
            DataFormatter fmt = new DataFormatter();
            List<String> headers = new ArrayList<>();
            List<List<String>> rows = new ArrayList<>();

            Iterator<Row> it = sheet.iterator();
            if (!it.hasNext()) throw new BusinessException("Excel sheet is empty.");
            Row hdrRow = it.next();
            int colCount = hdrRow.getLastCellNum();
            for (int c = 0; c < colCount; c++) {
                String val = fmt.formatCellValue(hdrRow.getCell(c)).trim();
                headers.add(val.isEmpty() ? "Column_" + (c + 1) : val);
            }

            while (it.hasNext()) {
                Row row = it.next();
                List<String> cells = new ArrayList<>();
                boolean anyNonBlank = false;
                for (int c = 0; c < headers.size(); c++) {
                    Cell cell = row.getCell(c);
                    String val;
                    if (cell != null && cell.getCellType() == CellType.NUMERIC && DateUtil.isCellDateFormatted(cell)) {
                        val = cell.getLocalDateTimeCellValue().toLocalDate().toString();
                    } else {
                        val = fmt.formatCellValue(cell).trim();
                    }
                    if (!val.isEmpty()) anyNonBlank = true;
                    cells.add(val);
                }
                if (!anyNonBlank) continue;
                if (rows.size() >= MAX_IMPORT_ROWS) {
                    throw new BusinessException("Maximum " + MAX_IMPORT_ROWS + " rows allowed per import batch.");
                }
                rows.add(cells);
            }
            return new ParsedSheet(headers, rows);
        } catch (BusinessException be) {
            throw be;
        } catch (Exception e) {
            throw new BusinessException("Could not parse Excel workbook: " + e.getMessage());
        }
    }

    private ParsedSheet parseCsv(MultipartFile file) {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(file.getInputStream(), StandardCharsets.UTF_8))) {
            String hdr = reader.readLine();
            if (hdr == null || hdr.isBlank()) throw new BusinessException("CSV file is empty.");
            if (hdr.startsWith("\uFEFF")) hdr = hdr.substring(1);

            List<String> headers = parseCsvLine(hdr).stream().map(String::trim).toList();
            List<List<String>> rows = new ArrayList<>();
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isBlank()) continue;
                if (rows.size() >= MAX_IMPORT_ROWS) {
                    throw new BusinessException("Maximum " + MAX_IMPORT_ROWS + " rows allowed per import batch.");
                }
                rows.add(parseCsvLine(line));
            }
            return new ParsedSheet(headers, rows);
        } catch (BusinessException be) {
            throw be;
        } catch (Exception e) {
            throw new BusinessException("Invalid CSV format: " + e.getMessage());
        }
    }

    private List<String> parseCsvLine(String line) {
        List<String> cells = new ArrayList<>();
        StringBuilder sb = new StringBuilder();
        boolean inQuotes = false;
        for (int i = 0; i < line.length(); i++) {
            char ch = line.charAt(i);
            if (ch == '"') {
                if (inQuotes && i + 1 < line.length() && line.charAt(i + 1) == '"') {
                    sb.append('"');
                    i++;
                } else {
                    inQuotes = !inQuotes;
                }
            } else if (ch == ',' && !inQuotes) {
                cells.add(sb.toString());
                sb.setLength(0);
            } else {
                sb.append(ch);
            }
        }
        cells.add(sb.toString());
        return cells;
    }

    @SuppressWarnings("unchecked")
    private Map<String, String> parseMappingJson(String raw) {
        if (raw == null || raw.isBlank()) return Map.of();
        try {
            return objectMapper.readValue(raw, Map.class);
        } catch (Exception e) {
            throw new BusinessException("Invalid columnMapping JSON.");
        }
    }

    private LocalDate parseDateOrNull(String raw) {
        String clean = blankToNull(raw);
        if (clean == null) return null;
        try {
            return LocalDate.parse(clean);
        } catch (Exception e) {
            return null;
        }
    }

    private String blankToNull(String s) {
        return (s == null || s.isBlank()) ? null : s.trim();
    }

    private record ParsedSheet(List<String> headers, List<List<String>> rows) {}

    public record BulkImportRowDto(int rowNumber, String status, List<String> errors, Map<String, String> mappedValues) {}
    public record BulkImportPreviewDto(
            List<String> detectedHeaders,
            Map<String, String> suggestedMapping,
            int totalRows,
            int validCount,
            int duplicateCount,
            int errorCount,
            List<BulkImportRowDto> rows
    ) {}

    public record BulkImportRowResult(int rowNumber, String outcome, UUID contractId, List<String> errors) {}
    public record BulkImportExecuteDto(
            int totalRows,
            int importedCount,
            int skippedDuplicatesCount,
            int failedCount,
            List<UUID> importedContractIds,
            List<BulkImportRowResult> rowResults
    ) {}
}
