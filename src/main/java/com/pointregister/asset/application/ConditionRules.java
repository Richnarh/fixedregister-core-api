package com.pointregister.asset.application;

import com.pointregister.asset.domain.Asset;
import com.pointregister.asset.domain.DamageReport;
import com.pointregister.exception.ApiError;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.Set;

/** Condition, damage and in-branch move decisions that need no database. */
public final class ConditionRules {
    public static final int DESCRIPTION_MAX = 2000;
    /** Two reports of the same cause on one asset within this many days look like the same damage. */
    public static final int DUPLICATE_DAYS = 7;
    /** Statuses an asset may be moved within its branch in. */
    public static final Set<Asset.Status> MOVABLE = EnumSet.of(Asset.Status.IN_USE, Asset.Status.IN_STORE, Asset.Status.UNDER_REPAIR);

    private ConditionRules() {
    }

    /** NEW is best, BROKEN worst. */
    public static boolean worse(Asset.Condition a, Asset.Condition b) {
        return a != null && (b == null || a.ordinal() > b.ordinal());
    }

    /**
     * The condition a damage report leaves the asset in: the one sent, else the one its severity implies when that is
     * worse than now (MODERATE: FAIR, MAJOR: POOR, TOTAL_LOSS: BROKEN; MINOR changes nothing). Null for no change.
     */
    public static Asset.Condition afterDamage(DamageReport.Severity severity, Asset.Condition sent, Asset.Condition now) {
        if (sent != null) return sent == now ? null : sent;
        Asset.Condition implied = switch (severity) {
            case MINOR -> null;
            case MODERATE -> Asset.Condition.FAIR;
            case MAJOR -> Asset.Condition.POOR;
            case TOTAL_LOSS -> Asset.Condition.BROKEN;
        };
        return worse(implied, now) ? implied : null;
    }

    /** Whether a new report repeats an open one: same cause, within {@value #DUPLICATE_DAYS} days of it. */
    public static boolean duplicate(DamageReport.Cause cause, LocalDate occurredOn, DamageReport.Cause openCause, LocalDate openOn) {
        return cause == openCause && Math.abs(java.time.temporal.ChronoUnit.DAYS.between(occurredOn, openOn)) <= DUPLICATE_DAYS;
    }

    /** The date of the damage: today when left out; 400 {@code DATE_IN_FUTURE}. */
    public static LocalDate occurredOn(LocalDate on, LocalDate today) {
        if (on == null) return today;
        if (on.isAfter(today)) throw new ApiError(HttpStatus.BAD_REQUEST, "The damage cannot be in the future.", "DATE_IN_FUTURE");
        return on;
    }

    /** 400 {@code DESCRIPTION_REQUIRED} when blank or too long. */
    public static String description(String text) {
        String d = text == null ? "" : text.trim();
        if (d.isEmpty() || d.length() > DESCRIPTION_MAX) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Describe the damage (at most " + DESCRIPTION_MAX + " characters).",
                    "DESCRIPTION_REQUIRED");
        }
        return d;
    }

    /** 400 {@code COST_INVALID} when negative or with more than 2 decimals. */
    public static BigDecimal cost(BigDecimal cost) {
        if (cost == null) return null;
        if (cost.signum() < 0 || cost.stripTrailingZeros().scale() > 2 || cost.precision() - cost.scale() > 12) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Enter an amount of 0 or more, with at most 2 decimals.", "COST_INVALID");
        }
        return cost;
    }

    /** Free text up to {@code max}, null when blank; 400 {@code <code>} when longer. */
    public static String text(String text, int max, String code) {
        if (text == null || text.isBlank()) return null;
        String t = text.trim();
        if (t.length() > max) throw new ApiError(HttpStatus.BAD_REQUEST, "At most " + max + " characters.", code);
        return t;
    }

    /** 409 {@code ASSET_NOT_MOVABLE} unless the asset is in use, in store or under repair (not away, missing or disposed). */
    public static void requireMovable(Asset.Status status) {
        if (!MOVABLE.contains(status)) {
            throw new ApiError(HttpStatus.CONFLICT, "Only an asset on site (in use, in store or under repair) can be moved.",
                    "ASSET_NOT_MOVABLE");
        }
    }

    /**
     * The status a condition change or damage report sets: none when null or the same; the workflow statuses are refused
     * (400 {@code STATUS_NOT_ALLOWED}) and an asset away comes back only through its movement (409 {@code ASSET_AWAY}).
     */
    public static Asset.Status status(Asset.Status from, Asset.Status to) {
        if (to == null || to == from) return null;
        return AssetRules.editStatus(from, to);
    }
}
