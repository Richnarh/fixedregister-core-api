package com.pointregister.mining.application;

import com.pointregister.exception.ApiError;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;

/** The Mining pack's rules: component hours and life, availability and utilisation, hours a day. No Spring, no database. */
public final class MiningRules {
    /** The machines' hour meter of the pack's template. */
    public static final String ENGINE_HOURS = "engine_hours";
    /** A component past this share of its expected life is DUE_SOON. */
    public static final double DUE_SOON_SHARE = 0.8;
    public static final int MAX_PERIOD_DAYS = 400;

    public enum LifeState { OK, DUE_SOON, OVERDUE, NO_LIFE }

    private MiningRules() {
    }

    /**
     * A fitted component's hours: its hours when fitted plus what the machine's meter has run since (never less than
     * when fitted, as after a meter reset).
     */
    public static BigDecimal fittedHours(BigDecimal atFit, BigDecimal machineAtFit, BigDecimal machineNow) {
        if (atFit == null) return null;
        if (machineAtFit == null || machineNow == null) return atFit;
        BigDecimal run = machineNow.subtract(machineAtFit);
        return run.signum() > 0 ? atFit.add(run) : atFit;
    }

    /** Where a component is against its expected life: NO_LIFE without one; OVERDUE at or past it; DUE_SOON from 80%. */
    public static LifeState life(BigDecimal hours, BigDecimal lifeHours) {
        if (lifeHours == null || lifeHours.signum() <= 0 || hours == null) return LifeState.NO_LIFE;
        if (hours.compareTo(lifeHours) >= 0) return LifeState.OVERDUE;
        if (hours.doubleValue() >= lifeHours.doubleValue() * DUE_SOON_SHARE) return LifeState.DUE_SOON;
        return LifeState.OK;
    }

    /** The share of its life used, as a percentage to one decimal; null without a life. */
    public static Double used(BigDecimal hours, BigDecimal lifeHours) {
        if (lifeHours == null || lifeHours.signum() <= 0 || hours == null) return null;
        return round(100 * hours.doubleValue() / lifeHours.doubleValue());
    }

    /** Hours a day between two meter readings (null under a day apart or when the meter went back). */
    public static Double perDay(BigDecimal fromValue, OffsetDateTime fromAt, BigDecimal toValue, OffsetDateTime toAt) {
        if (fromValue == null || toValue == null || fromAt == null || toAt == null) return null;
        double days = Duration.between(fromAt, toAt).toMinutes() / 1440.0;
        if (days < 1 || toValue.compareTo(fromValue) < 0) return null;
        return round(toValue.subtract(fromValue).doubleValue() / days);
    }

    /** The day the hours left are used at this rate: today when none are left; null without a rate. */
    public static LocalDate projected(BigDecimal left, Double perDay, LocalDate today) {
        if (left == null) return null;
        if (left.signum() <= 0) return today;
        if (perDay == null || perDay <= 0) return null;
        return today.plusDays(Math.min((long) Math.ceil(left.doubleValue() / perDay), 3650));
    }

    /** Physical availability % = (scheduled − down) ÷ scheduled; null when nothing was scheduled. */
    public static Double availability(double scheduledHours, double downHours) {
        if (scheduledHours <= 0) return null;
        return round(100 * (1 - Math.min(downHours, scheduledHours) / scheduledHours));
    }

    /** Use of availability % = hours run ÷ hours available (capped at 100); null when none were available or none known run. */
    public static Double utilisation(Double operatingHours, double availableHours) {
        if (operatingHours == null || availableHours <= 0) return null;
        return round(Math.min(100, 100 * operatingHours / availableHours));
    }

    public static Double mtbf(double scheduledHours, double downHours, int breakdowns) {
        if (breakdowns <= 0 || scheduledHours <= 0) return null;
        return round(Math.max(0, scheduledHours - downHours) / breakdowns);
    }

    public static Double mttr(double downHours, int stoppages) {
        return stoppages <= 0 ? null : round(downHours / stoppages);
    }

    /** Hours, not negative (400 {@code HOURS_INVALID}); null stays null. */
    public static BigDecimal hours(BigDecimal h) {
        if (h == null) return null;
        if (h.signum() < 0 || h.compareTo(new BigDecimal("999999999999.99")) > 0) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Hours are zero or more.", "HOURS_INVALID");
        }
        return h.setScale(2, RoundingMode.HALF_UP);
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
