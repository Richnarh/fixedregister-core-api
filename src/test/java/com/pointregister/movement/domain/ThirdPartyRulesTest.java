package com.pointregister.movement.domain;

import com.pointregister.exception.ApiError;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ThirdPartyRulesTest {

    @Test
    void aNameIsRequiredTrimmedAndBounded() {
        assertThat(ThirdPartyRules.name("  Kofi Repairs ")).isEqualTo("Kofi Repairs");
        assertCode(() -> ThirdPartyRules.name("   "), "NAME_REQUIRED");
        assertCode(() -> ThirdPartyRules.name(null), "NAME_REQUIRED");
        assertCode(() -> ThirdPartyRules.name("x".repeat(201)), "NAME_TOO_LONG");
    }

    @Test
    void emailsAreLowerCasedAndChecked() {
        assertThat(ThirdPartyRules.email(" Jobs@Kofi-Repairs.com.gh ")).isEqualTo("jobs@kofi-repairs.com.gh");
        assertThat(ThirdPartyRules.email("")).isNull();
        assertCode(() -> ThirdPartyRules.email("kofi@repairs"), "EMAIL_INVALID");
        assertCode(() -> ThirdPartyRules.email("two@@at.com"), "EMAIL_INVALID");
    }

    @Test
    void phonesAreKeptAsTypedOnceTheyLookLikeOne() {
        assertThat(ThirdPartyRules.phone("+233 (0)30 221 3456")).isEqualTo("+233 (0)30 221 3456");
        assertThat(ThirdPartyRules.phone("024-123-4567")).isEqualTo("024-123-4567");
        assertThat(ThirdPartyRules.phone(" ")).isNull();
        assertCode(() -> ThirdPartyRules.phone("12345"), "PHONE_INVALID");
        assertCode(() -> ThirdPartyRules.phone("call me"), "PHONE_INVALID");
        assertCode(() -> ThirdPartyRules.phone("1234567890123456"), "PHONE_INVALID");
    }

    @Test
    void textIsTrimmedAndBounded() {
        assertThat(ThirdPartyRules.text("  note ", 10, "The notes", "NOTES_TOO_LONG")).isEqualTo("note");
        assertThat(ThirdPartyRules.text("", 10, "The notes", "NOTES_TOO_LONG")).isNull();
        assertCode(() -> ThirdPartyRules.text("x".repeat(11), 10, "The notes", "NOTES_TOO_LONG"), "NOTES_TOO_LONG");
    }

    private static void assertCode(Runnable r, String code) {
        assertThatThrownBy(r::run).isInstanceOf(ApiError.class)
                .extracting(e -> ((ApiError) e).getDetails()).isEqualTo(code);
    }
}
