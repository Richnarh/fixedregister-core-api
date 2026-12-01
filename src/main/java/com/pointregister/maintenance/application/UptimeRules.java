package com.pointregister.maintenance.application;

import com.pointregister.exception.ApiError;
import org.springframework.http.HttpStatus;
import tools.jackson.databind.JsonNode;

import java.time.*;
import java.util.*;

/**
 * Uptime that needs no database: the scheduled hours of an operating-hours schedule over a period, the downtime that
 * falls inside them, and uptime % = 1 − downtime hours ÷ scheduled hours.
 * <p>
 * A schedule is {@code {"MON": [["07:00", "18:00"]], ...}}: a day left out is closed, {@code {}} is 24/7, and a window
 * may end at "24:00". Windows are local times in the organisation's zone; a downtime is counted only where it overlaps
 * them, so a breakdown overnight costs a school nothing and a hospital its whole night.
 */
public final class UptimeRules {
    private static final List<String> DAYS = List.of("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN");

    private UptimeRules() {
    }

    /** A daily window, minutes from midnight (end exclusive, up to 1440). */
    public record Window(int from, int to) {
    }

    /** Each day of the week's windows; an empty schedule is open all day, every day. */
    public record Schedule(Map<DayOfWeek, List<Window>> days, boolean always) {
        public static final Schedule ALWAYS = new Schedule(Map.of(), true);

        public List<Window> on(DayOfWeek day) {
            return always ? List.of(new Window(0, 1440)) : days.getOrDefault(day, List.of());
        }
    }

    /**
     * Reads a weekly schedule, checking it (400 {@code SCHEDULE_INVALID}): known day keys; each window "HH:mm" to
     * "HH:mm" (or "24:00"), start before end; windows of a day not overlapping. Null or {@code {}}: always open.
     */
    public static Schedule parse(JsonNode json) {
        if (json == null || json.isNull() || (json.isObject() && json.isEmpty())) return Schedule.ALWAYS;
        if (!json.isObject()) throw invalid("The schedule is an object of days.");
        Map<DayOfWeek, List<Window>> days = new EnumMap<>(DayOfWeek.class);
        for (Map.Entry<String, JsonNode> e : json.properties()) {
            int index = DAYS.indexOf(e.getKey());
            if (index < 0) throw invalid("Unknown day " + e.getKey() + ": use MON to SUN.");
            if (!e.getValue().isArray()) throw invalid(e.getKey() + " is a list of [from, to] windows.");
            List<Window> windows = new ArrayList<>();
            for (JsonNode w : e.getValue()) {
                if (!w.isArray() || w.size() != 2) throw invalid(e.getKey() + ": each window is [from, to].");
                int from = minutes(w.get(0).asString(), e.getKey());
                int to = minutes(w.get(1).asString(), e.getKey());
                if (from >= to) throw invalid(e.getKey() + ": a window ends after it starts (use 24:00 for midnight).");
                windows.add(new Window(from, to));
            }
            windows.sort(Comparator.comparingInt(Window::from));
            for (int i = 1; i < windows.size(); i++) {
                if (windows.get(i).from() < windows.get(i - 1).to()) throw invalid(e.getKey() + ": windows overlap.");
            }
            days.put(DayOfWeek.of(index + 1), List.copyOf(windows));
        }
        return new Schedule(days, false);
    }

    private static int minutes(String hhmm, String day) {
        if (hhmm == null || !hhmm.matches("^([01]\\d|2[0-3]):[0-5]\\d$|^24:00$")) throw invalid(day + ": use HH:mm times.");
        if (hhmm.equals("24:00")) return 1440;
        return Integer.parseInt(hhmm.substring(0, 2)) * 60 + Integer.parseInt(hhmm.substring(3));
    }

    /** Scheduled minutes in [from, to) (local date-times in the organisation's zone). */
    public static long scheduledMinutes(Schedule s, LocalDateTime from, LocalDateTime to) {
        return overlapMinutes(s, from, to);
    }

    /** The minutes of [from, to) that fall inside the schedule's windows: walks day by day, so it crosses midnight and month end. */
    public static long overlapMinutes(Schedule s, LocalDateTime from, LocalDateTime to) {
        if (from == null || to == null || !to.isAfter(from)) return 0;
        long total = 0;
        LocalDate day = from.toLocalDate();
        while (!day.atStartOfDay().isAfter(to)) {
            LocalDateTime dayStart = day.atStartOfDay();
            for (Window w : s.on(day.getDayOfWeek())) {
                LocalDateTime ws = dayStart.plusMinutes(w.from());
                LocalDateTime we = dayStart.plusMinutes(w.to());
                LocalDateTime a = ws.isAfter(from) ? ws : from;
                LocalDateTime b = we.isBefore(to) ? we : to;
                if (b.isAfter(a)) total += Duration.between(a, b).toMinutes();
            }
            day = day.plusDays(1);
        }
        return total;
    }

    /** A downtime period; an open one runs to the end of the period asked for. */
    public record Down(OffsetDateTime startedAt, OffsetDateTime endedAt) {
    }

    /** Scheduled and down hours of one asset over a period, and its uptime (null when nothing was scheduled). */
    public record Uptime(double scheduledHours, double downHours, Double percent) {
    }

    /**
     * The asset's uptime over [from, to): the downtimes clipped to the period and counted only inside the schedule.
     * Overlapping downtimes (there is at most one open at a time, but entered ones may meet) are merged first.
     */
    public static Uptime uptime(Schedule s, List<Down> downs, OffsetDateTime from, OffsetDateTime to, ZoneId zone) {
        LocalDateTime start = from.atZoneSameInstant(zone).toLocalDateTime();
        LocalDateTime end = to.atZoneSameInstant(zone).toLocalDateTime();
        long scheduled = scheduledMinutes(s, start, end);
        List<LocalDateTime[]> spans = new ArrayList<>();
        for (Down d : downs) {
            LocalDateTime a = d.startedAt().atZoneSameInstant(zone).toLocalDateTime();
            LocalDateTime b = d.endedAt() == null ? end : d.endedAt().atZoneSameInstant(zone).toLocalDateTime();
            if (a.isBefore(start)) a = start;
            if (b.isAfter(end)) b = end;
            if (b.isAfter(a)) spans.add(new LocalDateTime[]{a, b});
        }
        spans.sort(Comparator.comparing(x -> x[0]));
        List<LocalDateTime[]> merged = new ArrayList<>();
        for (LocalDateTime[] x : spans) {
            if (!merged.isEmpty() && !x[0].isAfter(merged.getLast()[1])) {
                if (x[1].isAfter(merged.getLast()[1])) merged.getLast()[1] = x[1];
            } else {
                merged.add(new LocalDateTime[]{x[0], x[1]});
            }
        }
        long down = 0;
        for (LocalDateTime[] x : merged) down += overlapMinutes(s, x[0], x[1]);
        double scheduledHours = round(scheduled / 60.0);
        double downHours = round(down / 60.0);
        Double percent = scheduled == 0 ? null : round(100.0 * (1.0 - (double) down / scheduled));
        return new Uptime(scheduledHours, downHours, percent);
    }

    /** Hours of a closed downtime, wall-clock (the downtime row's hours column). */
    public static double hours(OffsetDateTime startedAt, OffsetDateTime endedAt) {
        if (startedAt == null || endedAt == null || endedAt.isBefore(startedAt)) return 0;
        return round(Duration.between(startedAt, endedAt).toMinutes() / 60.0);
    }

    private static double round(double v) {
        return Math.round(v * 100.0) / 100.0;
    }

    private static ApiError invalid(String message) {
        return new ApiError(HttpStatus.BAD_REQUEST, message, "SCHEDULE_INVALID");
    }
}
