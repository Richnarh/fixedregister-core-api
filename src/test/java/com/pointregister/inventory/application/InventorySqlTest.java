package com.pointregister.inventory.application;

import com.pointregister.inventory.domain.InventoryRules;
import com.pointregister.inventory.domain.InventoryRules.Counts;
import com.pointregister.movement.application.MovementService;
import com.pointregister.movement.domain.Movement;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class InventorySqlTest {
    final UUID org = UUID.randomUUID();
    final OffsetDateTime at = OffsetDateTime.of(2026, 11, 1, 0, 0, 0, 0, ZoneOffset.UTC);

    @Test
    void nowIsTheAssetTableWithoutDisposedAssets() {
        Map<String, Object> p = new LinkedHashMap<>();
        InventorySql.From f = InventorySql.source(org, null, InventorySql.Reach.everything(), p);
        assertThat(f.sql()).contains("FROM asset a").contains("a.status NOT IN ('DISPOSED', 'TRANSFERRED_OUT')").doesNotContain("asset_event");
        assertThat(f.reach()).isEmpty();
        assertThat(p).containsOnlyKeys("org");
    }

    @Test
    void asAtRebuildsEveryFieldFromItsFirstChangeAfterTheMoment() {
        Map<String, Object> p = new LinkedHashMap<>();
        String sql = InventorySql.source(org, at, InventorySql.Reach.everything(), p).sql();
        // both kinds of change record: a ledger step's "changes" and an UPDATED event's own data
        assertThat(sql).contains("COALESCE(e.data->'changes', CASE WHEN e.event_type = 'UPDATED' THEN e.data END)");
        for (String field : InventorySql.FIELDS.keySet()) {
            assertThat(sql).contains("jsonb_exists(c.ch, '" + field + "')");
        }
        // the old value of that first change, typed; the asset's value now when nothing changed since
        assertThat(sql).contains("CASE WHEN x.branch_id_ch IS NULL THEN a.branch_id ELSE CAST(x.branch_id_ch->>0 AS uuid) END AS branch_id")
                .contains("CAST(x.acquisition_cost_ch->>0 AS numeric) END AS cost")
                .contains("e.occurred_at > :at").contains("a.created_at <= :at").contains("rebuilt.status NOT IN ('DISPOSED', 'TRANSFERRED_OUT')");
        // no JDBC placeholder: the jsonb ? operator would be read as one
        assertThat(sql).doesNotContain(" ? ");
        assertThat(p).containsEntry("at", at);
    }

    @Test
    void reachAndNarrowingAreParameters() {
        UUID b = UUID.randomUUID();
        InventorySql.Query q = InventorySql.grouped(org, null, new InventorySql.Reach(List.of(b), List.of("EDUCATION")),
                new InventorySql.Narrow("b1.b2", null, "EDUCATION", "c1", List.of("IN_USE")), "category_id");
        assertThat(q.sql()).contains("inv.branch_id IN (:reach)").contains("inv.sector_code IN (:sectors)")
                .contains("b.path <@ CAST(:branchPath AS ltree)").contains("c.path <@ CAST(:categoryPath AS ltree)")
                .contains("inv.status IN (:statuses)").contains("GROUP BY inv.category_id, inv.status");
        assertThat(q.params()).containsEntry("reach", List.of(b)).containsEntry("sectors", List.of("EDUCATION"))
                .containsEntry("branchPath", "b1.b2").containsEntry("sector", "EDUCATION");
        InventorySql.Query none = InventorySql.grouped(org, null, new InventorySql.Reach(List.of(), List.of()),
                InventorySql.Narrow.none(), "branch_id");
        assertThat(none.params()).containsEntry("reach", List.of(new UUID(0, 0))).containsEntry("sectors", List.of(""));
        assertThatThrownBy(() -> InventorySql.grouped(org, null, InventorySql.Reach.everything(), InventorySql.Narrow.none(),
                "name; DROP TABLE asset")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aSnapshotIsTakenInOneStatementAndOnlyOncePerMonth() {
        InventorySql.Query q = InventorySql.takeSnapshot(org, UUID.randomUUID(), LocalDate.of(2026, 10, 31), at.plusMinutes(1));
        assertThat(q.params()).containsEntry("takenAt", at.plusMinutes(1));
        assertThat(q.sql()).startsWith("WITH snap AS").contains("ON CONFLICT (organisation_id, period) DO NOTHING RETURNING id")
                .contains("FROM snap CROSS JOIN run").doesNotContain(":reach");
        // the check rebuilds at the month's end, and marks what changed between then and the snapshot
        InventorySql.Query c = InventorySql.compare(org, UUID.randomUUID(), at, at.plusMinutes(1), 200);
        assertThat(c.sql()).contains("FULL OUTER JOIN").contains("IS DISTINCT FROM").contains("AS changed_after").endsWith("LIMIT 200");
        assertThat(c.params()).containsEntry("at", at).containsEntry("takenAt", at.plusMinutes(1));
    }

    @Test
    void levelsMomentsAndPeriods() {
        assertThat(InventoryRules.level(null)).isEqualTo(InventoryRules.Level.ORGANISATION);
        assertThat(InventoryRules.level(" category ")).isEqualTo(InventoryRules.Level.CATEGORY);
        assertThatThrownBy(() -> InventoryRules.level("division")).hasFieldOrPropertyWithValue("details", "LEVEL_INVALID");
        LocalDate today = LocalDate.of(2026, 11, 30);
        assertThat(InventoryRules.moment(null, today)).isNull();
        assertThat(InventoryRules.moment(today, today)).isNull();
        assertThat(InventoryRules.moment(LocalDate.of(2026, 10, 31), today)).isEqualTo(at);
        assertThatThrownBy(() -> InventoryRules.moment(today.plusDays(1), today)).hasFieldOrPropertyWithValue("details", "DATE_INVALID");
        assertThat(InventoryRules.previousMonthEnd(LocalDate.of(2026, 12, 1))).isEqualTo(LocalDate.of(2026, 11, 30));
        assertThat(InventoryRules.previousMonthEnd(LocalDate.of(2027, 3, 15))).isEqualTo(LocalDate.of(2027, 2, 28));
        assertThat(InventoryRules.monthEnd(LocalDate.of(2028, 2, 29))).isEqualTo(LocalDate.of(2028, 2, 29));
        assertThatThrownBy(() -> InventoryRules.monthEnd(LocalDate.of(2026, 10, 30))).hasFieldOrPropertyWithValue("details", "PERIOD_INVALID");
    }

    @Test
    void countsRollUpThroughTheTree() {
        UUID head = UUID.randomUUID(), north = UUID.randomUUID(), depot = UUID.randomUUID(), other = UUID.randomUUID();
        List<InventoryRules.Node> nodes = List.of(new InventoryRules.Node(head, "b1", null), new InventoryRules.Node(north, "b1.b2", head),
                new InventoryRules.Node(depot, "b1.b2.b3", north), new InventoryRules.Node(other, "b10", null));
        Map<UUID, Counts> own = new HashMap<>();
        own.put(head, Counts.zero().plus("IN_USE", "GHS", 2, new BigDecimal("200")));
        own.put(depot, Counts.zero().plus("IN_TRANSIT", "GHS", 1, new BigDecimal("50")).plus("IN_USE", "USD", 3, new BigDecimal("30")));
        own.put(other, Counts.zero().plus("IN_USE", "GHS", 7, BigDecimal.TEN));
        Map<UUID, Counts> rolled = InventoryRules.rollUp(nodes, own);
        assertThat(rolled.get(head).assets()).isEqualTo(6);
        // currencies are never added together
        assertThat(rolled.get(head).cost()).containsOnlyKeys("GHS", "USD");
        assertThat(rolled.get(head).cost().get("GHS")).isEqualByComparingTo("250");
        assertThat(rolled.get(head).cost().get("USD")).isEqualByComparingTo("30");
        // an asset without a cost counts, and costs nothing
        assertThat(Counts.zero().plus("IN_USE", "GHS", 1, null).cost()).isEmpty();
        assertThat(rolled.get(head).byStatus()).containsEntry("IN_USE", 5L).containsEntry("IN_TRANSIT", 1L);
        assertThat(rolled.get(north).assets()).isEqualTo(4);
        // b10 is not below b1
        assertThat(rolled.get(other).assets()).isEqualTo(7);
        assertThat(InventoryRules.depth("b1.b2.b3")).isEqualTo(3);
    }

    @Test
    void whereNowNamesTheMovementOrTheLocation() {
        UUID mv = UUID.randomUUID();
        assertThat(InventoryService.whereNow("IN_TRANSIT", new MovementService.Away(mv, "MV-2026-00042",
                Movement.Type.BRANCH_TO_BRANCH, Movement.Status.IN_TRANSIT, "Tema Depot"), "Accra", null))
                .isEqualTo(new InventoryService.WhereNow("IN_TRANSIT", "In transit to Tema Depot", mv, "MV-2026-00042"));
        assertThat(InventoryService.whereNow("WITH_THIRD_PARTY", new MovementService.Away(mv, "MV-2026-00043",
                Movement.Type.THIRD_PARTY, Movement.Status.WITH_THIRD_PARTY, "Kofi Repairs"), "Accra", null).text())
                .isEqualTo("Held by Kofi Repairs");
        assertThat(InventoryService.whereNow("MISSING", null, "Accra", "Room 4").kind()).isEqualTo("MISSING");
        assertThat(InventoryService.whereNow("IN_USE", null, "Accra", "Room 4").text()).isEqualTo("Room 4, Accra");
        assertThat(InventoryService.whereNow("IN_USE", null, "Accra", null).text()).isEqualTo("Accra");
    }
}
