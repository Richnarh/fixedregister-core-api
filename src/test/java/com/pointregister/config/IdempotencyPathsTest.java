package com.pointregister.config;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class IdempotencyPathsTest {

    @Test
    void createsUnderARecordAreCoveredAndOthersAreNot() {
        String id = "01936f4e-8a2b-7c3d-9e4f-0a1b2c3d4e5f";
        assertThat(IdempotencyFilter.creates("/bookings")).isTrue();
        assertThat(IdempotencyFilter.creates("/biological-groups/" + id + "/movements")).isTrue();
        assertThat(IdempotencyFilter.creates("/biological-groups/" + id + "/valuations")).isTrue();
        assertThat(IdempotencyFilter.creates("/sites/" + id + "/audits")).isTrue();
        assertThat(IdempotencyFilter.creates("/sites/" + id + "/placements")).isTrue();
        assertThat(IdempotencyFilter.creates("/sites/" + id)).isFalse();
        assertThat(IdempotencyFilter.creates("/biological-groups/" + id + "/movements/extra")).isFalse();
        assertThat(IdempotencyFilter.creates("/auth/mfa/verify")).isFalse();
    }
}
