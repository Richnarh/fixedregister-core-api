package com.pointregister.inventory.application;

import com.pointregister.inventory.application.AssetFlowRules.Line;
import com.pointregister.inventory.application.AssetFlowRules.Placement;
import com.pointregister.inventory.application.AssetFlowRules.State;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.*;
import java.util.function.Predicate;

import static org.assertj.core.api.Assertions.assertThat;

class AssetFlowRulesTest {
    static final UUID HEAD = UUID.randomUUID();
    static final UUID EAST = UUID.randomUUID();
    static final UUID DESKS = UUID.randomUUID();
    static final UUID CHAIRS = UUID.randomUUID();
    /** Counting the head office's desks of Education. */
    static final Predicate<UUID> BRANCH = HEAD::equals;
    static final Predicate<State> SCOPE = s -> BRANCH.test(s.branchId()) && "EDUCATION".equals(s.sectorCode()) && DESKS.equals(s.categoryId());

    static State at(UUID branch, String cost) {
        return new State(branch, "EDUCATION", DESKS, cost == null ? null : new BigDecimal(cost), "GHS");
    }

    static Placement place(State open, State close, String exit) {
        return AssetFlowRules.place(UUID.randomUUID(), open, close, SCOPE, BRANCH, exit);
    }

    @Test
    void eachAssetFallsOnOneLine() {
        assertThat(place(at(HEAD, "100"), at(HEAD, "100"), null).line()).isNull();
        assertThat(place(at(HEAD, "100"), at(HEAD, "120"), null).line()).isEqualTo(Line.VALUE_CHANGE);
        assertThat(place(null, at(HEAD, "100"), null).line()).isEqualTo(Line.ADDITION);
        assertThat(place(at(EAST, "100"), at(HEAD, "100"), null).line()).isEqualTo(Line.TRANSFER_IN);
        assertThat(place(at(HEAD, "100"), at(EAST, "100"), null).line()).isEqualTo(Line.TRANSFER_OUT);
        State chair = new State(HEAD, "EDUCATION", CHAIRS, new BigDecimal("50"), "GHS");
        assertThat(place(chair, at(HEAD, "50"), null).line()).isEqualTo(Line.RECLASSIFIED_IN);
        assertThat(place(at(HEAD, "50"), chair, null).line()).isEqualTo(Line.RECLASSIFIED_OUT);
        assertThat(place(at(HEAD, "100"), null, "SOLD").line()).isEqualTo(Line.SOLD);
        assertThat(place(at(HEAD, "100"), null, "STOLEN").line()).isEqualTo(Line.STOLEN);
        assertThat(place(at(HEAD, "100"), null, null).line()).isEqualTo(Line.REMOVED);
        assertThat(place(at(HEAD, "100"), null, "TRANSFER_OUT").line()).isEqualTo(Line.REMOVED);
        // never counted: not in the report
        assertThat(place(at(EAST, "100"), at(EAST, "100"), null)).isNull();
        assertThat(place(null, at(EAST, "100"), null)).isNull();
    }

    @Test
    void theFlowTiesOpeningToClosing() {
        Map<UUID, State> open = new HashMap<>();
        Map<UUID, State> close = new HashMap<>();
        List<Placement> placements = new ArrayList<>();
        UUID kept = UUID.randomUUID(), revalued = UUID.randomUUID(), added = UUID.randomUUID(), sold = UUID.randomUUID(),
                moved = UUID.randomUUID(), dollars = UUID.randomUUID();
        open.put(kept, at(HEAD, "100"));
        close.put(kept, at(HEAD, "100"));
        open.put(revalued, at(HEAD, "200"));
        close.put(revalued, at(HEAD, "150"));
        close.put(added, at(HEAD, "300"));
        open.put(sold, at(HEAD, "80"));
        open.put(moved, at(HEAD, null));
        close.put(moved, at(EAST, null));
        // a currency change moves cost between currencies
        open.put(dollars, at(HEAD, "40"));
        close.put(dollars, new State(HEAD, "EDUCATION", DESKS, new BigDecimal("500"), "USD"));
        Map<UUID, String> exits = Map.of(sold, "SOLD");
        for (UUID a : List.of(kept, revalued, added, sold, moved, dollars)) {
            placements.add(AssetFlowRules.place(a, open.get(a), close.get(a), SCOPE, BRANCH, exits.get(a)));
        }
        AssetFlowRules.Flow flow = AssetFlowRules.flow(placements, open, close);
        assertThat(flow.balances()).isTrue();
        assertThat(flow.lines().get(Line.OPENING).assets()).isEqualTo(5);
        assertThat(flow.lines().get(Line.OPENING).cost()).containsEntry("GHS", new BigDecimal("420"));
        assertThat(flow.lines().get(Line.ADDITION).assets()).isEqualTo(1);
        assertThat(flow.lines().get(Line.SOLD).cost()).containsEntry("GHS", new BigDecimal("80"));
        assertThat(flow.lines().get(Line.TRANSFER_OUT).assets()).isEqualTo(1);
        assertThat(flow.lines().get(Line.VALUE_CHANGE).assets()).isEqualTo(2);
        assertThat(flow.lines().get(Line.VALUE_CHANGE).cost()).containsEntry("GHS", new BigDecimal("-90"))
                .containsEntry("USD", new BigDecimal("500"));
        assertThat(flow.lines().get(Line.CLOSING).assets()).isEqualTo(4);
        assertThat(flow.lines().get(Line.CLOSING).cost()).containsEntry("GHS", new BigDecimal("550")).containsEntry("USD", new BigDecimal("500"));
    }

    @Test
    void anAssetThatCameAndWentShowsBothLines() {
        UUID id = UUID.randomUUID();
        State sold = at(HEAD, "700");
        Placement p = AssetFlowRules.placeTransient(id, sold, SCOPE, "SOLD");
        assertThat(p.line()).isEqualTo(Line.ADDITION);
        assertThat(p.exit()).isEqualTo(Line.SOLD);
        assertThat(p.opening()).isFalse();
        assertThat(p.closing()).isFalse();
        // out of scope, or never known: not in the report
        assertThat(AssetFlowRules.placeTransient(id, at(EAST, "700"), SCOPE, "SOLD")).isNull();
        assertThat(AssetFlowRules.placeTransient(id, null, SCOPE, "SOLD")).isNull();

        AssetFlowRules.Flow flow = AssetFlowRules.flow(List.of(p), Map.of(), Map.of(), Map.of(id, sold));
        assertThat(flow.balances()).isTrue();
        assertThat(flow.lines().get(Line.ADDITION).assets()).isEqualTo(1);
        assertThat(flow.lines().get(Line.SOLD).cost()).containsEntry("GHS", new BigDecimal("700"));
        assertThat(flow.lines().get(Line.CLOSING).assets()).isZero();
    }

    @Test
    void anUnbalancedFlowIsCaught() {
        Map<Line, AssetFlowRules.Total> lines = new LinkedHashMap<>();
        for (Line l : Line.values()) lines.put(l, new AssetFlowRules.Total(0, Map.of()));
        lines.put(Line.OPENING, new AssetFlowRules.Total(2, Map.of("GHS", BigDecimal.TEN)));
        lines.put(Line.CLOSING, new AssetFlowRules.Total(2, Map.of("GHS", BigDecimal.ONE)));
        assertThat(AssetFlowRules.balances(lines)).isFalse();
        lines.put(Line.CLOSING, new AssetFlowRules.Total(1, Map.of("GHS", BigDecimal.TEN)));
        assertThat(AssetFlowRules.balances(lines)).isFalse();
        lines.put(Line.CLOSING, new AssetFlowRules.Total(2, Map.of("GHS", new BigDecimal("10.00"))));
        assertThat(AssetFlowRules.balances(lines)).isTrue();
    }
}
