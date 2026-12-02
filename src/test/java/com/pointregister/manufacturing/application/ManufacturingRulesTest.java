package com.pointregister.manufacturing.application;

import com.pointregister.exception.ApiError;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The Manufacturing pack's rules: criticality, reliability figures, cycle rates and projections. No Spring, no database. */
class ManufacturingRulesTest {
    final LocalDate today = LocalDate.of(2026, 12, 2);
    final OffsetDateTime now = OffsetDateTime.of(2026, 12, 2, 12, 0, 0, 0, ZoneOffset.UTC);

    @Test
    void criticalityIsAOrBOrCOrNotSet() {
        assertThat(ManufacturingRules.criticality(" a ")).isEqualTo("A");
        assertThat(ManufacturingRules.criticality("C")).isEqualTo("C");
        assertThat(ManufacturingRules.criticality("Life support")).isEqualTo(ManufacturingRules.NOT_SET);
        assertThat(ManufacturingRules.criticality(null)).isEqualTo(ManufacturingRules.NOT_SET);
    }

    @Test
    void availabilityMtbfAndMttr() {
        assertThat(ManufacturingRules.availability(0, 0)).isNull();
        assertThat(ManufacturingRules.availability(200, 10)).isEqualTo(95.0);
        // 720 scheduled hours, 20 down, 4 breakdowns: 175 hours between failures; 20 hours over 5 stoppages: 4 to repair
        assertThat(ManufacturingRules.mtbf(720, 20, 4)).isEqualTo(175.0);
        assertThat(ManufacturingRules.mtbf(720, 20, 0)).isNull();
        assertThat(ManufacturingRules.mttr(20, 5)).isEqualTo(4.0);
        assertThat(ManufacturingRules.mttr(0, 0)).isNull();
    }

    @Test
    void cyclesADayAndTheProjectedDay() {
        assertThat(ManufacturingRules.perDay(new BigDecimal("10000"), now.minusDays(3), new BigDecimal("16000"), now)).isEqualTo(2000.0);
        // less than a day apart, or the counter went back: no rate
        assertThat(ManufacturingRules.perDay(new BigDecimal("10000"), now.minusHours(5), new BigDecimal("16000"), now)).isNull();
        assertThat(ManufacturingRules.perDay(new BigDecimal("16000"), now.minusDays(3), new BigDecimal("100"), now)).isNull();
        BigDecimal left = ManufacturingRules.left(new BigDecimal("50000"), new BigDecimal("16000"));
        assertThat(left).isEqualByComparingTo("34000");
        assertThat(ManufacturingRules.projected(left, 2000.0, today)).isEqualTo(today.plusDays(17));
        assertThat(ManufacturingRules.projected(new BigDecimal("-5"), 2000.0, today)).isEqualTo(today);
        assertThat(ManufacturingRules.projected(left, null, today)).isNull();
    }

    @Test
    void quantitiesTextAndThePeriod() {
        assertThat(ManufacturingRules.quantity(null)).isEqualByComparingTo("1");
        assertThatThrownBy(() -> ManufacturingRules.quantity(BigDecimal.ZERO)).isInstanceOf(ApiError.class);
        // rounds to zero at three decimals, or more than the column holds: refused, never a database error
        assertThatThrownBy(() -> ManufacturingRules.quantity(new BigDecimal("0.0004"))).isInstanceOf(ApiError.class);
        assertThatThrownBy(() -> ManufacturingRules.quantity(new BigDecimal("100000000000"))).isInstanceOf(ApiError.class);
        assertThat(ManufacturingRules.quantity(new BigDecimal("0.0005"))).isEqualByComparingTo("0.001");
        assertThat(ManufacturingRules.text("  Main drive ", 80, "X")).isEqualTo("Main drive");
        assertThatThrownBy(() -> ManufacturingRules.text("x".repeat(81), 80, "TEXT_TOO_LONG")).isInstanceOf(ApiError.class);
        assertThatThrownBy(() -> ManufacturingRules.period(today, today.minusDays(1), today)).isInstanceOf(ApiError.class);
        assertThat(ManufacturingRules.period(null, null, today)[0]).isEqualTo(today.minusMonths(1));
    }
}
