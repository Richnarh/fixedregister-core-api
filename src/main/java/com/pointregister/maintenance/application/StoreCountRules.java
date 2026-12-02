package com.pointregister.maintenance.application;

import com.pointregister.exception.ApiError;
import com.pointregister.maintenance.domain.StoreCount;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Set;

/** The pure rules of a store count (the stock-take screen in parts mode). */
final class StoreCountRules {
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);

    private StoreCountRules() {
    }

    static String number(int year, long n) {
        return String.format("SC-%d-%05d", year, n);
    }

    /** The name given, or "Count of <store> on <date>"; 400 {@code TEXT_TOO_LONG} past 120 characters. */
    static String name(String given, String storeName, LocalDate today) {
        String n = given == null ? null : given.strip();
        if (n == null || n.isEmpty()) {
            n = "Count of " + storeName + " on " + DAY.format(today);
            return n.length() > 120 ? n.substring(0, 120) : n;
        }
        if (n.length() > 120) throw new ApiError(HttpStatus.BAD_REQUEST, "At most 120 characters.", "TEXT_TOO_LONG");
        return n;
    }

    /** The most a quantity column (numeric(14, 3)) holds. */
    static final BigDecimal MAX = new BigDecimal("99999999999.999");

    /** A counted quantity: 0 or more, at most 3 decimals, within {@link #MAX} (400 {@code QUANTITY_INVALID}). */
    static BigDecimal counted(BigDecimal q) {
        if (q == null || q.signum() < 0 || q.stripTrailingZeros().scale() > StockRules.QTY_SCALE || q.compareTo(MAX) > 0) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Count 0 or more, with at most 3 decimals.", "QUANTITY_INVALID");
        }
        return q;
    }

    /** What the count found against what the store held: more (positive) or fewer (negative); null when not counted. */
    static BigDecimal difference(BigDecimal expected, BigDecimal counted) {
        if (counted == null) return null;
        return counted.subtract(expected == null ? BigDecimal.ZERO : expected);
    }

    /** 409 {@code COUNT_WRONG_STATUS} unless the count is in one of {@code allowed}. */
    static void requireStatus(StoreCount.Status status, Set<StoreCount.Status> allowed) {
        if (!allowed.contains(status)) {
            throw new ApiError(HttpStatus.CONFLICT, "This count is " + status.name().toLowerCase(Locale.ROOT) + ".", "COUNT_WRONG_STATUS");
        }
    }
}
