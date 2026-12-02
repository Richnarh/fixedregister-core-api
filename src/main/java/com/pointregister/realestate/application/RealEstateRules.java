package com.pointregister.realestate.application;

import com.pointregister.exception.ApiError;
import com.pointregister.realestate.domain.ReLease;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Locale;

/** The Real Estate pack's rules: lease and document states, monthly rent. No Spring, no database. */
public final class RealEstateRules {
    /** A lease is reminded about this many days before it ends. */
    public static final int LEASE_WARNING_DAYS = 60;
    /** A document is reminded about this many days before it expires. */
    public static final int DOCUMENT_WARNING_DAYS = 30;

    /** CURRENT, ENDING (within the warning), OVERDUE (its end has passed and the tenant is still recorded), ENDED. */
    public enum LeaseState { CURRENT, ENDING, OVERDUE, ENDED }

    /** NONE (no expiry), VALID, EXPIRING (within the warning), EXPIRED. */
    public enum ExpiryState { NONE, VALID, EXPIRING, EXPIRED }

    private RealEstateRules() {
    }

    public static LeaseState leaseState(ReLease.Status status, LocalDate endsOn, LocalDate today) {
        if (status == ReLease.Status.ENDED) return LeaseState.ENDED;
        if (endsOn.isBefore(today)) return LeaseState.OVERDUE;
        return ChronoUnit.DAYS.between(today, endsOn) <= LEASE_WARNING_DAYS ? LeaseState.ENDING : LeaseState.CURRENT;
    }

    public static ExpiryState expiry(LocalDate expiresOn, LocalDate today) {
        if (expiresOn == null) return ExpiryState.NONE;
        if (expiresOn.isBefore(today)) return ExpiryState.EXPIRED;
        return ChronoUnit.DAYS.between(today, expiresOn) <= DOCUMENT_WARNING_DAYS ? ExpiryState.EXPIRING : ExpiryState.VALID;
    }

    /** The rent as a month's: a quarter's over 3, a year's over 12. */
    public static BigDecimal monthly(BigDecimal amount, ReLease.RentPeriod period) {
        if (amount == null) return BigDecimal.ZERO;
        return switch (period == null ? ReLease.RentPeriod.MONTHLY : period) {
            case MONTHLY -> amount.setScale(2, RoundingMode.HALF_UP);
            case QUARTERLY -> amount.divide(BigDecimal.valueOf(3), 2, RoundingMode.HALF_UP);
            case YEARLY -> amount.divide(BigDecimal.valueOf(12), 2, RoundingMode.HALF_UP);
        };
    }

    static String text(String s, int max, String code) {
        if (s == null || s.isBlank()) return null;
        String t = s.strip();
        if (t.length() > max) throw new ApiError(HttpStatus.BAD_REQUEST, "At most " + max + " characters.", code);
        return t;
    }

    static String required(String s, int max, String code, String message) {
        String t = text(s, max, code);
        if (t == null) throw new ApiError(HttpStatus.BAD_REQUEST, message, code);
        return t;
    }

    static String currency(String c) {
        if (c == null || c.isBlank()) return "GHS";
        String k = c.trim().toUpperCase(Locale.ROOT);
        if (!k.matches("^[A-Z]{3}$")) throw new ApiError(HttpStatus.BAD_REQUEST, "A currency is three letters, like GHS.", "CURRENCY_INVALID");
        return k;
    }
}
