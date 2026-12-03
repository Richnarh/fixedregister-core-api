package com.pointregister.banking.application;

import com.pointregister.exception.ApiError;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The Banking pack's rules: the IT inventory's flags, licences, wipe numbers. No Spring, no database. */
class BankingRulesTest {
    final LocalDate today = LocalDate.of(2026, 12, 2);

    @Test
    void aLaptopWithCustomerDataAndNoEncryptionIsFlagged() {
        BankingRules.Device laptop = new BankingRules.Device("DESKTOPS_LAPTOPS", "IN_USE", false, null, null, "Customer data", "false",
                today.minusDays(1));
        assertThat(BankingRules.flags(laptop, today, false, false)).containsExactly(BankingRules.Flag.UNENCRYPTED_DATA,
                BankingRules.Flag.SUPPORT_EXPIRED, BankingRules.Flag.NO_CUSTODIAN, BankingRules.Flag.NO_HOSTNAME);
        BankingRules.Device fine = new BankingRules.Device("DESKTOPS_LAPTOPS", "IN_USE", true, "ACC-LT-001", "10.0.0.5", "Customer data", "true",
                today.plusYears(1));
        assertThat(BankingRules.flags(fine, today, false, false)).isEmpty();
        // a printer holds no disk to encrypt; its data held is still asked for
        BankingRules.Device printer = new BankingRules.Device("PRINTERS_SCANNERS", "IN_USE", false, null, "10.0.0.9", null, null, null);
        assertThat(BankingRules.flags(printer, today, true, false)).containsExactly(BankingRules.Flag.NO_CLASSIFICATION, BankingRules.Flag.DUPLICATE_IP);
    }

    @Test
    void duplicatesIgnoreCaseAndSpaces() {
        assertThat(BankingRules.duplicates(List.of("10.0.0.5", " 10.0.0.5", "10.0.0.6", "")))
                .containsExactly("10.0.0.5");
        assertThat(BankingRules.duplicates(List.of("ACC-LT-01", "acc-lt-01"))).containsExactly("acc-lt-01");
    }

    @Test
    void licences() {
        assertThat(BankingRules.licence(null, today)).isEqualTo(BankingRules.LicenceState.NO_EXPIRY);
        assertThat(BankingRules.licence(today.minusDays(1), today)).isEqualTo(BankingRules.LicenceState.EXPIRED);
        assertThat(BankingRules.licence(today.plusDays(60), today)).isEqualTo(BankingRules.LicenceState.EXPIRING);
        assertThat(BankingRules.licence(today.plusDays(61), today)).isEqualTo(BankingRules.LicenceState.VALID);
        assertThat(BankingRules.free(25, 27)).isEqualTo(-2);
        assertThat(BankingRules.free(null, 3)).isNull();
        assertThat(BankingRules.integer("25")).isEqualTo(25);
        assertThat(BankingRules.integer("2.5")).isNull();
    }

    @Test
    void wipeNumbersAndText() {
        assertThat(BankingRules.wipeNumber(2026, 7)).isEqualTo("WIPE-2026-00007");
        assertThatThrownBy(() -> BankingRules.required(" ", 10, "PERFORMED_BY_REQUIRED", "Say who")).isInstanceOf(ApiError.class);
    }
}
