package com.pointregister.asset.application;

import com.pointregister.asset.domain.Asset;
import com.pointregister.exception.ApiError;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;

/** The asset register's rules and the ledger's snapshots. No Spring, no database. */
class AssetRulesTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Test
    void theBranchIsPickedWhenThereIsOnlyOne() {
        UUID head = UUID.randomUUID();
        UUID east = UUID.randomUUID();
        assertThat(AssetRules.pickBranch(null, List.of(head))).isEqualTo(head);
        assertThat(AssetRules.pickBranch(east, List.of(head))).isEqualTo(east);
        assertThat(code(() -> AssetRules.pickBranch(null, List.of(head, east)))).isEqualTo("BRANCH_REQUIRED");
        assertThat(code(() -> AssetRules.pickBranch(null, List.of()))).isEqualTo("NO_OPEN_BRANCH");
    }

    @Test
    void disposalIsNotAnEdit() {
        assertThat(AssetRules.settableStatus(Asset.Status.UNDER_REPAIR)).isEqualTo(Asset.Status.UNDER_REPAIR);
        assertThat(code(() -> AssetRules.settableStatus(Asset.Status.DISPOSED))).isEqualTo("STATUS_NOT_ALLOWED");
        Asset disposed = new Asset();
        disposed.setStatus(Asset.Status.DISPOSED);
        assertThat(code(() -> AssetRules.requireEditable(disposed))).isEqualTo("ASSET_DISPOSED");
        AssetRules.requireEditable(new Asset());
    }

    @Test
    void awayStatusesAreSetByMovementsOnly() {
        assertThat(code(() -> AssetRules.settableStatus(Asset.Status.IN_TRANSIT))).isEqualTo("STATUS_NOT_ALLOWED");
        assertThat(code(() -> AssetRules.settableStatus(Asset.Status.WITH_THIRD_PARTY))).isEqualTo("STATUS_NOT_ALLOWED");
        // an edit cannot bring an asset back from a movement either
        assertThat(code(() -> AssetRules.editStatus(Asset.Status.IN_TRANSIT, Asset.Status.IN_USE))).isEqualTo("ASSET_AWAY");
        assertThat(code(() -> AssetRules.editStatus(Asset.Status.WITH_THIRD_PARTY, Asset.Status.IN_STORE))).isEqualTo("ASSET_AWAY");
        assertThat(AssetRules.editStatus(Asset.Status.IN_TRANSIT, Asset.Status.IN_TRANSIT)).isEqualTo(Asset.Status.IN_TRANSIT);
        assertThat(code(() -> AssetRules.editStatus(Asset.Status.IN_TRANSIT, Asset.Status.DISPOSED))).isEqualTo("STATUS_NOT_ALLOWED");
        assertThat(AssetRules.editStatus(Asset.Status.MISSING, Asset.Status.IN_USE)).isEqualTo(Asset.Status.IN_USE);
    }

    @Test
    void anAssetTransferredOutHasLeftLikeADisposedOne() {
        assertThat(AssetRules.gone(Asset.Status.TRANSFERRED_OUT)).isTrue();
        assertThat(AssetRules.gone(Asset.Status.DISPOSED)).isTrue();
        assertThat(AssetRules.gone(Asset.Status.IN_TRANSIT)).isFalse();
        assertThat(AssetRules.allowed(Asset.Status.IN_TRANSIT, Asset.Status.TRANSFERRED_OUT)).isTrue();
        assertThat(AssetRules.allowed(Asset.Status.IN_USE, Asset.Status.TRANSFERRED_OUT)).isTrue();
        assertThat(AssetRules.allowed(Asset.Status.TRANSFERRED_OUT, Asset.Status.IN_USE)).isFalse();
        assertThat(code(() -> AssetRules.settableStatus(Asset.Status.TRANSFERRED_OUT))).isEqualTo("STATUS_NOT_ALLOWED");
        Asset gone = new Asset();
        gone.setStatus(Asset.Status.TRANSFERRED_OUT);
        assertThat(code(() -> AssetRules.requireEditable(gone))).isEqualTo("ASSET_DISPOSED");
    }

    @Test
    void onlyAllowedTransitions() {
        for (Asset.Status s : Asset.Status.values()) {
            assertThat(AssetRules.allowed(s, s)).as(s.name()).isTrue();
            assertThat(AssetRules.TRANSITIONS).containsKey(s);
        }
        for (Asset.Status s : Asset.Status.values()) {
            if (s != Asset.Status.DISPOSED) {
                assertThat(AssetRules.allowed(Asset.Status.DISPOSED, s)).as("disposed is final").isFalse();
            }
        }
        // a missing asset is found or written off, never sent anywhere
        assertThat(AssetRules.allowed(Asset.Status.MISSING, Asset.Status.IN_TRANSIT)).isFalse();
        assertThat(AssetRules.allowed(Asset.Status.MISSING, Asset.Status.WITH_THIRD_PARTY)).isFalse();
        assertThat(AssetRules.allowed(Asset.Status.MISSING, Asset.Status.DISPOSED)).isTrue();
        // in transit: received, damaged on receipt or short; never straight to a third party or disposed of
        assertThat(AssetRules.allowed(Asset.Status.IN_TRANSIT, Asset.Status.UNDER_REPAIR)).isTrue();
        assertThat(AssetRules.allowed(Asset.Status.IN_TRANSIT, Asset.Status.MISSING)).isTrue();
        assertThat(AssetRules.allowed(Asset.Status.IN_TRANSIT, Asset.Status.WITH_THIRD_PARTY)).isFalse();
        assertThat(AssetRules.allowed(Asset.Status.IN_TRANSIT, Asset.Status.DISPOSED)).isFalse();
        assertThat(AssetRules.allowed(Asset.Status.WITH_THIRD_PARTY, Asset.Status.IN_TRANSIT)).isFalse();
        assertThat(code(() -> AssetRules.requireTransition(Asset.Status.DISPOSED, Asset.Status.IN_USE)))
                .isEqualTo("STATUS_TRANSITION_NOT_ALLOWED");
    }

    @Test
    void codesAndNames() {
        assertThat(AssetRules.code("  SCH-DSK-0001 ")).isEqualTo("SCH-DSK-0001");
        assertThat(AssetRules.code("   ")).isNull();
        assertThat(AssetRules.code(null)).isNull();
        assertThat(code(() -> AssetRules.code("A".repeat(61)))).isEqualTo("CODE_INVALID");
        assertThat(code(() -> AssetRules.code("A\nB"))).isEqualTo("CODE_INVALID");
        assertThat(AssetRules.name(" Desk 1 ")).isEqualTo("Desk 1");
        assertThat(code(() -> AssetRules.name(" "))).isEqualTo("NAME_REQUIRED");
        assertThat(code(() -> AssetRules.name("x".repeat(201)))).isEqualTo("NAME_REQUIRED");
    }

    @Test
    void aDiffListsOnlyWhatChanged() {
        Map<String, Object> before = new LinkedHashMap<>();
        before.put("name", "Desk");
        before.put("acquisitionCost", new BigDecimal("12.50"));
        before.put("locationId", "l-1");
        before.put("attributes.seats", JSON.readTree("2"));
        Map<String, Object> after = new LinkedHashMap<>(before);
        after.put("acquisitionCost", new BigDecimal("12.5"));
        after.put("locationId", null);
        after.put("attributes.seats", JSON.readTree("3"));
        after.put("attributes.material", JSON.readTree("\"Wood\""));
        Map<String, List<Object>> diff = AssetRules.diff(before, after);
        assertThat(diff).containsOnlyKeys("locationId", "attributes.seats", "attributes.material");
        assertThat(diff.get("locationId")).containsExactly("l-1", null);
        assertThat(diff.get("attributes.material").getFirst()).isNull();
        assertThat(AssetRules.diff(before, new LinkedHashMap<>(before))).isEmpty();
    }

    @Test
    void theAllSectorsViewCountsPerSectorStatusAndCurrency() {
        var summary = AssetRules.summary(List.of("EDUCATION", "GENERAL_BUSINESS"), List.of(
                new AssetRules.Count("EDUCATION", "IN_USE", "GHS", 40, new BigDecimal("12000.50")),
                new AssetRules.Count("EDUCATION", "MISSING", "GHS", 2, new BigDecimal("300")),
                new AssetRules.Count("EDUCATION", "IN_USE", "USD", 1, new BigDecimal("900")),
                new AssetRules.Count("EDUCATION", "IN_STORE", "GHS", 3, BigDecimal.ZERO)));
        assertThat(summary.sectors()).extracting(AssetService.SectorSummary::sectorCode).containsExactly("EDUCATION", "GENERAL_BUSINESS");
        AssetService.SectorSummary school = summary.sectors().getFirst();
        assertThat(school.assets()).isEqualTo(46);
        assertThat(school.byStatus()).containsExactly(Map.entry("IN_STORE", 3L), Map.entry("IN_USE", 41L), Map.entry("MISSING", 2L));
        assertThat(school.cost().get("GHS")).isEqualByComparingTo("12300.50");
        assertThat(school.cost().get("USD")).isEqualByComparingTo("900");
        // a sector with no assets yet is listed with zeros
        assertThat(summary.sectors().get(1).assets()).isZero();
        assertThat(summary.sectors().get(1).byStatus()).isEmpty();
        assertThat(summary.total().sectorCode()).isNull();
        assertThat(summary.total().assets()).isEqualTo(46);
    }

    @Test
    void eventsAreNumberedPerAsset() {
        assertThat(AssetRules.nextSeq(null)).isEqualTo(1);
        assertThat(AssetRules.nextSeq(4)).isEqualTo(5);
    }

    @Test
    void theLedgerSnapshotHasPlainValuesAndOneEntryPerAttribute() {
        Asset a = new Asset();
        UUID category = UUID.randomUUID();
        a.setSectorCode("EDUCATION");
        a.setCategoryId(category);
        a.setBranchId(UUID.randomUUID());
        a.setName("Desk 1");
        a.setStatus(Asset.Status.IN_USE);
        a.setAcquiredCondition(Asset.Condition.NEW);
        a.setAcquisitionDate(LocalDate.of(2026, 9, 1));
        a.setAcquisitionCost(new BigDecimal("450.00"));
        a.setAttributes("{\"seats\": 2, \"material\": \"Wood\"}");
        Map<String, Object> s = AssetService.snapshot(a);
        assertThat(s.get("categoryId")).isEqualTo(category.toString());
        assertThat(s.get("status")).isEqualTo("IN_USE");
        assertThat(s.get("acquisitionDate")).isEqualTo("2026-09-01");
        assertThat(s.get("attributes.seats").toString()).isEqualTo("2");
        assertThat(s.keySet()).containsSubsequence("attributes.material", "attributes.seats");
        assertThat(s).containsKey("locationId");
        Map<String, Object> registered = AssetService.withoutNulls(s);
        assertThat(registered).doesNotContainKey("locationId").containsKey("name");
        // the registered event's data is plain JSON
        assertThat(JSON.writeValueAsString(registered)).contains("\"attributes.seats\":2").contains("\"acquisitionCost\":450.00");
    }

    @Test
    void moneyAndCurrency() {
        assertThat(AssetService.cost(new BigDecimal("1250.5"))).isEqualByComparingTo("1250.50");
        assertThat(AssetService.cost(null)).isNull();
        assertThat(code(() -> AssetService.cost(new BigDecimal("-1")))).isEqualTo("COST_INVALID");
        assertThat(code(() -> AssetService.cost(new BigDecimal("1.234")))).isEqualTo("COST_INVALID");
        assertThat(code(() -> AssetService.cost(new BigDecimal("1000000000000")))).isEqualTo("COST_INVALID");
        assertThat(AssetService.currency(" usd ")).isEqualTo("USD");
        assertThat(code(() -> AssetService.currency("CEDI"))).isEqualTo("CURRENCY_INVALID");
    }

    @Test
    void onlyTheseValuesCanBeCleared() {
        assertThat(AssetService.CLEARABLE).contains("locationId", "custodianMembershipId", "tagCode")
                // a code is replaced (the old one stays an alias), never emptied
                .doesNotContain("code", "name", "categoryId", "branchId", "status", "currency", "attributes");
    }

    private static String code(Runnable r) {
        try {
            r.run();
        } catch (ApiError e) {
            return e.getDetails();
        }
        throw new AssertionError("no ApiError");
    }
}
