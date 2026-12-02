package com.pointregister.mining.application;

import com.pointregister.exception.ApiError;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The Mining pack's rules: component hours and life, availability and utilisation. No Spring, no database. */
class MiningRulesTest {
    final LocalDate today = LocalDate.of(2026, 12, 2);
    final OffsetDateTime now = OffsetDateTime.of(2026, 12, 2, 12, 0, 0, 0, ZoneOffset.UTC);

    @Test
    void aFittedComponentRunsWithItsMachine() {
        // fitted at 3,000 hours on a machine at 1,060: the machine is now at 1,100
        assertThat(MiningRules.fittedHours(new BigDecimal("3000"), new BigDecimal("1060"), new BigDecimal("1100"))).isEqualByComparingTo("3040");
        // the machine's meter went back (a new meter): never less than when fitted
        assertThat(MiningRules.fittedHours(new BigDecimal("3000"), new BigDecimal("1060"), new BigDecimal("20"))).isEqualByComparingTo("3000");
        assertThat(MiningRules.fittedHours(new BigDecimal("3000"), new BigDecimal("1060"), null)).isEqualByComparingTo("3000");
    }

    @Test
    void lifeStates() {
        BigDecimal life = new BigDecimal("12000");
        assertThat(MiningRules.life(new BigDecimal("3040"), life)).isEqualTo(MiningRules.LifeState.OK);
        assertThat(MiningRules.life(new BigDecimal("9600"), life)).isEqualTo(MiningRules.LifeState.DUE_SOON);
        assertThat(MiningRules.life(new BigDecimal("12000"), life)).isEqualTo(MiningRules.LifeState.OVERDUE);
        assertThat(MiningRules.life(new BigDecimal("100"), null)).isEqualTo(MiningRules.LifeState.NO_LIFE);
        assertThat(MiningRules.used(new BigDecimal("3040"), life)).isEqualTo(25.3);
        assertThat(MiningRules.used(new BigDecimal("3040"), null)).isNull();
    }

    @Test
    void hoursADayAndTheChangeOut() {
        assertThat(MiningRules.perDay(new BigDecimal("1000"), now.minusDays(3), new BigDecimal("1060"), now)).isEqualTo(20.0);
        assertThat(MiningRules.perDay(new BigDecimal("1000"), now.minusHours(3), new BigDecimal("1060"), now)).isNull();
        assertThat(MiningRules.projected(new BigDecimal("8960"), 20.0, today)).isEqualTo(today.plusDays(448));
        assertThat(MiningRules.projected(new BigDecimal("-1"), 20.0, today)).isEqualTo(today);
        assertThat(MiningRules.projected(new BigDecimal("100"), null, today)).isNull();
    }

    @Test
    void availabilityAndUtilisation() {
        // 720 scheduled, 36 down: 684 available; 513 run is 75% of them
        assertThat(MiningRules.availability(720, 36)).isEqualTo(95.0);
        assertThat(MiningRules.utilisation(513.0, 684)).isEqualTo(75.0);
        assertThat(MiningRules.utilisation(900.0, 684)).isEqualTo(100.0);
        assertThat(MiningRules.utilisation(null, 684)).isNull();
        assertThat(MiningRules.mtbf(720, 36, 3)).isEqualTo(228.0);
        assertThat(MiningRules.mttr(36, 4)).isEqualTo(9.0);
    }

    @Test
    void hoursAndThePeriod() {
        assertThatThrownBy(() -> MiningRules.hours(new BigDecimal("-1"))).isInstanceOf(ApiError.class);
        assertThat(MiningRules.hours(null)).isNull();
        assertThatThrownBy(() -> MiningRules.period(today, today.minusDays(1), today)).isInstanceOf(ApiError.class);
        assertThat(MiningRules.period(null, null, today)[1]).isEqualTo(today);
    }
}
