package com.fixedregister.identity.application;

import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;

class PasswordPolicyTest {
    private final PasswordPolicy policy = new PasswordPolicy();

    PasswordPolicyTest() throws IOException {
    }

    @Test
    void commonPasswordsAndTheirVariantsAreRefused() {
        for (String weak : new String[]{"password123", "Password2026!", "P@ssw0rd123", "Football2026!", "1234567890",
                "qwertyuiop", "Welcome@123", "passwordpassword", "aaaaaaaaaaaaaaaaaaaa", "Accra12345", "GodIsGood2025",
                "!!Monkey12345", "trustno1!!!", "1q2w3e4r5t", "BlackStars2026", "1loveyou2026", "Footbal1!2026",
                "Password1Password1", "Welc0me2026"}) {
            assertThat(policy.isCommon(weak)).as(weak).isTrue();
        }
    }

    @Test
    void breachedPasswordsAreRefusedWhateverTheirCase() {
        assertThat(policy.breachedCount()).isGreaterThan(100_000);
        // in the breached list, but caught by neither the exact list nor the word rule
        for (String breached : new String[]{"michaeljordan", "MichaelJordan", "iloveyoubaby", "thunderbird",
                "chocolate1"}) {
            assertThat(policy.isCommon(breached)).as(breached).isTrue();
        }
    }

    @Test
    void passphrasesAndUncommonPasswordsPass() {
        for (String ok : new String[]{"correct horse battery", "Kente-Weaver-1984", "my dog eats jollof", "x7#Lq9!zW2pR",
                "football and rice", "839201746582"}) {
            assertThat(policy.isCommon(ok)).as(ok).isFalse();
        }
    }
}
