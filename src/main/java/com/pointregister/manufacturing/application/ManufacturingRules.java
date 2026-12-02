package com.pointregister.manufacturing.application;

import com.pointregister.exception.ApiError;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;

/** The Manufacturing pack's rules: criticality classes, reliability figures, cycle rates and projections. No Spring, no database. */
public final class ManufacturingRules {
    public static final String NOT_SET = "NOT_SET";
    /** The counter field of the pack's template that the cycle plans run on. */
    public static final String CYCLE_FIELD = "cycle_count";
    /** The longest period a view covers. */
    public static final int MAX_PERIOD_DAYS = 400;
    /** The most counter readings in one entry. */
    public static final int MAX_READINGS = 200;

    private ManufacturingRules() {
    }

    /** A, B or C (case and spaces ignored); anything else is {@value #NOT_SET}. */
    public static String criticality(String value) {
        if (value == null) return NOT_SET;
        String v = value.strip().toUpperCase(java.util.Locale.ROOT);
        return v.equals("A") || v.equals("B") || v.equals("C") ? v : NOT_SET;
    }

    /** Availability % = 1 − down ÷ scheduled, to one decimal; null when nothing was scheduled. */
    public static Double availability(double scheduledHours, double downHours) {
        if (scheduledHours <= 0) return null;
        return round(100 * (1 - Math.min(downHours, scheduledHours) / scheduledHours));
    }

    /** Mean time between failures: the scheduled hours less the downtime, per breakdown; null without a breakdown. */
    public static Double mtbf(double scheduledHours, double downHours, int breakdowns) {
        if (breakdowns <= 0 || scheduledHours <= 0) return null;
        return round(Math.max(0, scheduledHours - downHours) / breakdowns);
    }

    /** Mean time to repair: the downtime per stoppage; null without one. */
    public static Double mttr(double downHours, int stoppages) {
        if (stoppages <= 0) return null;
        return round(downHours / stoppages);
    }

    /**
     * Cycles a day between two readings (null when they are less than a day apart or the counter went back, as after a
     * reset).
     */
    public static Double perDay(BigDecimal fromValue, OffsetDateTime fromAt, BigDecimal toValue, OffsetDateTime toAt) {
        if (fromValue == null || toValue == null || fromAt == null || toAt == null) return null;
        double days = Duration.between(fromAt, toAt).toMinutes() / 1440.0;
        if (days < 1 || toValue.compareTo(fromValue) < 0) return null;
        return round(toValue.subtract(fromValue).doubleValue() / days);
    }

    /** Cycles left to a plan's due point (negative when past it); null without both. */
    public static BigDecimal left(BigDecimal dueAt, BigDecimal last) {
        return dueAt == null || last == null ? null : dueAt.subtract(last);
    }

    /** The day the counter reaches the due point at this rate; today when already past; null without a rate. */
    public static LocalDate projected(BigDecimal left, Double perDay, LocalDate today) {
        if (left == null) return null;
        if (left.signum() <= 0) return today;
        if (perDay == null || perDay <= 0) return null;
        long days = (long) Math.ceil(left.doubleValue() / perDay);
        return today.plusDays(Math.min(days, 3650));
    }

    /** The largest quantity the column holds (numeric(14, 3)). */
    public static final BigDecimal MAX_QUANTITY = new BigDecimal("99999999999.999");

    /**
     * A quantity fitted, to three decimals: more than zero once rounded and within {@link #MAX_QUANTITY} (400
     * {@code QUANTITY_INVALID}); one by default.
     */
    public static BigDecimal quantity(BigDecimal q) {
        if (q == null) return BigDecimal.ONE;
        BigDecimal rounded = q.setScale(3, RoundingMode.HALF_UP);
        if (rounded.signum() <= 0 || rounded.compareTo(MAX_QUANTITY) > 0) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "The quantity is more than zero and at most 99,999,999,999.999.", "QUANTITY_INVALID");
        }
        return rounded;
    }

    public static String text(String value, int max, String code) {
        if (value == null || value.isBlank()) return null;
        String v = value.strip();
        if (v.length() > max) throw new ApiError(HttpStatus.BAD_REQUEST, "At most " + max + " characters.", code);
        return v;
    }

    /** The period [from, to] in days: a month back to today by default. 400 {@code DATES_INVALID} or {@code PERIOD_TOO_LONG}. */
    public static LocalDate[] period(LocalDate from, LocalDate to, LocalDate today) {
        LocalDate end = to == null ? today : to;
        LocalDate start = from == null ? end.minusMonths(1) : from;
        if (start.isAfter(end)) throw new ApiError(HttpStatus.BAD_REQUEST, "The period ends before it starts.", "DATES_INVALID");
        if (ChronoUnit.DAYS.between(start, end) > MAX_PERIOD_DAYS) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Choose a period of at most " + MAX_PERIOD_DAYS + " days.", "PERIOD_TOO_LONG");
        }
        return new LocalDate[]{start, end};
    }

    public static double round(double v) {
        return BigDecimal.valueOf(v).setScale(1, RoundingMode.HALF_UP).doubleValue();
    }
}
