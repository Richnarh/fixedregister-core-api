package com.pointregister.booking.application;

import com.pointregister.exception.ApiError;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.OffsetDateTime;

/** The pure rules of bookings: the window, the days charged, overlaps and utilisation. */
final class BookingRules {
    static final int MAX_ITEMS = 200;
    static final long MAX_DAYS = 366;

    private BookingRules() {
    }

    static String number(int year, long n) {
        return String.format("BK-%d-%05d", year, n);
    }

    /** 400 {@code WINDOW_INVALID} unless both ends are given, the start before the end, at most a year apart. */
    static void window(OffsetDateTime start, OffsetDateTime end) {
        if (start == null || end == null || !start.isBefore(end)) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Give when the booking starts and ends, the start first.", "WINDOW_INVALID");
        }
        if (Duration.between(start, end).toDays() >= MAX_DAYS) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "A booking lasts at most a year.", "WINDOW_INVALID");
        }
    }

    /** The days charged: every started 24 hours, at least one. */
    static long days(OffsetDateTime start, OffsetDateTime end) {
        long minutes = Duration.between(start, end).toMinutes();
        return Math.max(1, (minutes + 24 * 60 - 1) / (24 * 60));
    }

    /** An amount: 0 or more, at most 2 decimals (400 {@code AMOUNT_INVALID}); 0 when not given. */
    static BigDecimal money(BigDecimal v) {
        if (v == null) return BigDecimal.ZERO.setScale(2);
        if (v.signum() < 0 || v.stripTrailingZeros().scale() > 2 || v.compareTo(new BigDecimal("999999999999")) > 0) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Amounts are 0 or more, with at most 2 decimals.", "AMOUNT_INVALID");
        }
        return v.setScale(2, RoundingMode.UNNECESSARY);
    }

    /** 400 {@code AMOUNT_INVALID} when the rental would not fit (at most 999,999,999,999.99 in all). */
    static void requireTotal(java.util.Collection<BigDecimal> rates, long days) {
        BigDecimal total = rates.stream().reduce(BigDecimal.ZERO, BigDecimal::add).multiply(BigDecimal.valueOf(days));
        if (total.compareTo(new BigDecimal("999999999999.99")) > 0) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "The rental is too large.", "AMOUNT_INVALID");
        }
    }

    static boolean overlaps(OffsetDateTime aStart, OffsetDateTime aEnd, OffsetDateTime bStart, OffsetDateTime bEnd) {
        return aStart.isBefore(bEnd) && bStart.isBefore(aEnd);
    }

    /** How much of [from, to) the window [start, end) covers, in seconds. */
    static long covered(OffsetDateTime start, OffsetDateTime end, OffsetDateTime from, OffsetDateTime to) {
        OffsetDateTime s = start.isAfter(from) ? start : from;
        OffsetDateTime e = end.isBefore(to) ? end : to;
        return e.isAfter(s) ? Duration.between(s, e).getSeconds() : 0;
    }

    /** Booked seconds as a percentage of the period, one decimal. */
    static BigDecimal percent(long booked, long period) {
        if (period <= 0) return BigDecimal.ZERO;
        return BigDecimal.valueOf(booked * 100.0 / period).setScale(1, RoundingMode.HALF_UP).min(new BigDecimal("100.0"));
    }
}
