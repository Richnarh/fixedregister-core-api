package com.pointregister.identity.application;

import com.pointregister.exception.ApiError;
import com.pointregister.exception.RateLimited;
import com.pointregister.utils.AppTime;
import com.pointregister.utils.JavaUtils;
import org.springframework.http.HttpStatus;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * The rules shared by SMS and email codes (phone verification, backup factors, work email): 6 digits, valid 5
 * minutes, 5 attempts, a resend after 60 seconds and at most 3 sent every 15 minutes per person and purpose. Only a
 * hash is stored, salted with the purpose and owner so equal codes never share a hash.
 */
public final class OneTimeCodes {
    static final Duration TTL = Duration.ofMinutes(5);
    static final Duration RESEND_AFTER = Duration.ofSeconds(60);
    static final Duration WINDOW = Duration.ofMinutes(15);
    static final int MAX_SENDS = 3;
    static final int MAX_ATTEMPTS = 5;

    private OneTimeCodes() {
    }

    /** What the client shows after a code is sent: where it went (masked) and the timers. */
    public record Sent(String destination, long expiresIn, long resendIn) {
    }

    static Sent sent(String destination, Duration ttl) {
        return new Sent(destination, ttl.toSeconds(), RESEND_AFTER.toSeconds());
    }

    /**
     * 429 with {@code Retry-After} when the newest code is under 60 seconds old, or 3 were sent in the last 15 minutes.
     * {@code recent} are the creation times of the codes sent in the window, newest first.
     */
    static void checkSend(List<OffsetDateTime> recent) {
        OffsetDateTime now = AppTime.now();
        if (!recent.isEmpty() && recent.getFirst().plus(RESEND_AFTER).isAfter(now)) {
            throw new RateLimited("Wait a minute before asking for another code.",
                    Math.max(1, Duration.between(now, recent.getFirst().plus(RESEND_AFTER)).toSeconds()));
        }
        if (recent.size() >= MAX_SENDS) {
            OffsetDateTime oldest = recent.get(MAX_SENDS - 1);
            throw new RateLimited("Too many codes were sent. Try again in a few minutes.",
                    Math.max(1, Duration.between(now, oldest.plus(WINDOW)).toSeconds()));
        }
    }

    static String newCode() {
        return JavaUtils.getOtp();
    }

    static String hash(String scope, String code) {
        return JavaUtils.sha256(scope + ":" + (code == null ? "" : code.replaceAll("\\s", "")));
    }

    static boolean matches(String storedHash, String scope, String code) {
        return MessageDigest.isEqual(storedHash.getBytes(StandardCharsets.UTF_8), hash(scope, code).getBytes(StandardCharsets.UTF_8));
    }

    static ApiError wrong() {
        return new ApiError(HttpStatus.BAD_REQUEST, "That code is not right. Try again.", "CODE_INVALID");
    }

    static ApiError expired() {
        return new ApiError(HttpStatus.BAD_REQUEST, "This code has expired or was tried too often. Ask for a new one.", "CODE_EXPIRED");
    }

    /** Serialises code sending per person and purpose, so concurrent requests cannot both pass the send limits. */
    static void lock(com.pointregister.factory.CrudService cs, String key) {
        cs.sql("SELECT pg_advisory_xact_lock(hashtextextended(:key, 0)) IS NOT NULL").param("key", key).scalar(Boolean.class);
    }
}
