package com.pointregister.demo.application;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class DemoNotificationsTest {

    @Test
    void theDemoTracksExpiriesRenewalsAndDueDatesOnly() {
        assertThat(DemoNotifications.tracks("warranty_expiry")).isTrue();
        assertThat(DemoNotifications.tracks("calibration_due")).isTrue();
        assertThat(DemoNotifications.tracks("insurance_renewal")).isTrue();
        assertThat(DemoNotifications.tracks("licence_ends")).isTrue();
        assertThat(DemoNotifications.tracks("roadworthy")).isTrue();
        assertThat(DemoNotifications.tracks("purchase_date")).isFalse();
        assertThat(DemoNotifications.tracks(null)).isFalse();
    }
}
