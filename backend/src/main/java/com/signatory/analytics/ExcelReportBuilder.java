package com.signatory.analytics;

import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.util.IOUtils;
import org.apache.poi.xssf.usermodel.*;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

/**
 * Shared Apache POI workbook builder producing branded, print-ready Signatory Excel (.xlsx) reports.
 */
public final class ExcelReportBuilder {

    private static final DateTimeFormatter TS_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm 'UTC'").withZone(ZoneOffset.UTC);

    private ExcelReportBuilder() {}

    public record ColumnDef(String header, int widthChars, ColumnType type) {}

    public enum ColumnType {
        TEXT, CURRENCY, INTEGER, DATE, STATUS
    }

    public static byte[] buildSingleSheetReport(
            String sheetName,
            String reportTitle,
            String workspaceName,
            String generatedBy,
            String filtersSummary,
            List<ColumnDef> columns,
            List<List<Object>> rows,
            Map<Integer, BigDecimal> currencyTotals,
            String countLabel
    ) {
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            XSSFSheet sheet = wb.createSheet(sanitizeSheetName(sheetName));
            PaletteStyles styles = new PaletteStyles(wb);

            addTitleBlock(wb, sheet, styles, reportTitle, workspaceName, generatedBy, filtersSummary, columns.size());
            int headerRowIdx = 5;
            writeTable(sheet, styles, headerRowIdx, columns, rows, currencyTotals, countLabel);
            configurePrintAndWatermark(sheet, headerRowIdx, Math.max(1, columns.size() - 1), reportTitle);

            wb.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException("Failed generating Excel workbook", e);
        }
    }

    public static byte[] buildMultiSectionAnalyticsReport(
            String workspaceName,
            String generatedBy,
            AnalyticsService.AnalyticsResponse report
    ) {
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PaletteStyles styles = new PaletteStyles(wb);

            // Sheet 1: Top Counterparties
            XSSFSheet s1 = wb.createSheet("Counterparties");
            List<ColumnDef> cCols = List.of(
                    new ColumnDef("Counterparty", 32, ColumnType.TEXT),
                    new ColumnDef("Type", 16, ColumnType.TEXT),
                    new ColumnDef("Risk Rating", 14, ColumnType.STATUS),
                    new ColumnDef("Live Contracts", 16, ColumnType.INTEGER),
                    new ColumnDef("Portfolio Value", 20, ColumnType.CURRENCY)
            );
            BigDecimal cpTotal = report.topCounterparties().stream()
                    .map(AnalyticsService.CounterpartyValueStat::totalValue)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            List<List<Object>> cRows = report.topCounterparties().stream()
                    .map(cp -> List.<Object>of(cp.name(), cp.type(), cp.riskRating(), cp.contractCount(), cp.totalValue()))
                    .toList();
            addTitleBlock(wb, s1, styles, "Analytics — Top Counterparties", workspaceName, generatedBy, "Active agreements", cCols.size());
            writeTable(s1, styles, 5, cCols, cRows, Map.of(4, cpTotal), "Total Counterparties: " + cRows.size());
            configurePrintAndWatermark(s1, 5, cCols.size() - 1, "Analytics — Top Counterparties");

            // Sheet 2: Contracts by Status & Type
            XSSFSheet s2 = wb.createSheet("Portfolio Breakdown");
            List<ColumnDef> sCols = List.of(
                    new ColumnDef("Dimension", 18, ColumnType.TEXT),
                    new ColumnDef("Category", 24, ColumnType.STATUS),
                    new ColumnDef("Contracts", 14, ColumnType.INTEGER),
                    new ColumnDef("Total Value", 20, ColumnType.CURRENCY)
            );
            List<List<Object>> sRows = new java.util.ArrayList<>();
            for (var item : report.contractsByStatus()) {
                sRows.add(List.of("Status", item.label(), item.count(), item.totalValue()));
            }
            for (var item : report.contractsByType()) {
                sRows.add(List.of("Type", item.label(), item.count(), item.totalValue()));
            }
            BigDecimal stTotal = report.contractsByStatus().stream()
                    .map(AnalyticsService.CategoryStat::totalValue)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            addTitleBlock(wb, s2, styles, "Analytics — Portfolio Breakdown", workspaceName, generatedBy, "All statuses & active types", sCols.size());
            writeTable(s2, styles, 5, sCols, sRows, Map.of(3, stTotal), "Categories: " + sRows.size());
            configurePrintAndWatermark(s2, 5, sCols.size() - 1, "Analytics — Portfolio Breakdown");

            // Sheet 3: 6-Month Renewal & Expiry Forecast
            XSSFSheet s3 = wb.createSheet("Expiry Forecast");
            List<ColumnDef> fCols = List.of(
                    new ColumnDef("Month", 20, ColumnType.TEXT),
                    new ColumnDef("Contracts Expiring", 20, ColumnType.INTEGER),
                    new ColumnDef("Value at Renewal", 22, ColumnType.CURRENCY)
            );
            List<List<Object>> fRows = report.expiryForecast().stream()
                    .map(m -> List.<Object>of(m.monthLabel(), m.contractCount(), m.totalValue()))
                    .toList();
            BigDecimal fTotal = report.expiryForecast().stream()
                    .map(AnalyticsService.MonthlyExpiryStat::totalValue)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            addTitleBlock(wb, s3, styles, "6-Month Renewal & Expiry Exposure", workspaceName, generatedBy, "Rolling 6 months", fCols.size());
            writeTable(s3, styles, 5, fCols, fRows, Map.of(2, fTotal), "6-Month Forecast");
            configurePrintAndWatermark(s3, 5, fCols.size() - 1, "6-Month Renewal & Expiry Exposure");

            // Sheet 4: Obligation Health
            XSSFSheet s4 = wb.createSheet("Obligation SLA");
            List<ColumnDef> oCols = List.of(
                    new ColumnDef("Priority", 18, ColumnType.STATUS),
                    new ColumnDef("Total", 14, ColumnType.INTEGER),
                    new ColumnDef("Completed", 16, ColumnType.INTEGER),
                    new ColumnDef("Overdue", 16, ColumnType.INTEGER)
            );
            List<List<Object>> oRows = report.obligationsByPriority().stream()
                    .map(o -> List.<Object>of(o.priority(), o.totalCount(), o.completedCount(), o.overdueCount()))
                    .toList();
            addTitleBlock(wb, s4, styles, "Obligation SLA Health by Priority", workspaceName, generatedBy, "Workspace obligations", oCols.size());
            writeTable(s4, styles, 5, oCols, oRows, Map.of(), "Priority Tiers: " + oRows.size());
            configurePrintAndWatermark(s4, 5, oCols.size() - 1, "Obligation SLA Health");

            wb.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException("Failed generating Excel analytics report", e);
        }
    }

    private static void addTitleBlock(
            XSSFWorkbook wb,
            XSSFSheet sheet,
            PaletteStyles styles,
            String reportTitle,
            String workspaceName,
            String generatedBy,
            String filtersSummary,
            int colCount
    ) {
        int lastCol = Math.max(1, colCount - 1);
        sheet.setDisplayGridlines(true);

        // Row 0-1: Logo & Title Banner
        Row r0 = sheet.createRow(0);
        r0.setHeightInPoints(28);
        Row r1 = sheet.createRow(1);
        r1.setHeightInPoints(20);

        embedLogo(wb, sheet);

        int titleStartCol = Math.min(2, lastCol);
        Cell titleCell = r0.createCell(titleStartCol);
        titleCell.setCellValue(reportTitle);
        titleCell.setCellStyle(styles.title);
        if (lastCol > titleStartCol) {
            sheet.addMergedRegion(new CellRangeAddress(0, 0, titleStartCol, lastCol));
        }

        Cell subCell = r1.createCell(titleStartCol);
        subCell.setCellValue("Workspace: " + (workspaceName != null ? workspaceName : "Signatory")
                + "   |   Generated: " + TS_FMT.format(Instant.now())
                + "   |   By: " + (generatedBy != null ? generatedBy : "System"));
        subCell.setCellStyle(styles.subtitle);
        if (lastCol > titleStartCol) {
            sheet.addMergedRegion(new CellRangeAddress(1, 1, titleStartCol, lastCol));
        }

        Row r2 = sheet.createRow(2);
        r2.setHeightInPoints(18);
        Cell filterCell = r2.createCell(0);
        filterCell.setCellValue("Applied Filters: " + (filtersSummary != null && !filtersSummary.isBlank() ? filtersSummary : "None (All records)"));
        filterCell.setCellStyle(styles.meta);
        if (lastCol > 0) {
            sheet.addMergedRegion(new CellRangeAddress(2, 2, 0, lastCol));
        }

        Row r3 = sheet.createRow(3);
        r3.setHeightInPoints(8);
        Row r4 = sheet.createRow(4);
        r4.setHeightInPoints(6);
    }

    private static void embedLogo(XSSFWorkbook wb, XSSFSheet sheet) {
        try (InputStream in = ExcelReportBuilder.class.getResourceAsStream("/brand/signatory-logo.png")) {
            if (in == null) return;
            byte[] bytes = IOUtils.toByteArray(in);
            int pictureIdx = wb.addPicture(bytes, Workbook.PICTURE_TYPE_PNG);
            XSSFDrawing drawing = sheet.createDrawingPatriarch();
            XSSFClientAnchor anchor = new XSSFClientAnchor(0, 0, 0, 0, 0, 0, 2, 2);
            anchor.setAnchorType(ClientAnchor.AnchorType.MOVE_AND_RESIZE);
            XSSFPicture pict = drawing.createPicture(anchor, pictureIdx);
            pict.resize(0.85);
        } catch (IOException ignored) {}
    }

    private static void writeTable(
            XSSFSheet sheet,
            PaletteStyles styles,
            int headerRowIdx,
            List<ColumnDef> columns,
            List<List<Object>> rows,
            Map<Integer, BigDecimal> currencyTotals,
            String countLabel
    ) {
        Row headerRow = sheet.createRow(headerRowIdx);
        headerRow.setHeightInPoints(24);
        for (int c = 0; c < columns.size(); c++) {
            ColumnDef col = columns.get(c);
            sheet.setColumnWidth(c, col.widthChars() * 256);
            Cell cell = headerRow.createCell(c);
            cell.setCellValue(col.header());
            cell.setCellStyle(styles.header);
        }

        int rowIdx = headerRowIdx + 1;
        for (int r = 0; r < rows.size(); r++) {
            Row row = sheet.createRow(rowIdx++);
            boolean banded = (r % 2 == 1);
            List<Object> vals = rows.get(r);
            for (int c = 0; c < columns.size(); c++) {
                ColumnDef col = columns.get(c);
                Object val = c < vals.size() ? vals.get(c) : null;
                Cell cell = row.createCell(c);

                if (col.type() == ColumnType.CURRENCY) {
                    BigDecimal bd = toBigDecimal(val);
                    cell.setCellValue(bd != null ? bd.doubleValue() : 0.0);
                    cell.setCellStyle(banded ? styles.currencyBanded : styles.currency);
                } else if (col.type() == ColumnType.INTEGER) {
                    long num = val instanceof Number n ? n.longValue() : 0L;
                    cell.setCellValue(num);
                    cell.setCellStyle(banded ? styles.integerBanded : styles.integer);
                } else if (col.type() == ColumnType.DATE) {
                    String dt = formatDateVal(val);
                    cell.setCellValue(dt);
                    cell.setCellStyle(banded ? styles.dateBanded : styles.date);
                } else if (col.type() == ColumnType.STATUS) {
                    String st = val != null ? val.toString() : "";
                    cell.setCellValue(st.replace('_', ' '));
                    cell.setCellStyle(styles.statusStyle(st));
                } else {
                    cell.setCellValue(val != null ? val.toString() : "");
                    cell.setCellStyle(banded ? styles.textBanded : styles.text);
                }
            }
        }

        // Summary / Totals row
        if (!rows.isEmpty()) {
            Row totalRow = sheet.createRow(rowIdx);
            totalRow.setHeightInPoints(22);
            for (int c = 0; c < columns.size(); c++) {
                Cell cell = totalRow.createCell(c);
                if (c == 0) {
                    cell.setCellValue(countLabel != null ? countLabel : ("Total Rows: " + rows.size()));
                    cell.setCellStyle(styles.totalText);
                } else if (currencyTotals != null && currencyTotals.containsKey(c)) {
                    String colLetter = org.apache.poi.ss.util.CellReference.convertNumToColString(c);
                    int firstDataExcelRow = headerRowIdx + 2;
                    int lastDataExcelRow = headerRowIdx + 1 + rows.size();
                    cell.setCellFormula(String.format("SUM(%s%d:%s%d)", colLetter, firstDataExcelRow, colLetter, lastDataExcelRow));
                    cell.setCellStyle(styles.totalCurrency);
                } else {
                    cell.setCellStyle(styles.totalText);
                }
            }
        }

        sheet.createFreezePane(0, headerRowIdx + 1);
        int lastDataRow = Math.max(headerRowIdx, headerRowIdx + rows.size());
        sheet.setAutoFilter(new CellRangeAddress(headerRowIdx, lastDataRow, 0, Math.max(0, columns.size() - 1)));
    }

    private static void configurePrintAndWatermark(XSSFSheet sheet, int headerRowIdx, int lastCol, String reportTitle) {
        PrintSetup ps = sheet.getPrintSetup();
        ps.setLandscape(true);
        ps.setPaperSize(PrintSetup.A4_PAPERSIZE);
        ps.setFitWidth((short) 1);
        ps.setFitHeight((short) 0);
        sheet.setFitToPage(true);
        sheet.setRepeatingRows(new CellRangeAddress(headerRowIdx, headerRowIdx, 0, lastCol));

        // Subtle watermark-style header & branded footer on every printed page
        Header header = sheet.getHeader();
        header.setCenter("&\"SansSerif,Bold\"&8&KCCCCCCSIGNATORY  ·  " + reportTitle.toUpperCase());

        Footer footer = sheet.getFooter();
        footer.setLeft("Generated by Signatory");
        footer.setCenter("&D");
        footer.setRight("Page &P of &N");
    }

    private static BigDecimal toBigDecimal(Object val) {
        if (val == null) return BigDecimal.ZERO;
        if (val instanceof BigDecimal bd) return bd;
        if (val instanceof Number n) return BigDecimal.valueOf(n.doubleValue());
        try {
            return new BigDecimal(val.toString());
        } catch (NumberFormatException e) {
            return BigDecimal.ZERO;
        }
    }

    private static String formatDateVal(Object val) {
        if (val == null) return "—";
        if (val instanceof LocalDate ld) return ld.toString();
        if (val instanceof Instant inst) return TS_FMT.format(inst);
        return val.toString();
    }

    private static String sanitizeSheetName(String name) {
        String s = name.replaceAll("[\\\\/?*\\[\\]:]", "-");
        return s.length() > 31 ? s.substring(0, 31) : s;
    }

    private static final class PaletteStyles {
        final XSSFCellStyle title;
        final XSSFCellStyle subtitle;
        final XSSFCellStyle meta;
        final XSSFCellStyle header;
        final XSSFCellStyle text;
        final XSSFCellStyle textBanded;
        final XSSFCellStyle date;
        final XSSFCellStyle dateBanded;
        final XSSFCellStyle integer;
        final XSSFCellStyle integerBanded;
        final XSSFCellStyle currency;
        final XSSFCellStyle currencyBanded;
        final XSSFCellStyle totalText;
        final XSSFCellStyle totalCurrency;
        final XSSFCellStyle statusGreen;
        final XSSFCellStyle statusAmber;
        final XSSFCellStyle statusRed;
        final XSSFCellStyle statusBlue;
        final XSSFCellStyle statusNeutral;

        PaletteStyles(XSSFWorkbook wb) {
            DataFormat df = wb.createDataFormat();

            XSSFFont fTitle = wb.createFont();
            fTitle.setFontName("Calibri");
            fTitle.setFontHeightInPoints((short) 16);
            fTitle.setBold(true);
            fTitle.setColor(new XSSFColor(new byte[]{0x17, 0x17, 0x17}, null));

            XSSFFont fSub = wb.createFont();
            fSub.setFontName("Calibri");
            fSub.setFontHeightInPoints((short) 10);
            fSub.setColor(new XSSFColor(new byte[]{0x52, 0x52, 0x52}, null));

            XSSFFont fHeader = wb.createFont();
            fHeader.setFontName("Calibri");
            fHeader.setFontHeightInPoints((short) 10);
            fHeader.setBold(true);
            fHeader.setColor(IndexedColors.WHITE.getIndex());

            XSSFFont fBody = wb.createFont();
            fBody.setFontName("Calibri");
            fBody.setFontHeightInPoints((short) 10);
            fBody.setColor(new XSSFColor(new byte[]{0x17, 0x17, 0x17}, null));

            XSSFFont fBold = wb.createFont();
            fBold.setFontName("Calibri");
            fBold.setFontHeightInPoints((short) 10);
            fBold.setBold(true);
            fBold.setColor(new XSSFColor(new byte[]{0x17, 0x17, 0x17}, null));

            title = wb.createCellStyle();
            title.setFont(fTitle);
            title.setVerticalAlignment(VerticalAlignment.CENTER);

            subtitle = wb.createCellStyle();
            subtitle.setFont(fSub);
            subtitle.setVerticalAlignment(VerticalAlignment.CENTER);

            meta = wb.createCellStyle();
            meta.setFont(fSub);
            meta.setFillForegroundColor(new XSSFColor(new byte[]{(byte) 0xF4, (byte) 0xF4, (byte) 0xF1}, null));
            meta.setFillPattern(FillPatternType.SOLID_FOREGROUND);

            header = wb.createCellStyle();
            header.setFont(fHeader);
            header.setFillForegroundColor(new XSSFColor(new byte[]{0x17, 0x17, 0x17}, null));
            header.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            header.setVerticalAlignment(VerticalAlignment.CENTER);
            header.setAlignment(HorizontalAlignment.LEFT);
            applyThinBorder(header);

            XSSFColor bandBg = new XSSFColor(new byte[]{(byte) 0xF8, (byte) 0xF8, (byte) 0xF6}, null);

            text = baseCell(wb, fBody, null);
            text.setWrapText(true);
            textBanded = baseCell(wb, fBody, bandBg);
            textBanded.setWrapText(true);

            date = baseCell(wb, fBody, null);
            date.setAlignment(HorizontalAlignment.CENTER);
            dateBanded = baseCell(wb, fBody, bandBg);
            dateBanded.setAlignment(HorizontalAlignment.CENTER);

            integer = baseCell(wb, fBody, null);
            integer.setAlignment(HorizontalAlignment.RIGHT);
            integer.setDataFormat(df.getFormat("#,##0"));
            integerBanded = baseCell(wb, fBody, bandBg);
            integerBanded.setAlignment(HorizontalAlignment.RIGHT);
            integerBanded.setDataFormat(df.getFormat("#,##0"));

            currency = baseCell(wb, fBody, null);
            currency.setAlignment(HorizontalAlignment.RIGHT);
            currency.setDataFormat(df.getFormat("#,##0.00"));
            currencyBanded = baseCell(wb, fBody, bandBg);
            currencyBanded.setAlignment(HorizontalAlignment.RIGHT);
            currencyBanded.setDataFormat(df.getFormat("#,##0.00"));

            XSSFColor totalBg = new XSSFColor(new byte[]{(byte) 0xEF, (byte) 0xEF, (byte) 0xEC}, null);
            totalText = baseCell(wb, fBold, totalBg);
            totalCurrency = baseCell(wb, fBold, totalBg);
            totalCurrency.setAlignment(HorizontalAlignment.RIGHT);
            totalCurrency.setDataFormat(df.getFormat("#,##0.00"));

            statusGreen = statusBadgeStyle(wb, new byte[]{(byte) 0xDC, (byte) 0xFC, (byte) 0xE7}, new byte[]{0x15, (byte) 0x80, 0x3D});
            statusAmber = statusBadgeStyle(wb, new byte[]{(byte) 0xFE, (byte) 0xF3, (byte) 0xC7}, new byte[]{(byte) 0xB4, 0x53, 0x09});
            statusRed = statusBadgeStyle(wb, new byte[]{(byte) 0xFE, (byte) 0xE2, (byte) 0xE2}, new byte[]{(byte) 0xB9, 0x1C, 0x1C});
            statusBlue = statusBadgeStyle(wb, new byte[]{(byte) 0xEF, (byte) 0xF6, (byte) 0xFF}, new byte[]{0x1D, 0x4E, (byte) 0xD8});
            statusNeutral = statusBadgeStyle(wb, new byte[]{(byte) 0xF4, (byte) 0xF4, (byte) 0xF1}, new byte[]{0x52, 0x52, 0x52});
        }

        XSSFCellStyle statusStyle(String rawStatus) {
            String s = rawStatus != null ? rawStatus.toUpperCase() : "";
            return switch (s) {
                case "ACTIVE", "OPEN" -> statusBlue;
                case "APPROVED", "COMPLETED", "SIGNED", "LOW" -> statusGreen;
                case "PENDING", "PENDING_APPROVAL", "EXPIRING_SOON", "IN_PROGRESS", "MEDIUM" -> statusAmber;
                case "EXPIRED", "OVERDUE", "REJECTED", "DECLINED", "TERMINATED", "HIGH", "CRITICAL" -> statusRed;
                default -> statusNeutral;
            };
        }

        private XSSFCellStyle baseCell(XSSFWorkbook wb, XSSFFont font, XSSFColor bg) {
            XSSFCellStyle st = wb.createCellStyle();
            st.setFont(font);
            st.setVerticalAlignment(VerticalAlignment.CENTER);
            if (bg != null) {
                st.setFillForegroundColor(bg);
                st.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            }
            applyThinBorder(st);
            return st;
        }

        private XSSFCellStyle statusBadgeStyle(XSSFWorkbook wb, byte[] bgRgb, byte[] fgRgb) {
            XSSFFont f = wb.createFont();
            f.setFontName("Calibri");
            f.setFontHeightInPoints((short) 10);
            f.setBold(true);
            f.setColor(new XSSFColor(fgRgb, null));

            XSSFCellStyle st = wb.createCellStyle();
            st.setFont(f);
            st.setAlignment(HorizontalAlignment.CENTER);
            st.setVerticalAlignment(VerticalAlignment.CENTER);
            st.setFillForegroundColor(new XSSFColor(bgRgb, null));
            st.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            applyThinBorder(st);
            return st;
        }

        private void applyThinBorder(XSSFCellStyle st) {
            XSSFColor border = new XSSFColor(new byte[]{(byte) 0xE2, (byte) 0xE2, (byte) 0xDF}, null);
            st.setBorderTop(BorderStyle.THIN);
            st.setBorderBottom(BorderStyle.THIN);
            st.setBorderLeft(BorderStyle.THIN);
            st.setBorderRight(BorderStyle.THIN);
            st.setTopBorderColor(border);
            st.setBottomBorderColor(border);
            st.setLeftBorderColor(border);
            st.setRightBorderColor(border);
        }
    }
}
