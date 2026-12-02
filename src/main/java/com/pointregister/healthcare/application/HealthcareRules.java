package com.pointregister.healthcare.application;

import com.pointregister.exception.ApiError;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;

/** The Healthcare pack's rules: calibration states, rates and the reporting period. No Spring, no database. */
public final class HealthcareRules {
    /** A calibration due within this many days is DUE_SOON. */
    public static final int DUE_SOON_DAYS = 30;
    /** The longest period a view covers. */
    public static final int MAX_PERIOD_DAYS = 400;
    public static final String NO_DEPARTMENT = "Not set";

    public enum CalibrationState { OVERDUE, DUE_SOON, OK, NOT_PLANNED }

    private HealthcareRules() {
    }

    public static CalibrationState calibration(LocalDate nextDue, LocalDate today) {
        if (nextDue == null) return CalibrationState.NOT_PLANNED;
        if (nextDue.isBefore(today)) return CalibrationState.OVERDUE;
        if (!nextDue.isAfter(today.plusDays(DUE_SOON_DAYS))) return CalibrationState.DUE_SOON;
        return CalibrationState.OK;
    }

    /** Days until the due date (negative when overdue); null without one. */
    public static Integer daysLeft(LocalDate nextDue, LocalDate today) {
        return nextDue == null ? null : (int) ChronoUnit.DAYS.between(today, nextDue);
    }

    /** A date field's value (yyyy-MM-dd), or null when absent or not a date. */
    public static LocalDate date(String value) {
        if (value == null || value.isBlank()) return null;
        try {
            return LocalDate.parse(value.strip());
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    /** met ÷ (met + missed) as a percentage to one decimal; null when nothing was measured. */
    public static Double rate(long met, long missed) {
        long all = met + missed;
        if (all == 0) return null;
        return BigDecimal.valueOf(100.0 * met / all).setScale(1, RoundingMode.HALF_UP).doubleValue();
    }

    /** Uptime % = 1 − down ÷ scheduled, to one decimal; null when nothing was scheduled. */
    public static Double uptime(double scheduledHours, double downHours) {
        if (scheduledHours <= 0) return null;
        double p = 100 * (1 - Math.min(downHours, scheduledHours) / scheduledHours);
        return BigDecimal.valueOf(p).setScale(1, RoundingMode.HALF_UP).doubleValue();
    }

    public static double round(double hours) {
        return BigDecimal.valueOf(hours).setScale(1, RoundingMode.HALF_UP).doubleValue();
    }

    /** The department a device is reported under: its field, or {@value #NO_DEPARTMENT}. */
    public static String department(String value) {
        return value == null || value.isBlank() ? NO_DEPARTMENT : value.strip();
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
}
