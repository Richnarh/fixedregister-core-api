package com.pointregister.maintenance.application;

import com.pointregister.exception.ApiError;
import org.springframework.http.HttpStatus;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;

/**
 * Fault reports that need no database: the asset's public QR token (random; only its hash is stored), the public
 * form's fields, and the reporter's address kept only as a salted hash (for rate limits and abuse checks).
 */
public final class FaultRules {
    public static final int DESCRIPTION_MAX = 2000;
    public static final int MAX_PUBLIC_PHOTOS = 3;

    private FaultRules() {
    }

    /** A new public token: 32 random URL-safe characters (192 bits), shown once in the asset's QR link. */
    public static String newToken(SecureRandom random) {
        byte[] bytes = new byte[24];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /** Whether a path segment can be a token at all (anything else is 404 without a lookup). */
    public static boolean looksLikeToken(String token) {
        return token != null && token.matches("^[A-Za-z0-9_-]{32}$");
    }

    /** The stored form of a token: its SHA-256, hex. */
    public static String hash(String token) {
        return sha256(token);
    }

    /** The stored form of a reporter's address: SHA-256 of a server secret and the address, so it cannot be read back. */
    public static String ipHash(String secret, String ip) {
        return ip == null ? null : sha256(secret + "|" + ip);
    }

    /** The description as stored (trimmed); 400 {@code DESCRIPTION_REQUIRED} or {@code DESCRIPTION_TOO_LONG}. */
    public static String description(String text) {
        String d = text == null ? "" : text.strip();
        if (d.isEmpty()) throw new ApiError(HttpStatus.BAD_REQUEST, "Describe the fault.", "DESCRIPTION_REQUIRED");
        if (d.length() > DESCRIPTION_MAX) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "At most " + DESCRIPTION_MAX + " characters.", "DESCRIPTION_TOO_LONG");
        }
        return d;
    }

    /** 400 {@code USABLE_REQUIRED}: whether the asset can still be used decides if downtime starts. */
    public static boolean usable(Boolean usable) {
        if (usable == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Say whether it can still be used.", "USABLE_REQUIRED");
        return usable;
    }

    /** An optional reporter name: trimmed, at most 120 characters, null when blank (400 {@code NAME_TOO_LONG}). */
    public static String reporterName(String name) {
        if (name == null || name.isBlank()) return null;
        String n = name.strip();
        if (n.length() > 120) throw new ApiError(HttpStatus.BAD_REQUEST, "At most 120 characters.", "NAME_TOO_LONG");
        return n;
    }

    /** An optional phone: digits, spaces, + - ( ), 7 to 20 digits; null when blank (400 {@code PHONE_INVALID}). */
    public static String reporterPhone(String phone) {
        if (phone == null || phone.isBlank()) return null;
        String p = phone.strip();
        long digits = p.chars().filter(Character::isDigit).count();
        if (p.length() > 30 || !p.matches("^[+0-9 ()-]+$") || digits < 7 || digits > 20) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Enter a phone number, or leave it out.", "PHONE_INVALID");
        }
        return p;
    }

    /** FR-2026-00001: the year and the organisation's counter. */
    public static String reference(int year, long n) {
        return String.format(Locale.ROOT, "FR-%d-%05d", year, n);
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
