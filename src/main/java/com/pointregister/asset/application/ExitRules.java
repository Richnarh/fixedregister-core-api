package com.pointregister.asset.application;

import com.pointregister.asset.domain.Asset;
import com.pointregister.asset.domain.AssetExit;
import com.pointregister.exception.ApiError;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.Set;

/** Exit decisions that need no database. */
public final class ExitRules {
    public static final int REASON_MAX = 2000;
    /** How far ahead an exit may be dated (a sale agreed for next week). */
    public static final int MAX_DAYS_AHEAD = 30;
    /** What may happen to an asset that cannot be found. */
    public static final Set<AssetExit.Type> FOR_MISSING = EnumSet.of(AssetExit.Type.LOST, AssetExit.Type.STOLEN);
    /** Exits that bring money in. */
    public static final Set<AssetExit.Type> WITH_PROCEEDS = EnumSet.of(AssetExit.Type.SOLD, AssetExit.Type.SCRAPPED);

    private ExitRules() {
    }

    /**
     * Whether the asset can leave this way: not disposed of already (409 {@code ASSET_DISPOSED}); not away, so it comes
     * back from its movement first (409 {@code ASSET_AWAY}); a missing asset only as lost or stolen (409
     * {@code EXIT_TYPE_NOT_ALLOWED}).
     */
    public static void requireExitable(Asset.Status status, AssetExit.Type type) {
        if (AssetRules.gone(status)) {
            throw new ApiError(HttpStatus.CONFLICT, "This asset has already left the organisation.", "ASSET_DISPOSED");
        }
        if (status == Asset.Status.IN_TRANSIT || status == Asset.Status.WITH_THIRD_PARTY) {
            throw new ApiError(HttpStatus.CONFLICT, "This asset is away; close its movement first.", "ASSET_AWAY");
        }
        if (status == Asset.Status.MISSING && !FOR_MISSING.contains(type)) {
            throw new ApiError(HttpStatus.CONFLICT, "A missing asset can only be written off as lost or stolen.", "EXIT_TYPE_NOT_ALLOWED");
        }
    }

    /** The exit date: today when left out; 400 {@code DATE_TOO_FAR} more than {@value #MAX_DAYS_AHEAD} days ahead. */
    public static LocalDate exitDate(LocalDate date, LocalDate today) {
        if (date == null) return today;
        if (date.isAfter(today.plusDays(MAX_DAYS_AHEAD))) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "An exit is dated at most " + MAX_DAYS_AHEAD + " days ahead.", "DATE_TOO_FAR");
        }
        return date;
    }

    /** 400 {@code REASON_REQUIRED} when blank or too long. */
    public static String reason(String reason) {
        String r = reason == null ? "" : reason.trim();
        if (r.isEmpty() || r.length() > REASON_MAX) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Say why the asset leaves (at most " + REASON_MAX + " characters).", "REASON_REQUIRED");
        }
        return r;
    }

    /**
     * Proceeds: only a sale or scrapping brings money in (400 {@code PROCEEDS_NOT_ALLOWED} otherwise, unless 0); 400
     * {@code COST_INVALID} when negative or with more than 2 decimals.
     */
    public static BigDecimal proceeds(BigDecimal proceeds, AssetExit.Type type) {
        if (proceeds == null) return null;
        BigDecimal p = ConditionRules.cost(proceeds);
        if (p.signum() != 0 && !WITH_PROCEEDS.contains(type)) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Only a sale or scrapping brings in money.", "PROCEEDS_NOT_ALLOWED");
        }
        return p;
    }

    /** EX-2026-00042. */
    public static String number(int year, long n) {
        return String.format("EX-%d-%05d", year, n);
    }
}
