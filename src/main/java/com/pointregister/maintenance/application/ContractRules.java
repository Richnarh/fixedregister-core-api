package com.pointregister.maintenance.application;

import com.pointregister.exception.ApiError;
import org.springframework.http.HttpStatus;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * Service contracts without the database: what a contract covers, which contract covers an asset when several do, and
 * when its expiry is announced.
 * <ul>
 *   <li>A contract's scope names assets, categories (and so the categories below them) and branches (and those below
 *       them). An asset is covered when it is named, or its category or one above it is named; with branches named,
 *       it must also be in one of them or below. A contract naming neither assets nor categories covers nothing.</li>
 *   <li>Of several contracts covering an asset, one naming the asset wins over one naming its category; then the
 *       closest category; then the latest start.</li>
 *   <li>Expiry is announced 60, 30 and 7 days before the end date, each once.</li>
 * </ul>
 */
public final class ContractRules {
    /** Days before the end date at which the expiry is announced, longest first. */
    public static final List<Integer> REMINDERS = List.of(60, 30, 7);

    private ContractRules() {
    }

    /** A contract's scope: the ids it names. */
    public record Scope(Set<UUID> assetIds, Set<UUID> categoryIds, Set<UUID> branchIds) {
        public Scope {
            assetIds = assetIds == null ? Set.of() : Set.copyOf(assetIds);
            categoryIds = categoryIds == null ? Set.of() : Set.copyOf(categoryIds);
            branchIds = branchIds == null ? Set.of() : Set.copyOf(branchIds);
        }
    }

    /**
     * How closely the scope covers the asset: 0 when it does not; higher is closer (the asset named beats a category,
     * a nearer category beats one higher up). {@code categoryLineage}: the asset's category first, then each one above
     * it; {@code branchLineage}: its branch and each one above.
     */
    public static int match(Scope s, UUID assetId, List<UUID> categoryLineage, List<UUID> branchLineage) {
        if (!s.branchIds().isEmpty() && branchLineage.stream().noneMatch(s.branchIds()::contains)) return 0;
        if (s.assetIds().contains(assetId)) return 1000;
        for (int i = 0; i < categoryLineage.size(); i++) {
            if (s.categoryIds().contains(categoryLineage.get(i))) return 500 - i;
        }
        return 0;
    }

    /** Whether the contract runs on {@code day}: active, and from its start to its end date inclusive. */
    public static boolean running(boolean active, LocalDate start, LocalDate end, LocalDate day) {
        return active && !day.isBefore(start) && !day.isAfter(end);
    }

    /**
     * The reminder due today: the shortest of {@link #REMINDERS} the end date is now within, if it was not announced
     * yet ({@code lastSent}: the last reminder sent, in days; null when none). Null when nothing is due.
     */
    public static Integer reminderDue(LocalDate end, LocalDate today, Integer lastSent) {
        long left = ChronoUnit.DAYS.between(today, end);
        if (left < 0) return null;
        Integer due = null;
        for (int days : REMINDERS) if (left <= days) due = days;
        if (due == null) return null;
        return lastSent != null && lastSent <= due ? null : due;
    }

    /** 400 {@code DATES_INVALID} unless both dates are given and the end is not before the start. */
    public static void requireDates(LocalDate start, LocalDate end) {
        if (start == null || end == null || end.isBefore(start)) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Give the start and end dates (the end not before the start).", "DATES_INVALID");
        }
    }

    /** 400 {@code SCOPE_REQUIRED} unless the scope names at least one asset or category. */
    public static void requireCover(Scope s) {
        if (s.assetIds().isEmpty() && s.categoryIds().isEmpty()) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Name the assets or categories the contract covers.", "SCOPE_REQUIRED");
        }
    }
}
