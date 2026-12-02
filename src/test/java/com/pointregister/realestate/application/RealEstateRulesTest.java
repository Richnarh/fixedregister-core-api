package com.pointregister.realestate.application;

import com.pointregister.exception.ApiError;
import com.pointregister.realestate.domain.ReLease;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The Real Estate pack's rules: lease and document states, monthly rent. No Spring, no database. */
class RealEstateRulesTest {
    final LocalDate today = LocalDate.of(2026, 12, 2);

    @Test
    void aLeaseIsCurrentEndingOverdueOrEnded() {
        assertThat(RealEstateRules.leaseState(ReLease.Status.ACTIVE, today.plusDays(61), today)).isEqualTo(RealEstateRules.LeaseState.CURRENT);
        assertThat(RealEstateRules.leaseState(ReLease.Status.ACTIVE, today.plusDays(60), today)).isEqualTo(RealEstateRules.LeaseState.ENDING);
        assertThat(RealEstateRules.leaseState(ReLease.Status.ACTIVE, today, today)).isEqualTo(RealEstateRules.LeaseState.ENDING);
        assertThat(RealEstateRules.leaseState(ReLease.Status.ACTIVE, today.minusDays(1), today)).isEqualTo(RealEstateRules.LeaseState.OVERDUE);
        assertThat(RealEstateRules.leaseState(ReLease.Status.ENDED, today.plusYears(1), today)).isEqualTo(RealEstateRules.LeaseState.ENDED);
    }

    @Test
    void aDocumentHasNoExpiryOrIsValidExpiringOrExpired() {
        assertThat(RealEstateRules.expiry(null, today)).isEqualTo(RealEstateRules.ExpiryState.NONE);
        assertThat(RealEstateRules.expiry(today.plusDays(31), today)).isEqualTo(RealEstateRules.ExpiryState.VALID);
        assertThat(RealEstateRules.expiry(today.plusDays(30), today)).isEqualTo(RealEstateRules.ExpiryState.EXPIRING);
        assertThat(RealEstateRules.expiry(today.minusDays(1), today)).isEqualTo(RealEstateRules.ExpiryState.EXPIRED);
    }

    @Test
    void rentAsAMonths() {
        assertThat(RealEstateRules.monthly(new BigDecimal("3000"), ReLease.RentPeriod.MONTHLY)).isEqualByComparingTo("3000.00");
        assertThat(RealEstateRules.monthly(new BigDecimal("9000"), ReLease.RentPeriod.QUARTERLY)).isEqualByComparingTo("3000.00");
        assertThat(RealEstateRules.monthly(new BigDecimal("36000"), ReLease.RentPeriod.YEARLY)).isEqualByComparingTo("3000.00");
        assertThat(RealEstateRules.monthly(new BigDecimal("1000"), ReLease.RentPeriod.YEARLY)).isEqualByComparingTo("83.33");
        assertThat(RealEstateRules.monthly(null, null)).isEqualByComparingTo("0");
    }

    @Test
    void textAndCurrency() {
        assertThat(RealEstateRules.currency(null)).isEqualTo("GHS");
        assertThat(RealEstateRules.currency("usd")).isEqualTo("USD");
        assertThatThrownBy(() -> RealEstateRules.currency("dollars")).isInstanceOf(ApiError.class);
        assertThatThrownBy(() -> RealEstateRules.required(" ", 10, "TENANT_REQUIRED", "Name the tenant.")).isInstanceOf(ApiError.class);
        assertThat(RealEstateRules.text("  Unit A1 ", 10, "X")).isEqualTo("Unit A1");
    }
}
