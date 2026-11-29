package com.fixedregister.catalogue.application;

import com.fixedregister.catalogue.application.FieldRules.Result;
import com.fixedregister.catalogue.application.FieldRules.SettingsException;
import com.fixedregister.catalogue.application.FieldRules.Spec;
import com.fixedregister.catalogue.domain.FieldType;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The field-type rules (spec: "JSONB validation for every field type"). No Spring, no database. */
class FieldRulesTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    // --- settings ---------------------------------------------------------------------------------------------

    @Test
    void settingsFitTheirType() {
        assertThat(FieldRules.checkSettings(FieldType.TEXT, null, json("{\"maxLength\": 80, \"pattern\": \"^[A-Z]+$\"}"))
                .validation().path("maxLength").asInt()).isEqualTo(80);
        assertThat(FieldRules.checkSettings(FieldType.SELECT, List.of(" Wood ", "Metal"), null).options())
                .containsExactly("Wood", "Metal");
        assertThat(FieldRules.checkSettings(FieldType.DATE, null, json("{\"min\": \"2000-01-01\"}")).validation()
                .path("min").asString()).isEqualTo("2000-01-01");

        assertThatThrownBy(() -> FieldRules.checkSettings(FieldType.SELECT, List.of(), null)).isInstanceOf(SettingsException.class)
                .hasMessageContaining("needs options");
        assertThatThrownBy(() -> FieldRules.checkSettings(FieldType.TEXT, List.of("A"), null)).hasMessageContaining("only SELECT");
        assertThatThrownBy(() -> FieldRules.checkSettings(FieldType.MULTI_SELECT, List.of("A", "a"), null)).hasMessageContaining("twice");
        assertThatThrownBy(() -> FieldRules.checkSettings(FieldType.SELECT, List.of(" "), null)).hasMessageContaining("blank");
        assertThatThrownBy(() -> FieldRules.checkSettings(FieldType.BOOLEAN, null, json("{\"min\": 1}"))).hasMessageContaining("no 'min'");
        assertThatThrownBy(() -> FieldRules.checkSettings(FieldType.TEXT, null, json("{\"maxLength\": 0}"))).hasMessageContaining("maxLength");
        assertThatThrownBy(() -> FieldRules.checkSettings(FieldType.TEXT, null, json("{\"maxLength\": 300}"))).hasMessageContaining("255");
        assertThatThrownBy(() -> FieldRules.checkSettings(FieldType.TEXT, null, json("{\"pattern\": \"([a-z\"}"))).hasMessageContaining("not a valid");
        assertThatThrownBy(() -> FieldRules.checkSettings(FieldType.INTEGER, null, json("{\"min\": 1.5}"))).hasMessageContaining("whole");
        assertThatThrownBy(() -> FieldRules.checkSettings(FieldType.DECIMAL, null, json("{\"min\": 5, \"max\": 1}"))).hasMessageContaining("greater");
        assertThatThrownBy(() -> FieldRules.checkSettings(FieldType.DATE, null, json("{\"min\": \"01/02/2020\"}"))).hasMessageContaining("yyyy-mm-dd");
        assertThatThrownBy(() -> FieldRules.checkSettings(FieldType.DATE, null, json("[]"))).hasMessageContaining("object");
    }

    // --- values -----------------------------------------------------------------------------------------------

    @Test
    void text() {
        Spec serial = spec("serial", FieldType.TEXT, false, null, "{\"maxLength\": 5}");
        assertThat(ok(serial, "\"  AB12 \"").asString()).isEqualTo("AB12");
        assertThat(error(serial, "\"ABCDEF\"")).contains("at most 5");
        assertThat(error(serial, "12")).contains("must be text");
        Spec imei = spec("imei", FieldType.TEXT, false, null, "{\"pattern\": \"^[0-9]{15}$\"}");
        assertThat(ok(imei, "\"356938035643809\"").asString()).isEqualTo("356938035643809");
        assertThat(error(imei, "\"35693803564380X\"")).contains("format");
        assertThat(error(spec("t", FieldType.TEXT, false, null, null), "\"" + "x".repeat(256) + "\"")).contains("255");
        assertThat(ok(spec("t", FieldType.LONG_TEXT, false, null, null), "\"" + "x".repeat(4000) + "\"").asString()).hasSize(4000);
    }

    @Test
    void integerAndDecimal() {
        Spec seats = spec("seats", FieldType.INTEGER, false, null, "{\"min\": 1, \"max\": 10}");
        assertThat(ok(seats, "4").asLong()).isEqualTo(4);
        assertThat(ok(seats, "4.0").asLong()).isEqualTo(4);
        assertThat(error(seats, "4.5")).contains("whole");
        assertThat(error(seats, "0")).contains("at least 1");
        assertThat(error(seats, "11")).contains("at most 10");
        assertThat(error(seats, "\"4\"")).contains("number");
        Spec area = spec("area", FieldType.DECIMAL, false, null, "{\"min\": 0}");
        assertThat(ok(area, "120.75").decimalValue()).isEqualByComparingTo("120.75");
        assertThat(error(area, "-1")).contains("at least 0");
    }

    @Test
    void booleanAndDate() {
        Spec insured = spec("insured", FieldType.BOOLEAN, false, null, null);
        assertThat(ok(insured, "true").asBoolean()).isTrue();
        assertThat(error(insured, "\"yes\"")).contains("true or false");
        Spec warranty = spec("warranty", FieldType.DATE, false, null, "{\"min\": \"2000-01-01\", \"max\": \"2099-12-31\"}");
        assertThat(ok(warranty, "\"2027-06-30\"").asString()).isEqualTo("2027-06-30");
        assertThat(error(warranty, "\"30/06/2027\"")).contains("yyyy-mm-dd");
        assertThat(error(warranty, "\"2027-02-30\"")).contains("yyyy-mm-dd");
        assertThat(error(warranty, "\"1999-12-31\"")).contains("on or after");
        assertThat(error(warranty, "20270630")).contains("yyyy-mm-dd");
    }

    @Test
    void selectAndMultiSelect() {
        Spec material = spec("material", FieldType.SELECT, false, List.of("Wood", "Metal"), null);
        assertThat(ok(material, "\" wood\"").asString()).isEqualTo("Wood");
        assertThat(error(material, "\"Glass\"")).contains("not one of the options");
        assertThat(error(material, "[\"Wood\"]")).contains("one of the options");
        Spec uses = spec("uses", FieldType.MULTI_SELECT, false, List.of("Teaching", "Exams", "Sports"), null);
        assertThat(ok(uses, "[\"teaching\", \"Exams\"]").toString()).isEqualTo("[\"Teaching\",\"Exams\"]");
        assertThat(error(uses, "[\"Exams\", \"exams\"]")).contains("twice");
        assertThat(error(uses, "[\"Exams\", \"Cooking\"]")).contains("not one of the options");
        assertThat(error(uses, "\"Exams\"")).contains("list");
    }

    @Test
    void requiredUnknownAndEmptyValues() {
        List<Spec> fields = List.of(spec("registration_number", FieldType.TEXT, true, null, null),
                spec("seats", FieldType.INTEGER, false, null, null), spec("uses", FieldType.MULTI_SELECT, false, List.of("A"), null));
        Result missing = FieldRules.checkValues(fields, json("{\"registration_number\": \"  \", \"seats\": null, \"uses\": [], \"colour\": \"red\"}"));
        assertThat(missing.errors()).containsOnlyKeys("registration_number", "colour");
        assertThat(missing.errors().get("colour")).contains("not a field");
        assertThat(missing.attributes().isEmpty()).isTrue();

        Result fine = FieldRules.checkValues(fields, json("{\"registration_number\": \"GR 1234-24\"}"));
        assertThat(fine.valid()).isTrue();
        assertThat(fine.attributes().toString()).isEqualTo("{\"registration_number\":\"GR 1234-24\"}");
        assertThat(FieldRules.checkValues(fields, json("[1]")).errors()).containsKey("attributes");
        assertThat(FieldRules.checkValues(List.of(), null).valid()).isTrue();
    }

    @Test
    void optionsAreReadFromTheirColumn() {
        assertThat(FieldRules.options("[\"Wood\", \"Metal\"]")).containsExactly("Wood", "Metal");
        assertThat(FieldRules.options(null)).isEmpty();
    }

    private static Spec spec(String key, FieldType type, boolean required, List<String> options, String validation) {
        return new Spec(key, key, type, required, options, validation == null ? null : json(validation));
    }

    private static JsonNode ok(Spec spec, String value) {
        Result r = FieldRules.checkValues(List.of(spec), json("{\"" + spec.key() + "\": " + value + "}"));
        assertThat(r.errors()).as(value).isEmpty();
        return r.attributes().get(spec.key());
    }

    private static String error(Spec spec, String value) {
        Result r = FieldRules.checkValues(List.of(spec), json("{\"" + spec.key() + "\": " + value + "}"));
        assertThat(r.errors()).as(value).containsKey(spec.key());
        return r.errors().get(spec.key());
    }

    private static JsonNode json(String s) {
        return JSON.readTree(s);
    }
}
