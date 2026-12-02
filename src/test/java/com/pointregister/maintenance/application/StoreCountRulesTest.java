package com.pointregister.maintenance.application;

import com.pointregister.exception.ApiError;
import com.pointregister.maintenance.domain.StoreCount;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.EnumSet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StoreCountRulesTest {

    @Test
    void aDifferenceIsWhatWasCountedLessWhatTheStoreHeld() {
        assertThat(StoreCountRules.difference(new BigDecimal("12"), new BigDecimal("10"))).isEqualByComparingTo("-2");
        assertThat(StoreCountRules.difference(new BigDecimal("4.5"), new BigDecimal("5"))).isEqualByComparingTo("0.5");
        assertThat(StoreCountRules.difference(null, new BigDecimal("3"))).isEqualByComparingTo("3");
        assertThat(StoreCountRules.difference(new BigDecimal("3"), null)).isNull();
    }

    @Test
    void countsAreZeroOrMoreWithAtMostThreeDecimals() {
        assertThat(StoreCountRules.counted(BigDecimal.ZERO)).isEqualByComparingTo("0");
        assertThat(StoreCountRules.counted(new BigDecimal("2.125"))).isEqualByComparingTo("2.125");
        assertCode(() -> StoreCountRules.counted(new BigDecimal("-1")), "QUANTITY_INVALID");
        assertCode(() -> StoreCountRules.counted(new BigDecimal("1.0001")), "QUANTITY_INVALID");
        assertCode(() -> StoreCountRules.counted(null), "QUANTITY_INVALID");
        assertCode(() -> StoreCountRules.counted(new BigDecimal("100000000000")), "QUANTITY_INVALID");
        assertThat(StoreCountRules.counted(new BigDecimal("99999999999.999"))).isNotNull();
    }

    @Test
    void aCountIsNumberedAndNamedAfterItsStore() {
        assertThat(StoreCountRules.number(2026, 12)).isEqualTo("SC-2026-00012");
        assertThat(StoreCountRules.name(" ", "Tema Stores", LocalDate.of(2026, 12, 1))).isEqualTo("Count of Tema Stores on 1 Dec 2026");
        assertThat(StoreCountRules.name("Year-end count", "Tema Stores", LocalDate.of(2026, 12, 1))).isEqualTo("Year-end count");
        assertCode(() -> StoreCountRules.name("x".repeat(121), "S", LocalDate.of(2026, 12, 1)), "TEXT_TOO_LONG");
    }

    @Test
    void stepsFollowTheirOrder() {
        StoreCountRules.requireStatus(StoreCount.Status.COUNTING, EnumSet.of(StoreCount.Status.COUNTING));
        assertCode(() -> StoreCountRules.requireStatus(StoreCount.Status.CLOSED, EnumSet.of(StoreCount.Status.RECONCILING)), "COUNT_WRONG_STATUS");
    }

    private static void assertCode(Runnable r, String code) {
        assertThatThrownBy(r::run).isInstanceOf(ApiError.class).extracting(e -> ((ApiError) e).getDetails()).isEqualTo(code);
    }
}
