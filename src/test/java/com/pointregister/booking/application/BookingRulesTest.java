package com.pointregister.booking.application;

import com.pointregister.exception.ApiError;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BookingRulesTest {
    private static final OffsetDateTime FRI = OffsetDateTime.of(2026, 12, 4, 8, 0, 0, 0, ZoneOffset.UTC);

    @Test
    void everyStarted24HoursIsADay() {
        assertThat(BookingRules.days(FRI, FRI.plusHours(3))).isEqualTo(1);
        assertThat(BookingRules.days(FRI, FRI.plusHours(24))).isEqualTo(1);
        assertThat(BookingRules.days(FRI, FRI.plusHours(24).plusMinutes(1))).isEqualTo(2);
        assertThat(BookingRules.days(FRI, FRI.plusDays(3))).isEqualTo(3);
    }

    @Test
    void windowsTouchingEndToEndDoNotOverlap() {
        assertThat(BookingRules.overlaps(FRI, FRI.plusDays(2), FRI.plusDays(2), FRI.plusDays(3))).isFalse();
        assertThat(BookingRules.overlaps(FRI, FRI.plusDays(2), FRI.plusDays(1), FRI.plusDays(3))).isTrue();
        assertThat(BookingRules.overlaps(FRI.plusHours(1), FRI.plusHours(2), FRI, FRI.plusDays(1))).isTrue();
    }

    @Test
    void utilisationCountsOnlyThePartInThePeriod() {
        // a 3-day booking from the Friday, in a week from the Sunday: 1 day of 7
        OffsetDateTime sunday = FRI.plusDays(2);
        long covered = BookingRules.covered(FRI, FRI.plusDays(3), sunday, sunday.plusDays(7));
        assertThat(covered).isEqualTo(24 * 3600);
        assertThat(BookingRules.percent(covered, 7 * 24 * 3600)).isEqualByComparingTo("14.3");
        assertThat(BookingRules.covered(FRI, FRI.plusDays(1), sunday, sunday.plusDays(1))).isZero();
        assertThat(BookingRules.percent(10, 0)).isEqualByComparingTo("0");
    }

    @Test
    void windowsAndAmountsAreChecked() {
        assertCode(() -> BookingRules.window(FRI, FRI), "WINDOW_INVALID");
        assertCode(() -> BookingRules.window(FRI, null), "WINDOW_INVALID");
        assertCode(() -> BookingRules.window(FRI, FRI.plusDays(366)), "WINDOW_INVALID");
        BookingRules.window(FRI, FRI.plusDays(365));
        assertThat(BookingRules.money(null)).isEqualByComparingTo("0");
        assertThat(BookingRules.money(new BigDecimal("150"))).isEqualByComparingTo("150.00");
        assertCode(() -> BookingRules.money(new BigDecimal("-5")), "AMOUNT_INVALID");
        assertCode(() -> BookingRules.money(new BigDecimal("1.005")), "AMOUNT_INVALID");
        assertThat(BookingRules.number(2026, 9)).isEqualTo("BK-2026-00009");
    }

    private static void assertCode(Runnable r, String code) {
        assertThatThrownBy(r::run).isInstanceOf(ApiError.class).extracting(e -> ((ApiError) e).getDetails()).isEqualTo(code);
    }
}
