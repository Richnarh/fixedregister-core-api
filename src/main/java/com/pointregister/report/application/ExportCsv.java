package com.pointregister.report.application;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * CSV for the data export: RFC 4180 quoting, UTF-8 with a byte-order mark (so spreadsheet programs read accents
 * right), and text that would run as a formula when opened (starting with =, +, -, @, tab or CR) given a leading
 * apostrophe. Pure.
 */
final class ExportCsv {
    private ExportCsv() {
    }

    static void bom(OutputStream out) throws IOException {
        out.write(new byte[]{(byte) 0xEF, (byte) 0xBB, (byte) 0xBF});
    }

    static void row(OutputStream out, List<?> cells) throws IOException {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < cells.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append(cell(cells.get(i)));
        }
        sb.append("\r\n");
        out.write(sb.toString().getBytes(StandardCharsets.UTF_8));
    }

    static String cell(Object v) {
        if (v == null) return "";
        String s = v instanceof String str ? ReportWriter.safeText(str) : String.valueOf(v);
        boolean quote = s.indexOf(',') >= 0 || s.indexOf('"') >= 0 || s.indexOf('\n') >= 0 || s.indexOf('\r') >= 0
                || s.startsWith(" ") || s.endsWith(" ");
        return quote ? '"' + s.replace("\"", "\"\"") + '"' : s;
    }
}
