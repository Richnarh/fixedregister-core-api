package com.pointregister.fleet.application;

import com.pointregister.exception.ApiError;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The Fleet pack's rules: licence classes and states, odometers, consumption between full fills. No Spring, no database. */
class FleetRulesTest {

    @Test
    void licenceClassesAreTheDvlasOnceEachInCapitals() {
        assertThat(FleetRules.classes(List.of("b", "C", "B", " "))).containsExactly("B", "C");
        assertThat(FleetRules.classes(null)).isEmpty();
        assertThatThrownBy(() -> FleetRules.classes(List.of("Z"))).isInstanceOf(ApiError.class).hasMessageContaining("A to H");
    }

    @Test
    void aLicenceIsValidExpiringOrExpired() {
        LocalDate today = LocalDate.of(2026, 12, 2);
        assertThat(FleetRules.licence(today.plusDays(31), today)).isEqualTo(FleetRules.LicenceState.VALID);
        assertThat(FleetRules.licence(today.plusDays(30), today)).isEqualTo(FleetRules.LicenceState.EXPIRING);
        assertThat(FleetRules.licence(today, today)).isEqualTo(FleetRules.LicenceState.EXPIRING);
        assertThat(FleetRules.licence(today.minusDays(1), today)).isEqualTo(FleetRules.LicenceState.EXPIRED);
    }

    @Test
    void theOdometerOnlyGoesForward() {
        FleetRules.requireForward(new BigDecimal("1000"), new BigDecimal("1000"));
        FleetRules.requireForward(null, new BigDecimal("1000"));
        FleetRules.requireForward(new BigDecimal("10"), null);
        assertThatThrownBy(() -> FleetRules.requireForward(new BigDecimal("999.9"), new BigDecimal("1000")))
                .isInstanceOf(ApiError.class).hasMessageContaining("1000 km");
        assertThat(FleetRules.distance(new BigDecimal("100"), new BigDecimal("220.5"))).isEqualByComparingTo("120.5");
        assertThat(FleetRules.distance(null, new BigDecimal("220"))).isNull();
    }

    @Test
    void consumptionRunsBetweenFullFills() {
        // full at 10,000 (the start); 20 litres partial; full at 10,400 with 12 litres: 400 km on 32 litres
        List<FleetRules.Fill> fills = List.of(new FleetRules.Fill(new BigDecimal("10000"), new BigDecimal("40"), true),
                new FleetRules.Fill(null, new BigDecimal("20"), false),
                new FleetRules.Fill(new BigDecimal("10400"), new BigDecimal("12"), true));
        assertThat(FleetRules.kmPerLitre(fills)).isEqualByComparingTo("12.50");
        // one fill, or no full fill with an odometer: nothing to tell
        assertThat(FleetRules.kmPerLitre(fills.subList(0, 1))).isNull();
        assertThat(FleetRules.kmPerLitre(List.of(new FleetRules.Fill(null, new BigDecimal("40"), true),
                new FleetRules.Fill(null, new BigDecimal("40"), true)))).isNull();
        // a partial fill at the end waits for the next full one
        List<FleetRules.Fill> pending = List.of(fills.get(0), fills.get(1), fills.get(2), new FleetRules.Fill(new BigDecimal("10500"), new BigDecimal("5"), false));
        assertThat(FleetRules.kmPerLitre(pending)).isEqualByComparingTo("12.50");
    }

    @Test
    void numbersAndText() {
        assertThat(FleetRules.accidentNumber(2026, 7)).isEqualTo("ACC-2026-00007");
        assertThat(FleetRules.text("  ", 10, "X")).isNull();
        assertThatThrownBy(() -> FleetRules.text("x".repeat(11), 10, "TOO_LONG")).isInstanceOf(ApiError.class);
        assertThatThrownBy(() -> FleetRules.positive(BigDecimal.ZERO, "LITRES_INVALID", "Give the litres.")).isInstanceOf(ApiError.class);
        assertThat(FleetRules.positive(new BigDecimal("40.555"), "L", "m")).isEqualByComparingTo("40.56");
    }
}
