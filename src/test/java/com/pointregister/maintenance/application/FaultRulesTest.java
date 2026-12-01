package com.pointregister.maintenance.application;

import com.pointregister.exception.ApiError;
import org.junit.jupiter.api.Test;

import java.security.SecureRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FaultRulesTest {

    @Test
    void aTokenIsRandomUrlSafeAndStoredOnlyAsItsHash() {
        SecureRandom random = new SecureRandom();
        String token = FaultRules.newToken(random);
        assertThat(token).hasSize(32).matches("^[A-Za-z0-9_-]+$");
        assertThat(FaultRules.looksLikeToken(token)).isTrue();
        assertThat(FaultRules.newToken(random)).isNotEqualTo(token);
        assertThat(FaultRules.hash(token)).hasSize(64).isEqualTo(FaultRules.hash(token)).isNotEqualTo(token);
        assertThat(FaultRules.looksLikeToken("short")).isFalse();
        assertThat(FaultRules.looksLikeToken("../../etc/passwd/aaaaaaaaaaaaaaaa")).isFalse();
        assertThat(FaultRules.looksLikeToken(null)).isFalse();
    }

    @Test
    void theAddressIsKeptOnlyAsASaltedHash() {
        assertThat(FaultRules.ipHash("s1", "10.0.0.1")).isNotEqualTo(FaultRules.ipHash("s2", "10.0.0.1")).doesNotContain("10.0.0.1");
        assertThat(FaultRules.ipHash("s1", null)).isNull();
    }

    @Test
    void theFormIsChecked() {
        assertThat(FaultRules.description("  Lamp flickers ")).isEqualTo("Lamp flickers");
        assertCode(() -> FaultRules.description(" "), "DESCRIPTION_REQUIRED");
        assertCode(() -> FaultRules.description("x".repeat(2001)), "DESCRIPTION_TOO_LONG");
        assertCode(() -> FaultRules.usable(null), "USABLE_REQUIRED");
        assertThat(FaultRules.reporterName("  ")).isNull();
        assertCode(() -> FaultRules.reporterName("x".repeat(121)), "NAME_TOO_LONG");
        assertThat(FaultRules.reporterPhone("+233 24 123 4567")).isEqualTo("+233 24 123 4567");
        assertThat(FaultRules.reporterPhone(null)).isNull();
        assertCode(() -> FaultRules.reporterPhone("call me"), "PHONE_INVALID");
        assertCode(() -> FaultRules.reporterPhone("123"), "PHONE_INVALID");
        assertThat(FaultRules.reference(2026, 42)).isEqualTo("FR-2026-00042");
    }

    private static void assertCode(Runnable r, String code) {
        assertThatThrownBy(r::run).isInstanceOf(ApiError.class).extracting(e -> ((ApiError) e).getDetails()).isEqualTo(code);
    }
}
