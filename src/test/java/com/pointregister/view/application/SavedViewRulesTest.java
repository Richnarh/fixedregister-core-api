package com.pointregister.view.application;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SavedViewRulesTest {

    @Test
    void names() {
        assertThat(SavedViewRules.name("  Desks   in  East ")).isEqualTo("Desks in East");
        assertThatThrownBy(() -> SavedViewRules.name(" ")).hasFieldOrPropertyWithValue("details", "NAME_REQUIRED");
        assertThatThrownBy(() -> SavedViewRules.name(null)).hasFieldOrPropertyWithValue("details", "NAME_REQUIRED");
        assertThatThrownBy(() -> SavedViewRules.name("x".repeat(81))).hasFieldOrPropertyWithValue("details", "NAME_TOO_LONG");
    }

    @Test
    void columnsAreKnownOrFieldKeys() {
        assertThat(SavedViewRules.columns(List.of("code", "name", "attr:serial_number", "code"))).containsExactly("code", "name", "attr:serial_number");
        assertThat(SavedViewRules.columns(null)).isEmpty();
        assertThatThrownBy(() -> SavedViewRules.columns(List.of("password"))).hasFieldOrPropertyWithValue("details", "COLUMN_UNKNOWN");
        assertThatThrownBy(() -> SavedViewRules.columns(List.of("attr:Bad Key"))).hasFieldOrPropertyWithValue("details", "COLUMN_UNKNOWN");
        List<String> many = new ArrayList<>();
        for (int i = 0; i < 31; i++) many.add("attr:field_" + i);
        assertThatThrownBy(() -> SavedViewRules.columns(many)).hasFieldOrPropertyWithValue("details", "TOO_MANY_COLUMNS");
    }

    @Test
    void versions() {
        SavedViewRules.checkVersion(2, 2L);
        assertThatThrownBy(() -> SavedViewRules.checkVersion(2, null)).hasFieldOrPropertyWithValue("details", "VERSION_REQUIRED");
        assertThatThrownBy(() -> SavedViewRules.checkVersion(2, 1L)).hasFieldOrPropertyWithValue("details", "VERSION_CONFLICT");
    }
}
