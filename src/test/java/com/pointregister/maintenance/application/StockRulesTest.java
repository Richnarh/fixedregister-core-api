package com.pointregister.maintenance.application;

import com.pointregister.exception.ApiError;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StockRulesTest {
    private static BigDecimal d(String v) {
        return new BigDecimal(v);
    }

    @Test
    void receiptsMoveTheAverageAndIssuesKeepIt() {
        StockRules.Level empty = new StockRules.Level(null, null);
        StockRules.Level first = StockRules.receive(empty, d("10"), d("5.00"));
        assertThat(first.quantity()).isEqualByComparingTo("10");
        assertThat(first.avgCost()).isEqualByComparingTo("5");
        // 10 at 5 and 30 at 7: (50 + 210) / 40 = 6.5
        StockRules.Level second = StockRules.receive(first, d("30"), d("7"));
        assertThat(second.avgCost()).isEqualByComparingTo("6.5");
        StockRules.Level issued = StockRules.take(second, d("15"));
        assertThat(issued.quantity()).isEqualByComparingTo("25");
        assertThat(issued.avgCost()).isEqualByComparingTo("6.5");
        assertThat(StockRules.value(d("15"), issued.avgCost())).isEqualByComparingTo("97.50");
    }

    @Test
    void aStoreEmptiedKeepsItsLastAverageForAReturn() {
        StockRules.Level out = StockRules.take(new StockRules.Level(d("4"), d("12.3456")), d("4"));
        assertThat(out.quantity()).isZero();
        assertThat(out.avgCost()).isEqualByComparingTo("12.3456");
        assertThat(StockRules.receive(out, d("1"), out.avgCost()).avgCost()).isEqualByComparingTo("12.3456");
    }

    @Test
    void stockNeverGoesBelowZero() {
        assertThatThrownBy(() -> StockRules.take(new StockRules.Level(d("2.5"), d("1")), d("3")))
                .isInstanceOf(ApiError.class)
                .satisfies(e -> {
                    assertThat(((ApiError) e).getDetails()).isEqualTo("STOCK_INSUFFICIENT");
                    assertThat(e.getMessage()).contains("Only 2.5 in stock");
                });
    }

    @Test
    void quantitiesAreAboveZeroWithThreeDecimalsAndCostsNotNegative() {
        for (String bad : new String[]{"0", "-1", "0.0001"}) {
            assertThatThrownBy(() -> StockRules.requirePositive(d(bad))).as(bad)
                    .isInstanceOf(ApiError.class).extracting(e -> ((ApiError) e).getDetails()).isEqualTo("QUANTITY_INVALID");
        }
        assertThat(StockRules.requirePositive(d("0.125"))).isEqualByComparingTo("0.125");
        assertThatThrownBy(() -> StockRules.receive(new StockRules.Level(null, null), d("1"), d("-0.01")))
                .isInstanceOf(ApiError.class).extracting(e -> ((ApiError) e).getDetails()).isEqualTo("COST_INVALID");
    }

    @Test
    void belowMinimumSuggestsAnOrderUpToTheReorderLevel() {
        assertThat(StockRules.belowMinimum(d("3"), d("5"))).isTrue();
        assertThat(StockRules.belowMinimum(d("5"), d("5"))).isFalse();
        assertThat(StockRules.belowMinimum(d("0"), null)).isFalse();
        assertThat(StockRules.reorderSuggestion(d("3"), d("5"), d("20"))).isEqualByComparingTo("17");
        assertThat(StockRules.reorderSuggestion(d("3"), d("5"), null)).isEqualByComparingTo("2");
        assertThat(StockRules.reorderSuggestion(d("6"), d("5"), d("20"))).isZero();
    }
}
