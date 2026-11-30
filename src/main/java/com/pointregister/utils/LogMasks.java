package com.pointregister.utils;

/**
 * Values that may go into a log line. The spec allows no passwords, tokens, codes or personal data in logs, so
 * addresses are masked and free text is made safe for one line.
 */
public final class LogMasks {
    private LogMasks() {
    }

    /** {@code jane.doe@example.com} becomes {@code j***@example.com}: enough to tell domains apart, not who it is. */
    public static String email(String address) {
        if (address == null || address.isBlank()) return "***";
        String a = address.trim();
        int at = a.lastIndexOf('@');
        if (at <= 0 || at == a.length() - 1) return "***";
        return a.charAt(0) + "***" + a.substring(at).replaceAll("\\p{Cntrl}", "?");
    }

    /** Several addresses, each masked. */
    public static String emails(String[] addresses) {
        if (addresses == null || addresses.length == 0) return "[]";
        StringBuilder out = new StringBuilder("[");
        for (int i = 0; i < addresses.length; i++) {
            if (i > 0) out.append(", ");
            out.append(email(addresses[i]));
        }
        return out.append(']').toString();
    }

    /** The local part of an address, any characters an address allows (o'brien@, jöhn@), up to the @. */
    private static final java.util.regex.Pattern EMAIL_LOCAL = java.util.regex.Pattern.compile("([^\\s<>\"(),;:@\\[\\]])[^\\s<>\"(),;:@\\[\\]]*@");
    /** The same in a URL-encoded value (jane%40example.com). */
    private static final java.util.regex.Pattern EMAIL_LOCAL_ENCODED = java.util.regex.Pattern.compile("([^\\s<>\"(),;:@/?&=\\[\\]])[^\\s<>\"(),;:@/?&=\\[\\]]*?%40", java.util.regex.Pattern.CASE_INSENSITIVE);

    /**
     * Free text (an exception message, a subject) for one log line: email addresses in it masked (mail servers echo
     * the recipient in their errors), control characters (CR/LF could forge entries) shown as '?', capped at 200.
     */
    public static String safe(String s) {
        if (s == null) return null;
        String masked = EMAIL_LOCAL_ENCODED.matcher(s).replaceAll("$1***%40");
        String clean = EMAIL_LOCAL.matcher(masked).replaceAll("$1***@").replaceAll("\\p{Cntrl}", "?");
        return clean.length() > 200 ? clean.substring(0, 200) + "…" : clean;
    }
}
