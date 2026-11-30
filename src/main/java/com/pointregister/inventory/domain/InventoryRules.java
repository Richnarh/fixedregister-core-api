package com.pointregister.inventory.domain;

import com.pointregister.exception.ApiError;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.TemporalAdjusters;
import java.util.*;

/** The inventory's rules, free of the database: levels, the moment "as at" means, counts and their roll-up. */
public final class InventoryRules {

    /** What the inventory is counted by. ORGANISATION is the branch tree from the top. */
    public enum Level { ORGANISATION, BRANCH, LOCATION, CUSTODIAN, SECTOR, CATEGORY }

    /**
     * Assets, their cost per currency (assets of different currencies are never added together), and how many of each
     * status.
     */
    public record Counts(long assets, Map<String, BigDecimal> cost, Map<String, Long> byStatus) {
        public static Counts zero() {
            return new Counts(0, Map.of(), Map.of());
        }

        public Counts plus(Counts o) {
            Map<String, Long> s = new TreeMap<>(byStatus);
            o.byStatus.forEach((k, v) -> s.merge(k, v, Long::sum));
            Map<String, BigDecimal> c = new TreeMap<>(cost);
            o.cost.forEach((k, v) -> c.merge(k, v, BigDecimal::add));
            return new Counts(assets + o.assets, Collections.unmodifiableMap(c), Collections.unmodifiableMap(s));
        }

        /** {@code n} assets of a status, costing {@code c} in {@code currency} (an asset without a cost adds none). */
        public Counts plus(String status, String currency, long n, BigDecimal c) {
            Map<String, BigDecimal> cost = c == null || currency == null ? Map.of() : Map.of(currency, c);
            return plus(new Counts(n, cost, Map.of(status, n)));
        }
    }

    /** A node of a tree (branch, location, category): its id, its ltree path, its parent. */
    public record Node(UUID id, String path, UUID parentId) {
    }

    private InventoryRules() {
    }

    /** {@code level} as sent, ignoring case; 400 {@code LEVEL_INVALID} otherwise. Default ORGANISATION. */
    public static Level level(String input) {
        if (input == null || input.isBlank()) return Level.ORGANISATION;
        try {
            return Level.valueOf(input.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "The level is organisation, branch, location, custodian, sector or category.",
                    "LEVEL_INVALID");
        }
    }

    /**
     * The moment counted: null (now) when no date or today is asked; the end of a past day (the start of the next,
     * UTC like the rest of the app's dates). 400 {@code DATE_INVALID} for a future date.
     */
    public static OffsetDateTime moment(LocalDate asAt, LocalDate today) {
        if (asAt == null || asAt.equals(today)) return null;
        if (asAt.isAfter(today)) throw new ApiError(HttpStatus.BAD_REQUEST, "The date cannot be in the future.", "DATE_INVALID");
        return asAt.plusDays(1).atStartOfDay().atOffset(ZoneOffset.UTC);
    }

    /** The last day of the month before {@code today}: the period the next snapshot is for. */
    public static LocalDate previousMonthEnd(LocalDate today) {
        return today.withDayOfMonth(1).minusDays(1);
    }

    /** A month-end date ({@code 2026-10-31}); 400 {@code PERIOD_INVALID} for any other day. */
    public static LocalDate monthEnd(LocalDate period) {
        if (period == null || !period.equals(period.with(TemporalAdjusters.lastDayOfMonth()))) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "A snapshot period is the last day of a month.", "PERIOD_INVALID");
        }
        return period;
    }

    /** Whether {@code path} is {@code root} or below it (ltree paths of labels). */
    public static boolean inSubtree(String path, String root) {
        return path.equals(root) || path.startsWith(root + ".");
    }

    /** Each node's own counts plus those of every node below it, in the order of {@code nodes}. */
    public static Map<UUID, Counts> rollUp(List<Node> nodes, Map<UUID, Counts> own) {
        Map<UUID, Counts> out = new LinkedHashMap<>();
        for (Node n : nodes) {
            Counts total = Counts.zero();
            for (Node d : nodes) {
                if (!inSubtree(d.path(), n.path())) continue;
                Counts c = own.get(d.id());
                if (c != null) total = total.plus(c);
            }
            out.put(n.id(), total);
        }
        return out;
    }

    /** The depth of an ltree path: {@code b1.b4} is 2. */
    public static int depth(String path) {
        return path.isEmpty() ? 0 : path.split("\\.").length;
    }
}
