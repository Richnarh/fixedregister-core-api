package com.pointregister.healthcare.application;

import com.pointregister.exception.ApiError;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The Healthcare pack's rules: calibration states, rates, uptime and the period. No Spring, no database. */
class HealthcareRulesTest {
    final LocalDate today = LocalDate.of(2026, 12, 2);

    @Test
    void aCalibrationIsOverdueDueSoonOkOrNotPlanned() {
        assertThat(HealthcareRules.calibration(null, today)).isEqualTo(HealthcareRules.CalibrationState.NOT_PLANNED);
        assertThat(HealthcareRules.calibration(today.minusDays(1), today)).isEqualTo(HealthcareRules.CalibrationState.OVERDUE);
        assertThat(HealthcareRules.calibration(today, today)).isEqualTo(HealthcareRules.CalibrationState.DUE_SOON);
        assertThat(HealthcareRules.calibration(today.plusDays(30), today)).isEqualTo(HealthcareRules.CalibrationState.DUE_SOON);
        assertThat(HealthcareRules.calibration(today.plusDays(31), today)).isEqualTo(HealthcareRules.CalibrationState.OK);
        assertThat(HealthcareRules.daysLeft(today.minusDays(3), today)).isEqualTo(-3);
        assertThat(HealthcareRules.daysLeft(null, today)).isNull();
    }

    @Test
    void aDateFieldIsReadOrIgnored() {
        assertThat(HealthcareRules.date("2027-01-15")).isEqualTo(LocalDate.of(2027, 1, 15));
        assertThat(HealthcareRules.date("15/01/2027")).isNull();
        assertThat(HealthcareRules.date(" ")).isNull();
    }

    @Test
    void ratesAndUptime() {
        assertThat(HealthcareRules.rate(0, 0)).isNull();
        assertThat(HealthcareRules.rate(2, 1)).isEqualTo(66.7);
        assertThat(HealthcareRules.uptime(0, 0)).isNull();
        assertThat(HealthcareRules.uptime(100, 5)).isEqualTo(95.0);
        // down longer than scheduled (a breakdown outside the hours counted) never goes below zero
        assertThat(HealthcareRules.uptime(10, 30)).isEqualTo(0.0);
    }

    @Test
    void departmentsAndThePeriod() {
        assertThat(HealthcareRules.department(null)).isEqualTo(HealthcareRules.NO_DEPARTMENT);
        assertThat(HealthcareRules.department(" ICU ")).isEqualTo("ICU");
        LocalDate[] p = HealthcareRules.period(null, null, today);
        assertThat(p[0]).isEqualTo(today.minusMonths(1));
        assertThat(p[1]).isEqualTo(today);
        assertThatThrownBy(() -> HealthcareRules.period(today, today.minusDays(1), today)).isInstanceOf(ApiError.class);
        assertThatThrownBy(() -> HealthcareRules.period(today.minusDays(401), today, today)).isInstanceOf(ApiError.class);
    }
}
