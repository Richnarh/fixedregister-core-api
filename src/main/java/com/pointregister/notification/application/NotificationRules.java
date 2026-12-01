package com.pointregister.notification.application;

import com.pointregister.exception.ApiError;
import org.springframework.http.HttpStatus;

import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Notification decisions without the database: which channels a notice goes by, quiet hours, retries, templates,
 * and which reminders fall due on a day.
 */
public final class NotificationRules {
    public static final Set<String> CHANNELS = Set.of("IN_APP", "EMAIL", "SMS");
    /** Minutes before each retry: 1, 5, 30, then 2 and 6 hours; failed after the last. */
    public static final List<Integer> BACKOFF_MINUTES = List.of(1, 5, 30, 120, 360);
    public static final int MAX_ATTEMPTS = BACKOFF_MINUTES.size() + 1;
    public static final ZoneId ZONE = ZoneId.of("Africa/Accra");
    private static final Pattern VAR = Pattern.compile("\\{\\{\\s*([A-Za-z][A-Za-z0-9_.]*)\\s*}}");

    private NotificationRules() {
    }

    // ---- channels

    /**
     * The channels a notice goes by: the member's choice for the type (when they made one) within the known channels,
     * else the type's defaults; a mandatory type always keeps its defaults (they cannot be switched off). {@code extra}
     * (a reminder rule's custodian channels) is added.
     */
    public static Set<String> channels(Collection<String> defaults, boolean mandatory, Collection<String> chosen, Collection<String> extra) {
        Set<String> out = new LinkedHashSet<>();
        if (chosen == null) out.addAll(defaults);
        else chosen.stream().filter(CHANNELS::contains).forEach(out::add);
        if (mandatory) out.addAll(defaults);
        // a rule's extra channels widen the defaults only: a member's own choice for the type stands
        if (extra != null && chosen == null) extra.stream().filter(CHANNELS::contains).forEach(out::add);
        return out;
    }

    /** 400 {@code CHANNELS_INVALID} for an unknown channel; 409 {@code TYPE_MANDATORY} for leaving out a mandatory type's default. */
    public static List<String> checkChoice(Collection<String> chosen, Collection<String> defaults, boolean mandatory) {
        if (chosen == null) return null;
        for (String c : chosen) {
            if (!CHANNELS.contains(c)) throw new ApiError(HttpStatus.BAD_REQUEST, "Channels are IN_APP, EMAIL and SMS.", "CHANNELS_INVALID");
        }
        if (mandatory && !chosen.containsAll(defaults)) {
            throw new ApiError(HttpStatus.CONFLICT, "These notices cannot be switched off.", "TYPE_MANDATORY");
        }
        return List.copyOf(new LinkedHashSet<>(chosen));
    }

    // ---- quiet hours

    /** Whether {@code t} falls in the quiet hours [from, to) (to before from: across midnight). */
    public static boolean quiet(LocalTime t, LocalTime from, LocalTime to) {
        if (from == null || to == null || from.equals(to)) return false;
        return from.isBefore(to) ? !t.isBefore(from) && t.isBefore(to) : !t.isBefore(from) || t.isBefore(to);
    }

    /** When a text message held now is sent: the end of the quiet hours (today or tomorrow), or now when not quiet. */
    public static OffsetDateTime release(OffsetDateTime now, LocalTime from, LocalTime to) {
        LocalDateTime local = now.atZoneSameInstant(ZONE).toLocalDateTime();
        if (!quiet(local.toLocalTime(), from, to)) return now;
        LocalDateTime end = local.toLocalDate().atTime(to);
        if (!end.isAfter(local)) end = end.plusDays(1);
        return end.atZone(ZONE).toOffsetDateTime();
    }

    // ---- retries

    /** When to try again after {@code attempts} failed attempts, or null when that was the last. */
    public static OffsetDateTime retryAt(OffsetDateTime now, int attempts) {
        if (attempts >= MAX_ATTEMPTS) return null;
        return now.plusMinutes(BACKOFF_MINUTES.get(Math.max(0, attempts - 1)));
    }

    // ---- templates

    /** The text with each {{name}} replaced by its value (an unknown name by nothing). */
    public static String render(String template, Map<String, String> vars) {
        if (template == null) return "";
        Matcher m = VAR.matcher(template);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            String v = vars.get(m.group(1));
            m.appendReplacement(out, Matcher.quoteReplacement(v == null ? "" : v));
        }
        m.appendTail(out);
        return out.toString();
    }

    /** A text message: one line, at most 160 characters where it can be (the link is kept whole). */
    public static String sms(String text, String link) {
        String t = text == null ? "" : text.replaceAll("\\s+", " ").strip();
        if (link == null || link.isBlank() || !t.contains(link)) return t.length() <= 160 ? t : t.substring(0, 157) + "...";
        String head = t.replace(link, "").strip();
        int room = 160 - link.length() - 1;
        if (head.length() > room) head = room > 3 ? head.substring(0, room - 3) + "..." : "";
        return (head + " " + link).strip();
    }

    // ---- the text message allowance

    /** The messages used this month: none when the counter is of an earlier month. */
    public static int usedThisMonth(LocalDate usageMonth, int used, LocalDate today) {
        return usageMonth != null && usageMonth.withDayOfMonth(1).equals(today.withDayOfMonth(1)) ? used : 0;
    }

    // ---- reminders

    /**
     * Which reminder of a tracked date is due {@code today}, as its step: "before:N" on an offset N days before the
     * date (0 is the day itself), "overdue:N" every {@code overdueEvery} days after it (N days late), else null.
     */
    public static String reminderStep(LocalDate due, LocalDate today, Collection<Integer> offsets, int overdueEvery) {
        long before = ChronoUnit.DAYS.between(today, due);
        if (before >= 0) return offsets != null && offsets.contains((int) before) ? "before:" + before : null;
        long late = -before;
        return overdueEvery > 0 && late % overdueEvery == 0 ? "overdue:" + late : null;
    }

    /** The escalation levels reached after {@code lateDays} (each level's "afterDays" passed). */
    public static int escalationLevel(long lateDays, List<Integer> afterDays) {
        int level = 0;
        for (int i = 0; i < afterDays.size(); i++) if (lateDays >= afterDays.get(i)) level = i + 1;
        return level;
    }

    /** A notification's de-duplication key: its type, entity, step and the date it is about. */
    public static String dedupeKey(String type, UUID entityId, String step, LocalDate about) {
        return type + ":" + entityId + ":" + step + ":" + about;
    }
}
