package com.fixedregister.utils;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;

/**
 * One place for time. The API and the database store points in time ({@link OffsetDateTime} in UTC, or {@link Instant});
 * calendar questions such as "today", "this month" or "days left" are answered in {@link #ZONE}.
 * <p>
 * A date-only value (a due date, a payment date) is stored as the start of that day in {@link #ZONE}.
 */
public final class AppTime {
    /** The business calendar. Ghana keeps GMT all year, so this equals UTC. */
    public static final ZoneId ZONE = ZoneId.of("Africa/Accra");

    private AppTime() {
    }

    /** Now, in UTC. */
    public static OffsetDateTime now() {
        return OffsetDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
    }

    /** Today on the business calendar. */
    public static LocalDate today() {
        return LocalDate.now(ZONE);
    }

    /** The calendar day an instant falls on. */
    public static LocalDate day(Instant instant) {
        return instant == null ? null : instant.atZone(ZONE).toLocalDate();
    }

    /** The start of a calendar day. */
    public static Instant startOf(LocalDate day) {
        return day == null ? null : day.atStartOfDay(ZONE).toInstant();
    }

    /** The start of today. */
    public static Instant startOfToday() {
        return startOf(today());
    }

    /** Formats an instant on the business calendar, e.g. {@code format(i, "ddMMyy")}. */
    public static String format(Instant instant, String pattern) {
        return instant == null ? null : DateTimeFormatter.ofPattern(pattern).withZone(ZONE).format(instant);
    }

    public static String format(OffsetDateTime time, String pattern) {
        return time == null ? null : format(time.toInstant(), pattern);
    }

    /**
     * Reads what clients send: a full ISO timestamp ({@code 2026-11-11T09:30:00Z} or with an offset), a timestamp without
     * an offset (read on the business calendar), a date only ({@code 2026-11-11}, the start of that day) or epoch
     * milliseconds. Blank gives null.
     *
     * @throws DateTimeException if the text is none of these
     */
    public static Instant parseInstant(String text) {
        if (text == null || text.isBlank() || "null".equals(text.trim())) return null;
        String s = text.trim();
        if (s.chars().allMatch(Character::isDigit) && s.length() > 8) {
            return Instant.ofEpochMilli(Long.parseLong(s));
        }
        if (s.length() == 10) {
            return startOf(LocalDate.parse(s));
        }
        try {
            return OffsetDateTime.parse(s).toInstant();
        } catch (DateTimeException withoutOffset) {
            return LocalDateTime.parse(s).atZone(ZONE).toInstant();
        }
    }

    public static OffsetDateTime parseOffsetDateTime(String text) {
        Instant instant = parseInstant(text);
        return instant == null ? null : instant.atOffset(ZoneOffset.UTC);
    }
}
