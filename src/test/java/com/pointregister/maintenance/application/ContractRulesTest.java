package com.pointregister.maintenance.application;

import com.pointregister.exception.ApiError;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ContractRulesTest {
    private final UUID asset = UUID.randomUUID();
    private final UUID generators = UUID.randomUUID();
    private final UUID power = UUID.randomUUID();
    private final UUID accra = UUID.randomUUID();
    private final UUID ghana = UUID.randomUUID();
    private final List<UUID> categories = List.of(generators, power);
    private final List<UUID> branches = List.of(accra, ghana);

    @Test
    void theAssetNamedBeatsItsCategoryAndANearCategoryBeatsAHigherOne() {
        int named = ContractRules.match(new ContractRules.Scope(Set.of(asset), Set.of(), Set.of()), asset, categories, branches);
        int category = ContractRules.match(new ContractRules.Scope(Set.of(), Set.of(generators), Set.of()), asset, categories, branches);
        int parent = ContractRules.match(new ContractRules.Scope(Set.of(), Set.of(power), Set.of()), asset, categories, branches);
        assertThat(named).isGreaterThan(category);
        assertThat(category).isGreaterThan(parent);
        assertThat(parent).isPositive();
        assertThat(ContractRules.match(new ContractRules.Scope(Set.of(), Set.of(UUID.randomUUID()), Set.of()), asset, categories, branches)).isZero();
    }

    @Test
    void branchesNamedLimitTheCoverToThemAndThoseBelow() {
        assertThat(ContractRules.match(new ContractRules.Scope(Set.of(), Set.of(power), Set.of(ghana)), asset, categories, branches)).isPositive();
        assertThat(ContractRules.match(new ContractRules.Scope(Set.of(asset), Set.of(), Set.of(UUID.randomUUID())), asset, categories, branches)).isZero();
    }

    @Test
    void aContractRunsFromItsStartToItsEndInclusive() {
        LocalDate start = LocalDate.of(2026, 1, 1);
        LocalDate end = LocalDate.of(2026, 12, 31);
        assertThat(ContractRules.running(true, start, end, start)).isTrue();
        assertThat(ContractRules.running(true, start, end, end)).isTrue();
        assertThat(ContractRules.running(true, start, end, end.plusDays(1))).isFalse();
        assertThat(ContractRules.running(false, start, end, start)).isFalse();
    }

    @Test
    void expiryIsAnnouncedAt60_30And7DaysEachOnce() {
        LocalDate end = LocalDate.of(2027, 3, 1);
        assertThat(ContractRules.reminderDue(end, end.minusDays(70), null)).isNull();
        assertThat(ContractRules.reminderDue(end, end.minusDays(60), null)).isEqualTo(60);
        assertThat(ContractRules.reminderDue(end, end.minusDays(45), 60)).isNull();
        assertThat(ContractRules.reminderDue(end, end.minusDays(20), 60)).isEqualTo(30);
        // a contract first seen a week before its end gets only the last reminder
        assertThat(ContractRules.reminderDue(end, end.minusDays(5), null)).isEqualTo(7);
        assertThat(ContractRules.reminderDue(end, end.minusDays(5), 7)).isNull();
        assertThat(ContractRules.reminderDue(end, end.plusDays(1), null)).isNull();
    }

    @Test
    void aContractHasDatesInOrderAndCoversSomething() {
        assertCode(() -> ContractRules.requireDates(LocalDate.of(2026, 5, 1), LocalDate.of(2026, 4, 30)), "DATES_INVALID");
        assertCode(() -> ContractRules.requireDates(null, LocalDate.of(2026, 4, 30)), "DATES_INVALID");
        assertCode(() -> ContractRules.requireCover(new ContractRules.Scope(Set.of(), Set.of(), Set.of(accra))), "SCOPE_REQUIRED");
    }

    @Test
    void anAssetIsFlaggedWhenItsYearOfRepairsPassesTheSettingsShareOfItsCost() {
        BigDecimal threshold = MaintenanceInsights.threshold(new BigDecimal("10000"), new BigDecimal("50"));
        assertThat(threshold).isEqualByComparingTo("5000");
        assertThat(MaintenanceInsights.repairOrReplace(new BigDecimal("5000.01"), threshold)).isTrue();
        assertThat(MaintenanceInsights.repairOrReplace(new BigDecimal("5000"), threshold)).isFalse();
        // no cost on record: never flagged
        assertThat(MaintenanceInsights.threshold(null, new BigDecimal("50"))).isNull();
        assertThat(MaintenanceInsights.repairOrReplace(new BigDecimal("99999"), null)).isFalse();
    }

    @Test
    void reportsAreNamedAsInTheirPaths() {
        assertThat(MaintenanceReports.type("repair-replace")).isEqualTo(MaintenanceReports.Type.REPAIR_REPLACE);
        assertThat(MaintenanceReports.type("BELOW_MINIMUM")).isEqualTo(MaintenanceReports.Type.BELOW_MINIMUM);
        assertCode(() -> MaintenanceReports.type("nonsense"), "REPORT_NOT_FOUND");
    }

    private static void assertCode(Runnable r, String code) {
        assertThatThrownBy(r::run).isInstanceOf(ApiError.class).extracting(e -> ((ApiError) e).getDetails()).isEqualTo(code);
    }
}
