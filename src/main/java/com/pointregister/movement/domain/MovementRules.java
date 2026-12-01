package com.pointregister.movement.domain;

import com.pointregister.exception.ApiError;
import com.pointregister.movement.domain.Movement.Status;
import com.pointregister.movement.domain.Movement.Type;
import org.springframework.http.HttpStatus;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * The rules of a movement, free of the database: which action is allowed in which status, what status follows,
 * when a movement is overdue, and how it is numbered.
 * <pre>
 *   REQUESTED -approve-> APPROVED -dispatch-> IN_TRANSIT        (within a branch, branch to branch, disposal)
 *                                          -> WITH_THIRD_PARTY  (third party)
 *   IN_TRANSIT / WITH_THIRD_PARTY -receive every item-> COMPLETED, or RECEIVED while a difference is unresolved
 *   RECEIVED -complete (every difference resolved)-> COMPLETED
 *   DISPOSAL: IN_TRANSIT -complete (every asset disposed of)-> COMPLETED
 *   REQUESTED / APPROVED -cancel-> CANCELLED
 *   ORG_TRANSFER: opened APPROVED and dispatched by the transfer, settled by the receiver's scan in (RECEIVED while a
 *   shortage is unresolved, else COMPLETED); its differences are resolved here
 * </pre>
 */
public final class MovementRules {
    /** Most assets in one movement. */
    public static final int MAX_ITEMS = 500;
    /** Expected days in transit when the organisation has set none. */
    public static final int DEFAULT_EXPECTED_DAYS = 3;

    public enum Action { APPROVE, DISPATCH, RECEIVE, REPORT_DIFFERENCE, EXTEND, RECALL, COMPLETE, CANCEL }

    /** The statuses each action may be taken in (the type narrows some further, see {@link #check}). */
    private static final Map<Action, Set<Status>> ALLOWED = Map.of(
            Action.APPROVE, EnumSet.of(Status.REQUESTED),
            Action.DISPATCH, EnumSet.of(Status.APPROVED),
            Action.RECEIVE, EnumSet.of(Status.IN_TRANSIT, Status.WITH_THIRD_PARTY),
            Action.REPORT_DIFFERENCE, EnumSet.of(Status.IN_TRANSIT, Status.WITH_THIRD_PARTY, Status.RECEIVED),
            Action.EXTEND, EnumSet.of(Status.APPROVED, Status.IN_TRANSIT, Status.WITH_THIRD_PARTY),
            Action.RECALL, EnumSet.of(Status.WITH_THIRD_PARTY),
            Action.COMPLETE, EnumSet.of(Status.RECEIVED, Status.IN_TRANSIT),
            Action.CANCEL, EnumSet.of(Status.REQUESTED, Status.APPROVED));

    private MovementRules() {
    }

    /** Whether the action can be taken now. */
    public static boolean allowed(Action action, Type type, Status status) {
        if (!ALLOWED.get(action).contains(status)) return false;
        // a transfer's hand-over is driven by the transfer (dispatch and receive scans): only its date can change here
        if (type == Type.ORG_TRANSFER) return action == Action.EXTEND;
        return switch (action) {
            // nothing comes back from a disposal: it completes once its assets are disposed of
            case RECEIVE, REPORT_DIFFERENCE -> type != Type.DISPOSAL;
            case COMPLETE -> status == Status.RECEIVED ? type != Type.DISPOSAL : type == Type.DISPOSAL;
            case RECALL -> type == Type.THIRD_PARTY;
            default -> true;
        };
    }

    /** 409 {@code MOVEMENT_STATUS} when the action cannot be taken in the movement's status. */
    public static void check(Action action, Type type, Status status) {
        if (!allowed(action, type, status)) {
            throw new ApiError(HttpStatus.CONFLICT, "This movement is " + label(status) + ": it cannot be "
                    + past(action) + " now.", "MOVEMENT_STATUS");
        }
    }

    /** Whether received, found or refused assets come back to the branch they left (a third party, a transfer). */
    public static boolean returnsHome(Type type) {
        return type == Type.THIRD_PARTY || type == Type.ORG_TRANSFER;
    }

    /** The status a dispatch leads to. */
    public static Status dispatched(Type type) {
        return type == Type.THIRD_PARTY ? Status.WITH_THIRD_PARTY : Status.IN_TRANSIT;
    }

    /**
     * The status once items have been received or reported short: unchanged while one is still on its way;
     * otherwise RECEIVED while a difference is unresolved, else COMPLETED.
     */
    public static Status afterReceipt(Status current, Collection<MovementItem> items) {
        boolean onTheWay = items.stream().anyMatch(i -> i.getStatus() == MovementItem.Status.PENDING
                || i.getStatus() == MovementItem.Status.DISPATCHED);
        if (onTheWay) return current;
        return items.stream().anyMatch(MovementItem::isException) ? Status.RECEIVED : Status.COMPLETED;
    }

    /** Whether the movement is past its expected date: on the way (or away) and the date has passed. */
    public static boolean overdue(Status status, LocalDate expectedOn, LocalDate today) {
        return (status == Status.IN_TRANSIT || status == Status.WITH_THIRD_PARTY)
                && expectedOn != null && expectedOn.isBefore(today);
    }

    /** Whole days since the dispatch (0 on the day itself), or 0 when not dispatched. */
    public static long daysAway(OffsetDateTime dispatchedAt, OffsetDateTime until) {
        if (dispatchedAt == null || until == null || until.isBefore(dispatchedAt)) return 0;
        return ChronoUnit.DAYS.between(dispatchedAt.toLocalDate(), until.toLocalDate());
    }

    /** The age bands of the overview: 0–2 days, 3–7, 8–30, over 30. */
    public static String ageBand(long days) {
        if (days <= 2) return "0-2";
        if (days <= 7) return "3-7";
        if (days <= 30) return "8-30";
        return "31+";
    }

    /** MV-2026-00042: the year it was requested and the organisation's counter for that year. */
    public static String number(int year, long n) {
        if (n < 1) throw new IllegalArgumentException("Counter starts at 1");
        return "MV-" + year + "-" + String.format("%05d", n);
    }

    /** The org_counter of a year's movement numbers. */
    public static String counterName(int year) {
        return "movement-" + year;
    }

    /**
     * The expected date set at dispatch when none was given: the dispatch date plus the route's days. A date given
     * on the request is kept.
     */
    public static LocalDate expectedOn(LocalDate given, LocalDate dispatchedOn, int days) {
        return given != null ? given : dispatchedOn.plusDays(days);
    }

    /** A new expected date must be today or later, and later than the one it replaces. 400 {@code DATE_INVALID}. */
    public static void checkExtension(LocalDate current, LocalDate wanted, LocalDate today) {
        if (wanted == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Choose the new expected date.", "DATE_REQUIRED");
        if (wanted.isBefore(today)) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "The new expected date cannot be in the past.", "DATE_INVALID");
        }
        if (current != null && !wanted.isAfter(current)) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "The new expected date must be later than " + current + ".", "DATE_INVALID");
        }
    }

    /** Which resolutions fit a difference: a shortage is found, claimed or written off; damage repaired too. */
    public static void checkResolution(MovementItem.Difference difference, MovementItem.Resolution resolution) {
        if (resolution == null) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Choose how the difference was resolved.", "RESOLUTION_REQUIRED");
        }
        boolean fits = switch (resolution) {
            case FOUND -> difference == MovementItem.Difference.SHORT;
            case REPAIRED -> difference == MovementItem.Difference.DAMAGED;
            case CLAIMED, WRITTEN_OFF -> true;
        };
        if (!fits) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "A " + difference.name().toLowerCase() + " item cannot be resolved as "
                    + resolution.name().toLowerCase().replace('_', ' ') + ".", "RESOLUTION_INVALID");
        }
    }

    /** "in transit", "with third party" and so on, for messages. */
    public static String label(Status status) {
        return status.name().toLowerCase().replace('_', ' ');
    }

    private static String past(Action action) {
        return switch (action) {
            case APPROVE -> "approved";
            case DISPATCH -> "dispatched";
            case RECEIVE -> "received";
            case REPORT_DIFFERENCE -> "reported on";
            case EXTEND -> "extended";
            case RECALL -> "recalled";
            case COMPLETE -> "completed";
            case CANCEL -> "cancelled";
        };
    }
}
