package com.pointregister.maintenance.application;

import com.pointregister.exception.ApiError;
import com.pointregister.maintenance.domain.MaintenancePlan;
import com.pointregister.maintenance.domain.WorkOrder;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDate;
import java.time.MonthDay;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * Maintenance decisions that need no database: the work order lifecycle, when a plan falls due, blackout dates,
 * service-level targets, meter readings and the extra-cost check.
 */
public final class MaintenanceRules {
    public static final int NOTE_MAX = 2000;

    private MaintenanceRules() {
    }

    // ---- the work order lifecycle

    /** Where each status may go (the spec's lifecycle table; reassigning keeps ASSIGNED). */
    public static final Map<WorkOrder.Status, Set<WorkOrder.Status>> NEXT;

    static {
        Map<WorkOrder.Status, Set<WorkOrder.Status>> m = new EnumMap<>(WorkOrder.Status.class);
        m.put(WorkOrder.Status.OPEN, EnumSet.of(WorkOrder.Status.PENDING_APPROVAL, WorkOrder.Status.ASSIGNED, WorkOrder.Status.CANCELLED));
        // approved without an assignee yet: back to OPEN, approved
        m.put(WorkOrder.Status.PENDING_APPROVAL, EnumSet.of(WorkOrder.Status.OPEN, WorkOrder.Status.ASSIGNED, WorkOrder.Status.REJECTED,
                WorkOrder.Status.CANCELLED));
        m.put(WorkOrder.Status.ASSIGNED, EnumSet.of(WorkOrder.Status.ASSIGNED, WorkOrder.Status.PENDING_APPROVAL,
                WorkOrder.Status.IN_PROGRESS, WorkOrder.Status.CANCELLED));
        m.put(WorkOrder.Status.IN_PROGRESS, EnumSet.of(WorkOrder.Status.ON_HOLD, WorkOrder.Status.COMPLETED));
        m.put(WorkOrder.Status.ON_HOLD, EnumSet.of(WorkOrder.Status.IN_PROGRESS));
        m.put(WorkOrder.Status.COMPLETED, EnumSet.of(WorkOrder.Status.CLOSED, WorkOrder.Status.IN_PROGRESS));
        for (WorkOrder.Status s : EnumSet.of(WorkOrder.Status.CLOSED, WorkOrder.Status.CANCELLED, WorkOrder.Status.REJECTED)) {
            m.put(s, EnumSet.noneOf(WorkOrder.Status.class));
        }
        NEXT = Collections.unmodifiableMap(m);
    }

    /** Work still to be done: a plan has at most one such work order per asset. */
    public static final Set<WorkOrder.Status> OPEN = EnumSet.of(WorkOrder.Status.OPEN, WorkOrder.Status.PENDING_APPROVAL,
            WorkOrder.Status.ASSIGNED, WorkOrder.Status.IN_PROGRESS, WorkOrder.Status.ON_HOLD);

    /** 409 {@code WORK_ORDER_WRONG_STATUS} unless the work order may go from {@code from} to {@code to}. */
    public static void requireMove(WorkOrder.Status from, WorkOrder.Status to) {
        if (!NEXT.get(from).contains(to)) {
            throw new ApiError(HttpStatus.CONFLICT, "This work order is " + label(from) + ": it cannot become " + label(to) + ".",
                    "WORK_ORDER_WRONG_STATUS");
        }
    }

    static String label(Enum<?> e) {
        return e.name().toLowerCase(Locale.ROOT).replace('_', ' ');
    }

    /** WO-2026-00001. */
    public static String number(int year, long n) {
        return String.format("WO-%d-%05d", year, n);
    }

    /** The ledger event that records finished work of this type. */
    public static String finishedEvent(WorkOrder.Type type) {
        return switch (type) {
            case PREVENTIVE -> "SERVICE_COMPLETED";
            case INSPECTION -> "INSPECTION_COMPLETED";
            case CALIBRATION -> "CALIBRATED";
            case CORRECTIVE, EMERGENCY -> "REPAIR_FINISHED";
        };
    }

    // ---- when a plan falls due

    public static LocalDate add(LocalDate base, int n, MaintenancePlan.CalendarUnit unit) {
        return switch (unit) {
            case DAY -> base.plusDays(n);
            case WEEK -> base.plusWeeks(n);
            case MONTH -> base.plusMonths(n);
            case YEAR -> base.plusYears(n);
        };
    }

    /**
     * The next calendar due date. FLOATING: the interval after the last service, or after {@code start} (the anchor,
     * else the day the asset joined the plan) when there was none. FIXED: the first date of the anchor's rhythm
     * (anchor + k intervals) after the last service, or the anchor itself when there was none, so a late service does
     * not move the dates.
     */
    public static LocalDate nextCalendarDue(MaintenancePlan.Basis basis, LocalDate anchor, LocalDate start, LocalDate lastDone,
                                            int n, MaintenancePlan.CalendarUnit unit) {
        if (basis == MaintenancePlan.Basis.FLOATING || anchor == null) {
            if (lastDone != null) return add(lastDone, n, unit);
            return anchor != null ? anchor : add(start, n, unit);
        }
        if (lastDone == null) return anchor;
        LocalDate due = anchor;
        for (int k = 1; !due.isAfter(lastDone); k++) {
            due = add(anchor, n * k, unit);
            if (k > 100_000) throw new IllegalStateException("No due date found");
        }
        return due;
    }

    /** The next meter reading the service falls due at: the interval after the last service (or after the first reading). */
    public static BigDecimal nextMeterDue(BigDecimal lastDoneMeter, BigDecimal interval) {
        if (interval == null || lastDoneMeter == null) return null;
        return lastDoneMeter.add(interval);
    }

    /** A dated reading of one meter. */
    public record Reading(LocalDate date, BigDecimal value) {
    }

    /**
     * Average use per day over the readings given (the last 30 days'), from the first to the last; null with fewer than
     * two readings, no time between them, or a value going down (a reset).
     */
    public static BigDecimal dailyUse(List<Reading> readings) {
        if (readings == null || readings.size() < 2) return null;
        List<Reading> sorted = readings.stream().sorted(Comparator.comparing(Reading::date)).toList();
        for (int i = 1; i < sorted.size(); i++) {
            if (sorted.get(i).value().compareTo(sorted.get(i - 1).value()) < 0) return null;
        }
        Reading first = sorted.getFirst();
        Reading last = sorted.getLast();
        long days = ChronoUnit.DAYS.between(first.date(), last.date());
        if (days <= 0) return null;
        return last.value().subtract(first.value()).divide(BigDecimal.valueOf(days), 4, RoundingMode.HALF_UP);
    }

    /** When the meter is expected to reach {@code due} at the daily use given; null when it cannot be told. */
    public static LocalDate projectDate(BigDecimal current, LocalDate currentDate, BigDecimal dailyUse, BigDecimal due) {
        if (current == null || currentDate == null || dailyUse == null || due == null || dailyUse.signum() <= 0) return null;
        if (current.compareTo(due) >= 0) return currentDate;
        long days = due.subtract(current).divide(dailyUse, 0, RoundingMode.CEILING).longValue();
        return currentDate.plusDays(Math.min(days, 36_500));
    }

    /**
     * Whether the work is to be created now: the calendar due date is within the lead days, or the meter is within the
     * lead distance of its due reading, as the rule says (FIRST: either).
     */
    public static boolean dueNow(MaintenancePlan.Rule rule, LocalDate dueDate, BigDecimal dueMeter, int leadDays, BigDecimal leadMeter,
                                 LocalDate today, BigDecimal currentMeter) {
        boolean calendar = dueDate != null && !today.isBefore(dueDate.minusDays(Math.max(0, leadDays)));
        BigDecimal lead = leadMeter == null ? BigDecimal.ZERO : leadMeter;
        boolean meter = dueMeter != null && currentMeter != null && currentMeter.compareTo(dueMeter.subtract(lead)) >= 0;
        return switch (rule) {
            case CALENDAR -> calendar;
            case METER -> meter;
            case FIRST -> calendar || meter;
        };
    }

    /** The earlier of two dates; either may be null. */
    public static LocalDate earliest(LocalDate a, LocalDate b) {
        if (a == null) return b;
        if (b == null) return a;
        return a.isBefore(b) ? a : b;
    }

    /** A period no work is created in: dates ({@code 2026-06-01}) or, for every year, month-days ({@code 06-01}). */
    public record Blackout(String from, String to) {
    }

    /** Whether {@code day} falls in one of the blackout periods (a yearly one may wrap the new year). */
    public static boolean inBlackout(List<Blackout> periods, LocalDate day) {
        if (periods == null) return false;
        for (Blackout b : periods) {
            if (b == null || b.from() == null || b.to() == null) continue;
            if (b.from().length() == 5) {
                MonthDay from = MonthDay.parse("--" + b.from());
                MonthDay to = MonthDay.parse("--" + b.to());
                MonthDay d = MonthDay.from(day);
                boolean in = from.isAfter(to) ? !d.isBefore(from) || !d.isAfter(to) : !d.isBefore(from) && !d.isAfter(to);
                if (in) return true;
            } else {
                LocalDate from = LocalDate.parse(b.from());
                LocalDate to = LocalDate.parse(b.to());
                if (!day.isBefore(from) && !day.isAfter(to)) return true;
            }
        }
        return false;
    }

    /** 400 {@code BLACKOUT_INVALID} unless each period is two dates or two month-days, the first not after the second (dates). */
    public static List<Blackout> blackout(List<Blackout> periods) {
        if (periods == null) return List.of();
        if (periods.size() > 24) throw new ApiError(HttpStatus.BAD_REQUEST, "At most 24 blackout periods.", "BLACKOUT_INVALID");
        List<Blackout> out = new ArrayList<>();
        for (Blackout b : periods) {
            try {
                if (b == null || b.from() == null || b.to() == null || b.from().length() != b.to().length()) throw new DateTimeParseException("", "", 0);
                if (b.from().length() == 5) {
                    MonthDay.parse("--" + b.from());
                    MonthDay.parse("--" + b.to());
                } else {
                    if (LocalDate.parse(b.from()).isAfter(LocalDate.parse(b.to()))) throw new DateTimeParseException("", "", 0);
                }
                out.add(new Blackout(b.from(), b.to()));
            } catch (DateTimeParseException e) {
                throw new ApiError(HttpStatus.BAD_REQUEST, "A blackout period is two dates (2026-06-01) or two month-days (06-01).",
                        "BLACKOUT_INVALID");
            }
        }
        return out;
    }

    // ---- service levels

    /** Hours to respond (start the work) and to complete it. */
    public record Target(int responseHours, int completionHours) {
    }

    /** The targets when the organisation set none. */
    public static final Map<WorkOrder.Priority, Target> DEFAULT_TARGETS = Map.of(
            WorkOrder.Priority.CRITICAL, new Target(2, 24),
            WorkOrder.Priority.HIGH, new Target(8, 72),
            WorkOrder.Priority.NORMAL, new Target(24, 168),
            WorkOrder.Priority.LOW, new Target(72, 336));

    /** The target of a priority: the contract's, else the organisation's, else the default. */
    public static Target target(WorkOrder.Priority p, Map<WorkOrder.Priority, Target> contract, Map<WorkOrder.Priority, Target> org) {
        if (contract != null && contract.get(p) != null) return contract.get(p);
        if (org != null && org.get(p) != null) return org.get(p);
        return DEFAULT_TARGETS.get(p);
    }

    /** 400 {@code TARGETS_INVALID} unless each target is 1 to 8760 hours and completion is not before response. */
    public static Map<WorkOrder.Priority, Target> targets(Map<WorkOrder.Priority, Target> in) {
        Map<WorkOrder.Priority, Target> out = new EnumMap<>(WorkOrder.Priority.class);
        if (in == null) return out;
        for (Map.Entry<WorkOrder.Priority, Target> e : in.entrySet()) {
            Target t = e.getValue();
            if (e.getKey() == null || t == null || t.responseHours() < 1 || t.completionHours() < 1 || t.responseHours() > 8760
                    || t.completionHours() > 8760 || t.completionHours() < t.responseHours()) {
                throw new ApiError(HttpStatus.BAD_REQUEST, "A target is 1 to 8760 hours, and completion is not before the response.",
                        "TARGETS_INVALID");
            }
            out.put(e.getKey(), t);
        }
        return out;
    }

    /** Whether a time was met: done (or now, while not done) not after the due time; null when nothing was due. */
    public static Boolean met(OffsetDateTime due, OffsetDateTime done) {
        if (due == null || done == null) return null;
        return !done.isAfter(due);
    }

    // ---- meters, costs, downtime

    /**
     * 400 {@code METER_INVALID} for a negative value; 409 {@code METER_BELOW_PREVIOUS} below the last reading unless a
     * reset; 400 {@code REASON_REQUIRED} for a reset without its reason.
     */
    public static void requireReading(BigDecimal previous, BigDecimal value, boolean reset, String reason) {
        if (value == null || value.signum() < 0 || value.precision() - value.scale() > 12) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Enter a reading of 0 or more.", "METER_INVALID");
        }
        if (reset && (reason == null || reason.isBlank())) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Say why the meter was reset.", "REASON_REQUIRED");
        }
        if (!reset && previous != null && value.compareTo(previous) < 0) {
            throw new ApiError(HttpStatus.CONFLICT, "The reading is below the last one (" + previous.toPlainString()
                    + "). Mark it as a reset if the meter was replaced.", "METER_BELOW_PREVIOUS");
        }
    }

    /** Whether the actual cost is above the approved amount by more than the tolerance (%). */
    public static boolean needsReapproval(BigDecimal approved, BigDecimal actual, BigDecimal tolerancePercent) {
        if (approved == null || actual == null) return false;
        BigDecimal limit = approved.multiply(BigDecimal.ONE.add(tolerancePercent.movePointLeft(2)));
        return actual.compareTo(limit) > 0;
    }

    /** Hours between two times, to 2 decimals. */
    public static BigDecimal hours(OffsetDateTime from, OffsetDateTime to) {
        long minutes = Math.max(0, Duration.between(from, to).toMinutes());
        return BigDecimal.valueOf(minutes).divide(BigDecimal.valueOf(60), 2, RoundingMode.HALF_UP);
    }

    /** 400 {@code AMOUNT_INVALID} for a negative amount or more than 2 decimals; null stays null. */
    public static BigDecimal money(BigDecimal value) {
        if (value == null) return null;
        if (value.signum() < 0 || value.stripTrailingZeros().scale() > 2 || value.precision() - value.scale() > 12) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Enter an amount of 0 or more, with at most 2 decimals.", "AMOUNT_INVALID");
        }
        return value;
    }

    /** A note as stored, null when blank; 400 {@code NOTE_TOO_LONG}. */
    public static String note(String note, int max) {
        if (note == null || note.isBlank()) return null;
        String n = note.trim();
        if (n.length() > max) throw new ApiError(HttpStatus.BAD_REQUEST, "At most " + max + " characters.", "NOTE_TOO_LONG");
        return n;
    }
}
