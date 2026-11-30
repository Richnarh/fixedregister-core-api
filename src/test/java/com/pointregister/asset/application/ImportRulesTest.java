package com.pointregister.asset.application;

import com.pointregister.asset.domain.Asset;
import com.pointregister.catalogue.domain.FieldType;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Spreadsheet cells into asset values. No Spring, no database. */
class ImportRulesTest {

    @Test
    void cellsAsText() {
        assertThat(ImportRules.text("  Desk ")).isEqualTo("Desk");
        assertThat(ImportRules.text(12.0)).isEqualTo("12");
        assertThat(ImportRules.text(12.5)).isEqualTo("12.5");
        assertThat(ImportRules.text(LocalDate.of(2026, 1, 9))).isEqualTo("2026-01-09");
        assertThat(ImportRules.text(" ")).isNull();
        assertThat(ImportRules.text(null)).isNull();
    }

    @Test
    void numbersDatesAndYesNo() {
        assertThat(ImportRules.number("1,250.50")).isEqualByComparingTo("1250.50");
        assertThat(ImportRules.number(450.0)).isEqualByComparingTo("450");
        assertThatThrownBy(() -> ImportRules.number("twelve")).hasMessageContaining("not a number");
        assertThat(ImportRules.date("2026-09-01")).isEqualTo(LocalDate.of(2026, 9, 1));
        assertThat(ImportRules.date("1/9/2026")).isEqualTo(LocalDate.of(2026, 9, 1));
        assertThat(ImportRules.date(LocalDate.of(2026, 9, 1))).isEqualTo(LocalDate.of(2026, 9, 1));
        assertThatThrownBy(() -> ImportRules.date("31/02/2026")).hasMessageContaining("not a date");
        assertThatThrownBy(() -> ImportRules.date("next week")).hasMessageContaining("not a date");
        assertThat(ImportRules.bool("Yes")).isTrue();
        assertThat(ImportRules.bool(false)).isFalse();
        assertThat(ImportRules.bool("0")).isFalse();
        assertThatThrownBy(() -> ImportRules.bool("maybe")).hasMessageContaining("yes or no");
    }

    @Test
    void choicesReadLikePeopleWriteThem() {
        assertThat(ImportRules.choice(Asset.Status.class, "under repair")).isEqualTo(Asset.Status.UNDER_REPAIR);
        assertThat(ImportRules.choice(Asset.Status.class, "In-Store")).isEqualTo(Asset.Status.IN_STORE);
        assertThat(ImportRules.choice(Asset.Condition.class, null)).isNull();
        assertThatThrownBy(() -> ImportRules.choice(Asset.Condition.class, "shiny")).hasMessageContaining("NEW, GOOD, FAIR, POOR, BROKEN");
    }

    @Test
    void fieldValuesForFieldRules() {
        assertThat(ImportRules.attribute(FieldType.TEXT, 356938035643809.0).asString()).isEqualTo("356938035643809");
        assertThat(ImportRules.attribute(FieldType.INTEGER, "4").asInt()).isEqualTo(4);
        assertThat(ImportRules.attribute(FieldType.DECIMAL, 120.75).decimalValue()).isEqualByComparingTo("120.75");
        assertThat(ImportRules.attribute(FieldType.BOOLEAN, "no").asBoolean()).isFalse();
        assertThat(ImportRules.attribute(FieldType.DATE, "30/06/2027").asString()).isEqualTo("2027-06-30");
        assertThat(ImportRules.attribute(FieldType.SELECT, " Wood ").asString()).isEqualTo("Wood");
        assertThat(ImportRules.attribute(FieldType.MULTI_SELECT, "Teaching; Exams, ").toString()).isEqualTo("[\"Teaching\",\"Exams\"]");
        assertThat(ImportRules.attribute(FieldType.TEXT, null)).isNull();
    }

    @Test
    void columnsAreTheCommonOnesAndTheSectorsFields() {
        assertThat(ImportRules.knownColumn("name", Set.of())).isTrue();
        assertThat(ImportRules.knownColumn("f.serial_number", Set.of("serial_number"))).isTrue();
        assertThat(ImportRules.knownColumn("f.colour", Set.of("serial_number"))).isFalse();
        assertThat(ImportRules.knownColumn("serial_number", Set.of("serial_number"))).isFalse();
        assertThat(ImportRules.knownColumn(null, Set.of())).isFalse();
    }
}
