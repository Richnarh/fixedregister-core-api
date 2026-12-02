package com.pointregister.biological.application;

import com.pointregister.biological.domain.BioMovement;
import com.pointregister.exception.ApiError;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BiologicalRulesTest {

    @Test
    void aFlockIsValuedAtFairValueLessCostsToSell() {
        // 1,200 birds at GH₵85 each, 5% costs to sell: 96,900.00
        assertThat(BiologicalRules.fairValue(new BigDecimal("1200"), new BigDecimal("85.00"), new BigDecimal("5.00")))
                .isEqualByComparingTo("96900.00");
        assertThat(BiologicalRules.unitValue(new BigDecimal("85.00"), new BigDecimal("5.00"))).isEqualByComparingTo("80.75");
        assertThat(BiologicalRules.unitValue(null, null)).isNull();
    }

    @Test
    void theGainLeavesOutWhatWasBoughtAndAddsBackWhatWasSold() {
        // valued at 96,900; then 200 birds bought for 16,000 and 100 sold for 9,000; valued again at 105,000
        BigDecimal gain = BiologicalRules.gainLoss(new BigDecimal("105000.00"), new BigDecimal("96900.00"), new BigDecimal("16000.00"),
                new BigDecimal("9000.00"));
        assertThat(gain).isEqualByComparingTo("1100.00");
        // deaths with no sale lower the value: a loss
        assertThat(BiologicalRules.gainLoss(new BigDecimal("90000.00"), new BigDecimal("96900.00"), BigDecimal.ZERO, BigDecimal.ZERO))
                .isEqualByComparingTo("-6900.00");
    }

    @Test
    void movementsAddOrTakeByTheirKind() {
        assertThat(BiologicalRules.signed(BioMovement.Kind.BIRTH, BigDecimal.TEN)).isEqualByComparingTo("10");
        assertThat(BiologicalRules.signed(BioMovement.Kind.DEATH, BigDecimal.TEN)).isEqualByComparingTo("-10");
        assertThat(BiologicalRules.signed(BioMovement.Kind.TRANSFER_OUT, BigDecimal.ONE)).isEqualByComparingTo("-1");
        assertThat(BiologicalRules.RECORDABLE).doesNotContain(BioMovement.Kind.OPENING, BioMovement.Kind.COUNT_ADJUST, BioMovement.Kind.TRANSFER_IN);
    }

    @Test
    void quantitiesAmountsAndPercentagesAreChecked() {
        assertCode(() -> BiologicalRules.quantity(BigDecimal.ZERO), "QUANTITY_INVALID");
        assertCode(() -> BiologicalRules.quantity(new BigDecimal("1.0001")), "QUANTITY_INVALID");
        assertThat(BiologicalRules.counted(BigDecimal.ZERO)).isEqualByComparingTo("0");
        assertCode(() -> BiologicalRules.money(new BigDecimal("-1")), "AMOUNT_INVALID");
        assertThat(BiologicalRules.money(null)).isNull();
        assertThat(BiologicalRules.percent(null)).isEqualByComparingTo("0");
        assertCode(() -> BiologicalRules.percent(new BigDecimal("101")), "PERCENT_INVALID");
        assertCode(() -> BiologicalRules.price(new BigDecimal("1000000000000.00")), "AMOUNT_INVALID");
        assertCode(() -> BiologicalRules.requireFits(new BigDecimal("100000000000")), "QUANTITY_INVALID");
        assertThat(BiologicalRules.PRICED).contains(BioMovement.Kind.SALE, BioMovement.Kind.PURCHASE, BioMovement.Kind.HARVEST);
    }

    private static void assertCode(Runnable r, String code) {
        assertThatThrownBy(r::run).isInstanceOf(ApiError.class).extracting(e -> ((ApiError) e).getDetails()).isEqualTo(code);
    }
}
