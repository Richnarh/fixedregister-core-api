package com.pointregister.asset.application;

import com.pointregister.exception.ApiError;
import org.springframework.http.HttpStatus;

import java.time.LocalDate;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Asset codes without the database: their form, the uniqueness scopes, and code patterns.
 * <p>
 * A code is 1 to 60 of {@code A-Z 0-9 - _ / .}, stored in capitals and trimmed, so {@code sch-dsk-1} and
 * {@code SCH-DSK-1} are the same code. A pattern builds codes from tokens and literal text:
 * <ul>
 *   <li>{@code {SECTOR}}: the sector code; {@code {CAT}}: the category code;</li>
 *   <li>{@code {BRANCH}}: the branch code, or its tree label (B1, B4) when it has none;</li>
 *   <li>{@code {YYYY}}, {@code {YY}}: the year of registration;</li>
 *   <li>{@code {SEQ:n}}: the counter, zero-padded to n digits (1 to 9); exactly once per pattern.</li>
 * </ul>
 * The counter belongs to everything before and after it once rendered (its prefix), within the scope: with
 * {@code {CAT}-{SEQ:4}} desks count DESKS-0001, DESKS-0002 and computers COMPUTERS-0001 on their own.
 */
public final class AssetCodes {
    public static final int MAX = 60;
    public static final String DEFAULT_PATTERN = "{CAT}-{SEQ:5}";
    private static final Pattern CODE = Pattern.compile("^[A-Z0-9][A-Z0-9\\-_/.]{0,59}$");
    private static final Pattern TOKEN = Pattern.compile("\\{([A-Z]+)(?::(\\d+))?}");
    private static final Pattern LITERAL = Pattern.compile("^[A-Z0-9\\-_/.]*$");

    /** How far a code must be unique. */
    public enum Scope { ORGANISATION, SECTOR, BRANCH }

    private AssetCodes() {
    }

    /** The code as stored (trimmed, capitals); 400 {@code ASSET_CODE_INVALID} when it does not fit the form. */
    public static String normalise(String code) {
        String c = code == null ? "" : code.trim().toUpperCase(Locale.ROOT);
        if (!CODE.matcher(c).matches()) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "An asset code is 1 to " + MAX + " letters, digits or - _ / . and starts with a "
                    + "letter or digit.", "ASSET_CODE_INVALID");
        }
        return c;
    }

    /** Whether {@link #normalise} would accept it. */
    public static boolean valid(String code) {
        String c = code == null ? "" : code.trim().toUpperCase(Locale.ROOT);
        return CODE.matcher(c).matches();
    }

    /** Within which set a code must be unique: the whole organisation, one sector, or one branch. */
    public static String scopeKey(Scope scope, String sectorCode, UUID branchId) {
        return switch (scope) {
            case ORGANISATION -> "ORG";
            case SECTOR -> "S:" + sectorCode;
            case BRANCH -> "B:" + branchId;
        };
    }

    /** What a pattern needs to render one code. */
    public record Parts(String sectorCode, String branchCode, String categoryCode, LocalDate date) {
    }

    /** A pattern split at its counter: the text before and after it, and the counter's width. */
    public record Template(String prefix, String suffix, int width) {
        public String render(long seq) {
            return prefix + pad(seq, width) + suffix;
        }
    }

    /**
     * Checks a pattern and returns it in capitals. 400 {@code CODE_PATTERN_INVALID} for an unknown token, a {SEQ}
     * missing, repeated or of the wrong width, text outside the code alphabet, or codes that could exceed 60 characters
     * with a 20-character sector, branch and category code.
     */
    public static String checkPattern(String pattern) {
        String p = pattern == null ? "" : pattern.trim().toUpperCase(Locale.ROOT);
        if (p.isEmpty() || p.length() > 100) throw invalidPattern("Enter a pattern of at most 100 characters.");
        if (!(p.charAt(0) == '{' || Character.isLetterOrDigit(p.charAt(0)))) {
            throw invalidPattern("A code starts with a letter or digit: begin the pattern with one or with a token.");
        }
        Matcher m = TOKEN.matcher(p);
        int seqCount = 0;
        int longest = 0;
        int last = 0;
        StringBuilder literal = new StringBuilder();
        while (m.find()) {
            literal.append(p, last, m.start());
            longest += m.start() - last;
            last = m.end();
            String name = m.group(1);
            String arg = m.group(2);
            switch (name) {
                case "SEQ" -> {
                    if (arg == null) throw invalidPattern("Write the counter as {SEQ:n}, n from 1 to 9.");
                    int width = Integer.parseInt(arg);
                    if (width < 1 || width > 9) throw invalidPattern("The counter's width n in {SEQ:n} is 1 to 9.");
                    seqCount++;
                    longest += Math.max(width, 10);
                }
                case "SECTOR", "BRANCH", "CAT" -> {
                    if (arg != null) throw invalidPattern("{" + name + "} takes no width.");
                    longest += 20;
                }
                case "YYYY" -> longest += 4;
                case "YY" -> longest += 2;
                default -> throw invalidPattern("Unknown token {" + name + "}: use {SECTOR}, {BRANCH}, {CAT}, {YYYY}, {YY} or {SEQ:n}.");
            }
        }
        literal.append(p.substring(last));
        longest += p.length() - last;
        if (seqCount != 1) throw invalidPattern("A pattern has exactly one counter, {SEQ:n}.");
        if (literal.indexOf("{") >= 0 || literal.indexOf("}") >= 0 || !LITERAL.matcher(literal).matches()) {
            throw invalidPattern("Between the tokens use only letters, digits and - _ / .");
        }
        if (longest > MAX) throw invalidPattern("Codes from this pattern could be longer than " + MAX + " characters.");
        return p;
    }

    /** The pattern with every token but the counter filled in. */
    public static Template template(String pattern, Parts parts) {
        String p = checkPattern(pattern);
        Matcher m = TOKEN.matcher(p);
        StringBuilder prefix = new StringBuilder();
        StringBuilder suffix = new StringBuilder();
        StringBuilder current = prefix;
        int width = 0;
        int last = 0;
        while (m.find()) {
            current.append(p, last, m.start());
            last = m.end();
            switch (m.group(1)) {
                case "SEQ" -> {
                    width = Integer.parseInt(m.group(2));
                    current = suffix;
                }
                case "SECTOR" -> current.append(clean(parts.sectorCode()));
                case "BRANCH" -> current.append(clean(parts.branchCode()));
                case "CAT" -> current.append(clean(parts.categoryCode()));
                case "YYYY" -> current.append(parts.date().getYear());
                case "YY" -> current.append(String.format("%02d", parts.date().getYear() % 100));
                default -> throw new IllegalStateException("checked above");
            }
        }
        current.append(p.substring(last));
        return new Template(prefix.toString(), suffix.toString(), width);
    }

    /** The key of the counter a template draws from: its scope and its text around the counter. */
    public static String counterKey(String scopeKey, Template t) {
        return scopeKey + "|" + t.prefix() + "{" + t.width() + "}" + t.suffix();
    }

    /** A token's value in the code alphabet: capitals, anything else dropped, at most 20 characters; X when empty. */
    static String clean(String value) {
        String v = value == null ? "" : value.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9\\-_/.]", "")
                .replaceAll("^[^A-Z0-9]+", "");
        if (v.length() > 20) v = v.substring(0, 20);
        return v.isEmpty() ? "X" : v;
    }

    static String pad(long seq, int width) {
        String s = Long.toString(seq);
        return s.length() >= width ? s : "0".repeat(width - s.length()) + s;
    }

    private static ApiError invalidPattern(String message) {
        return new ApiError(HttpStatus.BAD_REQUEST, message, "CODE_PATTERN_INVALID");
    }
}
