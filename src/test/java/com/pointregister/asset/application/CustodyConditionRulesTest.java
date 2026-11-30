package com.pointregister.asset.application;

import com.pointregister.asset.domain.Asset;
import com.pointregister.asset.domain.CustodyAssignment;
import com.pointregister.asset.domain.DamageReport;
import com.pointregister.exception.ApiError;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

class CustodyConditionRulesTest {
    static final OffsetDateTime NOW = OffsetDateTime.of(2026, 11, 30, 9, 0, 0, 0, ZoneOffset.UTC);

    static String code(Executable e) {
        try {
            e.execute();
        } catch (ApiError error) {
            return error.getDetails();
        } catch (Throwable t) {
            fail(t);
        }
        return null;
    }

    // ---- custody

    @Test
    void onlyAnAssetOnSiteIsHandedOut() {
        CustodyRules.requireAvailable(Asset.Status.IN_USE);
        CustodyRules.requireAvailable(Asset.Status.IN_STORE);
        for (Asset.Status s : new Asset.Status[]{Asset.Status.UNDER_REPAIR, Asset.Status.MISSING, Asset.Status.IN_TRANSIT,
                Asset.Status.WITH_THIRD_PARTY, Asset.Status.DISPOSED}) {
            assertThat(code(() -> CustodyRules.requireAvailable(s))).as(s.name()).isEqualTo("ASSET_NOT_AVAILABLE");
        }
    }

    @Test
    void aCheckoutIsDueInTheFutureAndWithinTwoYears() {
        assertThat(code(() -> CustodyRules.dueAt(null, NOW))).isEqualTo("DUE_DATE_REQUIRED");
        assertThat(code(() -> CustodyRules.dueAt(NOW, NOW))).isEqualTo("DUE_DATE_PAST");
        assertThat(code(() -> CustodyRules.dueAt(NOW.plusDays(731), NOW))).isEqualTo("DUE_DATE_TOO_FAR");
        assertThat(CustodyRules.dueAt(NOW.plusDays(7), NOW)).isEqualTo(NOW.plusDays(7));
        assertThat(CustodyRules.dueAt(NOW.plusDays(730), NOW)).isEqualTo(NOW.plusDays(730));
    }

    @Test
    void anAssetComesBackOnSite() {
        assertThat(CustodyRules.backStatus(null)).isNull();
        assertThat(CustodyRules.backStatus(Asset.Status.UNDER_REPAIR)).isEqualTo(Asset.Status.UNDER_REPAIR);
        assertThat(code(() -> CustodyRules.backStatus(Asset.Status.MISSING))).isEqualTo("STATUS_NOT_ALLOWED");
        assertThat(code(() -> CustodyRules.backStatus(Asset.Status.DISPOSED))).isEqualTo("STATUS_NOT_ALLOWED");
    }

    @Test
    void returnAndCheckInMatchTheirKind() {
        CustodyRules.requireKind(CustodyAssignment.Kind.ASSIGNMENT, CustodyAssignment.Kind.ASSIGNMENT);
        assertThat(code(() -> CustodyRules.requireKind(CustodyAssignment.Kind.CHECKOUT, CustodyAssignment.Kind.ASSIGNMENT)))
                .isEqualTo("CUSTODY_KIND_MISMATCH");
    }

    @Test
    void overdueIsACheckoutPastItsDateNotBack() {
        assertThat(CustodyRules.overdue(CustodyAssignment.Kind.CHECKOUT, NOW.minusHours(1), null, NOW)).isTrue();
        assertThat(CustodyRules.overdue(CustodyAssignment.Kind.CHECKOUT, NOW.plusHours(1), null, NOW)).isFalse();
        assertThat(CustodyRules.overdue(CustodyAssignment.Kind.CHECKOUT, NOW.minusHours(1), NOW, NOW)).isFalse();
        assertThat(CustodyRules.overdue(CustodyAssignment.Kind.ASSIGNMENT, null, null, NOW)).isFalse();
    }

    @Test
    void notes() {
        assertThat(CustodyRules.note("  ")).isNull();
        assertThat(CustodyRules.note(" ok ")).isEqualTo("ok");
        assertThat(code(() -> CustodyRules.note("x".repeat(1001)))).isEqualTo("NOTE_TOO_LONG");
    }

    // ---- condition and damage

    @Test
    void damageLeavesTheConditionItsSeverityImpliesWhenWorse() {
        assertThat(ConditionRules.afterDamage(DamageReport.Severity.MINOR, null, Asset.Condition.GOOD)).isNull();
        assertThat(ConditionRules.afterDamage(DamageReport.Severity.MODERATE, null, Asset.Condition.GOOD)).isEqualTo(Asset.Condition.FAIR);
        assertThat(ConditionRules.afterDamage(DamageReport.Severity.MAJOR, null, Asset.Condition.NEW)).isEqualTo(Asset.Condition.POOR);
        assertThat(ConditionRules.afterDamage(DamageReport.Severity.TOTAL_LOSS, null, null)).isEqualTo(Asset.Condition.BROKEN);
        // never better than now
        assertThat(ConditionRules.afterDamage(DamageReport.Severity.MODERATE, null, Asset.Condition.POOR)).isNull();
        // what is sent wins, unless it is no change
        assertThat(ConditionRules.afterDamage(DamageReport.Severity.MAJOR, Asset.Condition.FAIR, Asset.Condition.GOOD))
                .isEqualTo(Asset.Condition.FAIR);
        assertThat(ConditionRules.afterDamage(DamageReport.Severity.MAJOR, Asset.Condition.GOOD, Asset.Condition.GOOD)).isNull();
    }

    @Test
    void theSameCauseWithinAWeekIsADuplicate() {
        LocalDate d = LocalDate.of(2026, 11, 20);
        assertThat(ConditionRules.duplicate(DamageReport.Cause.WATER, d, DamageReport.Cause.WATER, d.plusDays(7))).isTrue();
        assertThat(ConditionRules.duplicate(DamageReport.Cause.WATER, d, DamageReport.Cause.WATER, d.minusDays(7))).isTrue();
        assertThat(ConditionRules.duplicate(DamageReport.Cause.WATER, d, DamageReport.Cause.WATER, d.plusDays(8))).isFalse();
        assertThat(ConditionRules.duplicate(DamageReport.Cause.WATER, d, DamageReport.Cause.FIRE, d)).isFalse();
    }

    @Test
    void damageFields() {
        LocalDate today = LocalDate.of(2026, 11, 30);
        assertThat(ConditionRules.occurredOn(null, today)).isEqualTo(today);
        assertThat(code(() -> ConditionRules.occurredOn(today.plusDays(1), today))).isEqualTo("DATE_IN_FUTURE");
        assertThat(code(() -> ConditionRules.description(" "))).isEqualTo("DESCRIPTION_REQUIRED");
        assertThat(code(() -> ConditionRules.description("x".repeat(2001)))).isEqualTo("DESCRIPTION_REQUIRED");
        assertThat(ConditionRules.cost(new BigDecimal("150.50"))).isEqualByComparingTo("150.5");
        assertThat(code(() -> ConditionRules.cost(new BigDecimal("-1")))).isEqualTo("COST_INVALID");
        assertThat(code(() -> ConditionRules.cost(new BigDecimal("1.005")))).isEqualTo("COST_INVALID");
        assertThat(code(() -> ConditionRules.text("x".repeat(101), 100, "TEXT_TOO_LONG"))).isEqualTo("TEXT_TOO_LONG");
    }

    @Test
    void onlyAnAssetOnSiteMovesWithinItsBranch() {
        ConditionRules.requireMovable(Asset.Status.UNDER_REPAIR);
        assertThat(code(() -> ConditionRules.requireMovable(Asset.Status.IN_TRANSIT))).isEqualTo("ASSET_NOT_MOVABLE");
        assertThat(code(() -> ConditionRules.requireMovable(Asset.Status.MISSING))).isEqualTo("ASSET_NOT_MOVABLE");
    }

    @Test
    void conditionStatusChanges() {
        assertThat(ConditionRules.status(Asset.Status.IN_USE, null)).isNull();
        assertThat(ConditionRules.status(Asset.Status.IN_USE, Asset.Status.IN_USE)).isNull();
        assertThat(ConditionRules.status(Asset.Status.IN_USE, Asset.Status.UNDER_REPAIR)).isEqualTo(Asset.Status.UNDER_REPAIR);
        assertThat(code(() -> ConditionRules.status(Asset.Status.IN_USE, Asset.Status.DISPOSED))).isEqualTo("STATUS_NOT_ALLOWED");
        assertThat(code(() -> ConditionRules.status(Asset.Status.IN_TRANSIT, Asset.Status.IN_USE))).isEqualTo("ASSET_AWAY");
    }

    // ---- age band

    @Test
    void ageBands() {
        LocalDate today = LocalDate.of(2026, 11, 30);
        assertThat(AssetRules.ageBand(null, 60, today)).isEqualTo(AssetRules.AgeBand.UNKNOWN);
        assertThat(AssetRules.ageBand(today, null, today)).isEqualTo(AssetRules.AgeBand.UNKNOWN);
        assertThat(AssetRules.ageBand(today.minusMonths(14), 60, today)).isEqualTo(AssetRules.AgeBand.NEW);
        assertThat(AssetRules.ageBand(today.minusMonths(15), 60, today)).isEqualTo(AssetRules.AgeBand.MID_LIFE);
        assertThat(AssetRules.ageBand(today.minusMonths(45), 60, today)).isEqualTo(AssetRules.AgeBand.LATE_LIFE);
        assertThat(AssetRules.ageBand(today.minusMonths(59), 60, today)).isEqualTo(AssetRules.AgeBand.LATE_LIFE);
        assertThat(AssetRules.ageBand(today.minusMonths(60), 60, today)).isEqualTo(AssetRules.AgeBand.BEYOND_LIFE);
        // not in service yet
        assertThat(AssetRules.ageBand(today.plusMonths(2), 60, today)).isEqualTo(AssetRules.AgeBand.NEW);
        assertThat(AssetRules.usefulLife(null)).isNull();
        assertThat(code(() -> AssetRules.usefulLife(0))).isEqualTo("USEFUL_LIFE_INVALID");
        assertThat(code(() -> AssetRules.usefulLife(1201))).isEqualTo("USEFUL_LIFE_INVALID");
    }

    @Test
    void theOverdueReminderNamesTheAssetHolderAndDate() {
        assertThat(CustodyOverdueJob.describe("Laptop", "ICT-0042", "Ama Mensah", NOW))
                .isEqualTo("Laptop (ICT-0042), checked out to Ama Mensah, due on 30 Nov 2026");
        assertThat(CustodyOverdueJob.describe("Projector", null, "Kofi", NOW)).startsWith("Projector, checked out to Kofi");
    }
}
