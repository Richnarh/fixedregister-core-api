package com.pointregister.inventory.application;

import java.math.BigDecimal;
import java.util.*;
import java.util.function.Predicate;

/**
 * The asset flow report's arithmetic, with no database: which line each asset falls on between the opening and the
 * closing moment, and the totals. Opening + every line in - every line out + value changes = closing, by count and by
 * cost per currency; {@link #flow} checks it.
 */
public final class AssetFlowRules {

    private AssetFlowRules() {
    }

    /** An asset at a moment: where it belongs and what it cost. Null when it did not exist or was disposed of. */
    public record State(UUID branchId, String sectorCode, UUID categoryId, BigDecimal cost, String currency) {
    }

    public enum Direction { OPENING, IN, OUT, VALUE, CLOSING }

    /** The report's lines, in order. Exits are by their type. */
    public enum Line {
        OPENING(Direction.OPENING),
        ADDITION(Direction.IN),
        TRANSFER_IN(Direction.IN),
        RECLASSIFIED_IN(Direction.IN),
        TRANSFER_OUT(Direction.OUT),
        RECLASSIFIED_OUT(Direction.OUT),
        SOLD(Direction.OUT),
        DONATED(Direction.OUT),
        SCRAPPED(Direction.OUT),
        DESTROYED(Direction.OUT),
        LOST(Direction.OUT),
        STOLEN(Direction.OUT),
        RETURNED_TO_LESSOR(Direction.OUT),
        /** Transferred to another organisation on the platform (Phase 4). */
        TRANSFERRED_OUT(Direction.OUT),
        REMOVED(Direction.OUT),
        VALUE_CHANGE(Direction.VALUE),
        CLOSING(Direction.CLOSING);

        public final Direction direction;

        Line(Direction direction) {
            this.direction = direction;
        }
    }

    /**
     * One asset's place in the report: in the opening, the closing, or both, and the line it moved on. An asset that
     * came and went within the period has two lines: its ADDITION and its {@code exit}.
     */
    public record Placement(UUID assetId, boolean opening, boolean closing, Line line, Line exit) {
        public Placement(UUID assetId, boolean opening, boolean closing, Line line) {
            this(assetId, opening, closing, line, null);
        }
    }

    /**
     * Where one asset goes. {@code inScope} says whether a state is counted (within reach and the level asked for);
     * {@code exitType} is the type of its disposal in the period, if any.
     * <ul>
     *   <li>counted at both moments: no line (a value change if its cost or currency changed);</li>
     *   <li>counted only at the close: an ADDITION when it did not exist (or was not counted anywhere) at the opening;
     *       a TRANSFER_IN when its branch brought it in, else RECLASSIFIED_IN (sector or category);</li>
     *   <li>counted only at the opening: its exit type when disposed of; REMOVED when gone without one; TRANSFER_OUT
     *       when its branch took it out, else RECLASSIFIED_OUT;</li>
     *   <li>counted at neither: not in the report.</li>
     * </ul>
     */
    public static Placement place(UUID assetId, State open, State close, Predicate<State> inScope, Predicate<UUID> branchInScope,
                                  String exitType) {
        boolean o = open != null && inScope.test(open);
        boolean c = close != null && inScope.test(close);
        if (o && c) {
            boolean changed = !Objects.equals(open.currency(), close.currency()) || compare(open.cost(), close.cost()) != 0;
            return new Placement(assetId, true, true, changed ? Line.VALUE_CHANGE : null);
        }
        if (c) {
            if (open == null) return new Placement(assetId, false, true, Line.ADDITION);
            boolean byBranch = !branchInScope.test(open.branchId()) && branchInScope.test(close.branchId());
            return new Placement(assetId, false, true, byBranch ? Line.TRANSFER_IN : Line.RECLASSIFIED_IN);
        }
        if (o) {
            if (close == null) {
                Line exit = exitType == null ? Line.REMOVED : exitLine(exitType);
                return new Placement(assetId, true, false, exit);
            }
            boolean byBranch = !branchInScope.test(close.branchId());
            return new Placement(assetId, true, false, byBranch ? Line.TRANSFER_OUT : Line.RECLASSIFIED_OUT);
        }
        return null;
    }

    /**
     * An asset registered and disposed of within the period, counted at neither moment: an ADDITION and its exit, so
     * the period shows both. {@code state} is the asset as it was disposed of; null when it is not counted there.
     */
    public static Placement placeTransient(UUID assetId, State state, Predicate<State> inScope, String exitType) {
        if (state == null || !inScope.test(state)) return null;
        return new Placement(assetId, false, false, Line.ADDITION, exitType == null ? Line.REMOVED : exitLine(exitType));
    }

    static Line exitLine(String type) {
        try {
            Line l = Line.valueOf(type);
            return l.direction == Direction.OUT && l != Line.TRANSFER_OUT && l != Line.RECLASSIFIED_OUT ? l : Line.REMOVED;
        } catch (IllegalArgumentException e) {
            return Line.REMOVED;
        }
    }

    private static int compare(BigDecimal a, BigDecimal b) {
        if (a == null || b == null) return a == b ? 0 : 1;
        return a.compareTo(b);
    }

    /** One line's total: how many assets and their cost per currency (signed for value changes). */
    public record Total(long assets, Map<String, BigDecimal> cost) {
    }

    /** The whole flow, its lines in order, and whether it ties opening to closing. */
    public record Flow(Map<Line, Total> lines, boolean balances) {
    }

    /**
     * Adds up the placements. A line's cost is the opening state's for an asset going out, the closing state's for one
     * coming in; a value change is the closing cost less the opening cost (by currency). Checks that opening + in - out
     * + value = closing in count and in every currency.
     */
    public static Flow flow(List<Placement> placements, Map<UUID, State> open, Map<UUID, State> close) {
        return flow(placements, open, close, Map.of());
    }

    /** As above, with the states of the assets that came and went within the period ({@link #placeTransient}). */
    public static Flow flow(List<Placement> placements, Map<UUID, State> open, Map<UUID, State> close, Map<UUID, State> transients) {
        Map<Line, long[]> counts = new EnumMap<>(Line.class);
        Map<Line, Map<String, BigDecimal>> costs = new EnumMap<>(Line.class);
        for (Line l : Line.values()) {
            counts.put(l, new long[1]);
            costs.put(l, new TreeMap<>());
        }
        for (Placement p : placements) {
            State o = open.get(p.assetId());
            State c = close.get(p.assetId());
            if (p.opening()) add(counts, costs, Line.OPENING, o, BigDecimal.ONE);
            if (p.closing()) add(counts, costs, Line.CLOSING, c, BigDecimal.ONE);
            if (p.exit() != null) {
                State t = transients.get(p.assetId());
                add(counts, costs, p.line(), t, BigDecimal.ONE);
                add(counts, costs, p.exit(), t, BigDecimal.ONE);
                continue;
            }
            if (p.line() == null) continue;
            switch (p.line().direction) {
                case IN -> add(counts, costs, p.line(), c, BigDecimal.ONE);
                case OUT -> add(counts, costs, p.line(), o, BigDecimal.ONE);
                case VALUE -> {
                    counts.get(Line.VALUE_CHANGE)[0]++;
                    money(costs.get(Line.VALUE_CHANGE), c, BigDecimal.ONE);
                    money(costs.get(Line.VALUE_CHANGE), o, BigDecimal.ONE.negate());
                }
                default -> {
                }
            }
        }
        Map<Line, Total> lines = new LinkedHashMap<>();
        for (Line l : Line.values()) lines.put(l, new Total(counts.get(l)[0], costs.get(l)));
        return new Flow(lines, balances(lines));
    }

    private static void add(Map<Line, long[]> counts, Map<Line, Map<String, BigDecimal>> costs, Line line, State s, BigDecimal sign) {
        counts.get(line)[0]++;
        money(costs.get(line), s, sign);
    }

    private static void money(Map<String, BigDecimal> into, State s, BigDecimal sign) {
        if (s == null || s.cost() == null || s.currency() == null) return;
        into.merge(s.currency(), s.cost().multiply(sign), BigDecimal::add);
    }

    /** Opening + in - out (+ value changes for cost) = closing, in count and in every currency. */
    static boolean balances(Map<Line, Total> lines) {
        long count = 0;
        Map<String, BigDecimal> cost = new TreeMap<>();
        for (Map.Entry<Line, Total> e : lines.entrySet()) {
            Direction d = e.getKey().direction;
            if (d == Direction.CLOSING) continue;
            BigDecimal sign = d == Direction.OUT ? BigDecimal.ONE.negate() : BigDecimal.ONE;
            if (d != Direction.VALUE) count += d == Direction.OUT ? -e.getValue().assets() : e.getValue().assets();
            e.getValue().cost().forEach((cur, v) -> cost.merge(cur, v.multiply(sign), BigDecimal::add));
        }
        Total closing = lines.get(Line.CLOSING);
        if (count != closing.assets()) return false;
        Set<String> currencies = new TreeSet<>(cost.keySet());
        currencies.addAll(closing.cost().keySet());
        for (String cur : currencies) {
            BigDecimal a = cost.getOrDefault(cur, BigDecimal.ZERO);
            BigDecimal b = closing.cost().getOrDefault(cur, BigDecimal.ZERO);
            if (a.compareTo(b) != 0) return false;
        }
        return true;
    }
}
