package com.signatory.common;

import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Shared RFC-4180 CSV serializer with spreadsheet formula-injection protection
 * and UTF-8 BOM prepended for reliable Microsoft Excel opening.
 */
public final class CsvUtils {

    private CsvUtils() {}

    public static String escapeCell(Object val) {
        if (val == null) return "";
        String str = val.toString();
        if (!str.isEmpty() && (str.charAt(0) == '=' || str.charAt(0) == '+' || str.charAt(0) == '-' || str.charAt(0) == '@')) {
            str = "'" + str;
        }
        boolean needsQuotes = str.contains(",") || str.contains("\"") || str.contains("\n") || str.contains("\r");
        if (needsQuotes) {
            return "\"" + str.replace("\"", "\"\"") + "\"";
        }
        return str;
    }

    public static byte[] toCsvWithBom(List<String> headers, List<Object[]> rows) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < headers.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append(escapeCell(headers.get(i)));
        }
        sb.append('\n');

        for (Object[] row : rows) {
            for (int i = 0; i < row.length; i++) {
                if (i > 0) sb.append(',');
                sb.append(escapeCell(row[i]));
            }
            sb.append('\n');
        }

        byte[] csvBytes = sb.toString().getBytes(StandardCharsets.UTF_8);
        byte[] withBom = new byte[3 + csvBytes.length];
        withBom[0] = (byte) 0xEF;
        withBom[1] = (byte) 0xBB;
        withBom[2] = (byte) 0xBF;
        System.arraycopy(csvBytes, 0, withBom, 3, csvBytes.length);
        return withBom;
    }
}
