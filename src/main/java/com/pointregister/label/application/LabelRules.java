package com.pointregister.label.application;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/** What a label prints, and how a scanned value becomes a code. No database, no Spring. */
public final class LabelRules {
    /** Longest code a scan may carry (asset codes are at most 60 characters). */
    static final int MAX_CODE = 60;

    private LabelRules() {
    }

    /** The code a label shows and encodes: the asset code, else its tag code; null when it has neither. */
    public static String printedCode(String code, String tagCode) {
        if (code != null && !code.isBlank()) return code.trim();
        if (tagCode != null && !tagCode.isBlank()) return tagCode.trim();
        return null;
    }

    /** Whether a Code 128 barcode can hold the code: printable ASCII only (space to tilde). */
    public static boolean barcodable(String code) {
        return code != null && !code.isEmpty() && code.chars().allMatch(c -> c >= 32 && c <= 126);
    }

    /** "Branch - Category", or whichever of the two there is. */
    public static String detail(String branch, String category) {
        boolean b = branch != null && !branch.isBlank();
        boolean c = category != null && !category.isBlank();
        if (b && c) return branch.trim() + " - " + category.trim();
        return b ? branch.trim() : c ? category.trim() : "";
    }

    /**
     * The code in a scanned value: the value itself, or the last path part of a label URL such as
     * {@code https://app.pointregister.com/scan/DESK-00042?o=ORG-ABC123} (any host: the URL is only read, never followed).
     * Null for blank or too long.
     */
    public static String codeFromScan(String scanned) {
        if (scanned == null) return null;
        String value = scanned.strip();
        String lower = value.toLowerCase(Locale.ROOT);
        if (lower.startsWith("http://") || lower.startsWith("https://")) {
            try {
                String path = URI.create(value).getRawPath();
                int at = path == null ? -1 : path.lastIndexOf("/scan/");
                value = at < 0 ? "" : URLDecoder.decode(path.substring(at + "/scan/".length()), StandardCharsets.UTF_8);
            } catch (IllegalArgumentException e) {
                return null;
            }
        }
        value = value.strip();
        if (value.isEmpty() || value.length() > MAX_CODE) return null;
        return value;
    }
}
