package com.pointregister.asset.application;

import com.pointregister.asset.domain.Asset;
import com.pointregister.asset.domain.CustodyAssignment;
import com.pointregister.exception.ApiError;
import org.springframework.http.HttpStatus;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.EnumSet;
import java.util.Set;

/** Custody decisions that need no database. */
public final class CustodyRules {
    public static final int NOTE_MAX = 1000;
    /** The longest loan: a check-out is due back within this. */
    public static final Duration MAX_LOAN = Duration.ofDays(730);
    /** Statuses an asset may be handed out in. */
    public static final Set<Asset.Status> AVAILABLE = EnumSet.of(Asset.Status.IN_USE, Asset.Status.IN_STORE);
    /** Statuses an asset may come back in. */
    public static final Set<Asset.Status> BACK = EnumSet.of(Asset.Status.IN_USE, Asset.Status.IN_STORE, Asset.Status.UNDER_REPAIR);

    private CustodyRules() {
    }

    /** 409 {@code ASSET_NOT_AVAILABLE} unless the asset is in use or in store (not away, missing, under repair or disposed). */
    public static void requireAvailable(Asset.Status status) {
        if (!AVAILABLE.contains(status)) {
            throw new ApiError(HttpStatus.CONFLICT, "Only an asset in use or in store can be handed out.", "ASSET_NOT_AVAILABLE");
        }
    }

    /** A check-out's due date: 400 {@code DUE_DATE_REQUIRED}, {@code DUE_DATE_PAST}, {@code DUE_DATE_TOO_FAR}. */
    public static OffsetDateTime dueAt(OffsetDateTime dueAt, OffsetDateTime now) {
        if (dueAt == null) throw new ApiError(HttpStatus.BAD_REQUEST, "Say when the asset is due back.", "DUE_DATE_REQUIRED");
        if (!dueAt.isAfter(now)) throw new ApiError(HttpStatus.BAD_REQUEST, "The due date must be in the future.", "DUE_DATE_PAST");
        if (dueAt.isAfter(now.plus(MAX_LOAN))) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "A check-out lasts at most two years; assign the asset instead.", "DUE_DATE_TOO_FAR");
        }
        return dueAt;
    }

    /** The status an asset comes back in: unchanged when null; 400 {@code STATUS_NOT_ALLOWED} unless in use, in store or under repair. */
    public static Asset.Status backStatus(Asset.Status status) {
        if (status == null) return null;
        if (!BACK.contains(status)) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "An asset comes back in use, in store or under repair.", "STATUS_NOT_ALLOWED");
        }
        return status;
    }

    /** 409 {@code CUSTODY_KIND_MISMATCH} when returning a check-out or checking in an assignment. */
    public static void requireKind(CustodyAssignment.Kind open, CustodyAssignment.Kind expected) {
        if (open != expected) {
            throw new ApiError(HttpStatus.CONFLICT, open == CustodyAssignment.Kind.CHECKOUT
                    ? "This asset is checked out: check it in instead." : "This asset is assigned: return it instead.",
                    "CUSTODY_KIND_MISMATCH");
        }
    }

    /** A check-out past its due date and not back. */
    public static boolean overdue(CustodyAssignment.Kind kind, OffsetDateTime dueAt, OffsetDateTime returnedAt, OffsetDateTime now) {
        return kind == CustodyAssignment.Kind.CHECKOUT && returnedAt == null && dueAt != null && dueAt.isBefore(now);
    }

    /** The note as stored, null when blank; 400 {@code NOTE_TOO_LONG}. */
    public static String note(String note) {
        if (note == null || note.isBlank()) return null;
        String n = note.trim();
        if (n.length() > NOTE_MAX) throw new ApiError(HttpStatus.BAD_REQUEST, "A note is at most " + NOTE_MAX + " characters.", "NOTE_TOO_LONG");
        return n;
    }
}
