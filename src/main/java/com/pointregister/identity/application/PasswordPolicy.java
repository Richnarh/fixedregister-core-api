package com.pointregister.identity.application;

import com.pointregister.exception.ApiError;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Passwords need at least 10 characters and must not be common. "Common" is three checks:
 * <ul>
 *   <li>the breached list ({@code security/breached-passwords.txt}): about 118,000 passwords of 10 or more
 *       characters from a published dump of real passwords, compared case-insensitively;</li>
 *   <li>the exact list ({@code security/common-passwords.txt}): digit runs, repeats, keyboard walks;</li>
 *   <li>the word rule ({@code security/common-words.txt}): a common word padded only with digits and symbols, or
 *       doubled, leetspeak included, so {@code Football2026!}, {@code P@ssw0rd123} and {@code passwordpassword} are
 *       refused while a passphrase such as {@code correct horse battery} is not;</li>
 * </ul>
 * plus a password that is one character repeated.
 */
@Component
public class PasswordPolicy {
    public static final int MIN_LENGTH = 10;
    private static final int MAX_LENGTH = 128;
    private static final Pattern EDGES = Pattern.compile("^[^a-z]+|[^a-z]+$");
    private static final Pattern NON_LETTERS = Pattern.compile("[^a-z]");

    private final Set<String> common;
    private final Set<String> words;
    /** Sorted for binary search: a sorted array holds the large list in about half the memory of a hash set. */
    private final String[] breached;

    public PasswordPolicy() throws IOException {
        this.common = load("security/common-passwords.txt");
        this.words = load("security/common-words.txt");
        String[] list = load("security/breached-passwords.txt").toArray(String[]::new);
        Arrays.sort(list);
        this.breached = list;
    }

    /** How many breached passwords are loaded (0 when the resource is missing: a packaging fault, see the test). */
    int breachedCount() {
        return breached.length;
    }

    public void check(String password) {
        if (password == null || password.length() < MIN_LENGTH) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Use at least " + MIN_LENGTH + " characters for your password.", "PASSWORD_TOO_SHORT");
        }
        if (password.length() > MAX_LENGTH) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Use at most " + MAX_LENGTH + " characters for your password.", "PASSWORD_TOO_LONG");
        }
        if (isCommon(password)) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "This password is too common. Choose another.", "PASSWORD_TOO_COMMON");
        }
    }

    boolean isCommon(String password) {
        String lower = password.toLowerCase(Locale.ROOT);
        if (common.contains(lower)) return true;
        if (Arrays.binarySearch(breached, lower) >= 0) return true;
        if (lower.chars().distinct().count() == 1) return true;
        for (String candidate : candidates(lower)) {
            if (candidate.isEmpty()) continue;
            if (words.contains(candidate)) return true;
            int half = candidate.length() / 2;
            if (candidate.length() % 2 == 0 && candidate.substring(0, half).equals(candidate.substring(half))
                    && words.contains(candidate.substring(0, half))) return true;
        }
        return false;
    }

    /**
     * The words a password may be built on: the letters between the padding, with up to two padding characters at
     * either end read as leetspeak ({@code 0range}, {@code footbal1}), each with 1 read as i and as l; and all its
     * letters run together ({@code Password1Password1} gives {@code passwordpassword}).
     */
    static Set<String> candidates(String lower) {
        Set<String> out = new HashSet<>();
        int start = 0;
        while (start < lower.length() && !Character.isLetter(lower.charAt(start))) start++;
        int end = lower.length();
        while (end > start && !Character.isLetter(lower.charAt(end - 1))) end--;
        if (start >= end) return out;
        for (int left = 0; left <= Math.min(2, start); left++) {
            for (int right = 0; right <= Math.min(2, lower.length() - end); right++) {
                String slice = lower.substring(start - left, end + right);
                out.add(letters(slice, 'i'));
                out.add(letters(slice, 'l'));
            }
        }
        out.add(NON_LETTERS.matcher(lower).replaceAll(""));
        return out;
    }

    private static String letters(String s, char one) {
        StringBuilder sb = new StringBuilder(s.length());
        for (char c : s.toCharArray()) {
            sb.append(switch (c) {
                case '0' -> 'o';
                case '1' -> one;
                case '!' -> 'i';
                case '3' -> 'e';
                case '4', '@' -> 'a';
                case '5', '$' -> 's';
                case '7' -> 't';
                default -> c;
            });
        }
        return NON_LETTERS.matcher(sb).replaceAll("");
    }

    /** The word inside the padding: digits and symbols at either end stripped, then leetspeak undone. */
    static String core(String lower) {
        String inner = EDGES.matcher(lower).replaceAll("");
        StringBuilder sb = new StringBuilder(inner.length());
        for (char c : inner.toCharArray()) {
            sb.append(switch (c) {
                case '0' -> 'o';
                case '1', '!' -> 'i';
                case '3' -> 'e';
                case '4', '@' -> 'a';
                case '5', '$' -> 's';
                case '7' -> 't';
                default -> c;
            });
        }
        return NON_LETTERS.matcher(sb).replaceAll("");
    }

    private static Set<String> load(String path) throws IOException {
        Set<String> values = new HashSet<>();
        ClassPathResource resource = new ClassPathResource(path);
        if (!resource.exists()) return values;
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(resource.getInputStream(), StandardCharsets.UTF_8))) {
            reader.lines().map(String::trim).filter(s -> !s.isEmpty() && !s.startsWith("#"))
                    .map(s -> s.toLowerCase(Locale.ROOT)).forEach(values::add);
        }
        return values;
    }
}
