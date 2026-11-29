package com.fixedregister.label.application;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class LabelRulesTest {

    @Test
    void theCodeOnALabel() {
        assertThat(LabelRules.printedCode("DESK-00001", "TAG-1")).isEqualTo("DESK-00001");
        assertThat(LabelRules.printedCode(" ", "TAG-1 ")).isEqualTo("TAG-1");
        assertThat(LabelRules.printedCode(null, null)).isNull();
        assertThat(LabelRules.detail("Head office", "Furniture")).isEqualTo("Head office - Furniture");
        assertThat(LabelRules.detail(null, "Furniture")).isEqualTo("Furniture");
        assertThat(LabelRules.detail(" ", null)).isEmpty();
        assertThat(LabelRules.barcodable("DESK-00001/A b~")).isTrue();
        assertThat(LabelRules.barcodable("\u0186DO-1")).isFalse();
        assertThat(LabelRules.barcodable("CAF\u00c9")).isFalse();
        assertThat(LabelRules.barcodable("")).isFalse();
        assertThat(LabelRules.barcodable(null)).isFalse();
    }

    @Test
    void aScanIsACodeOrALabelUrl() {
        assertThat(LabelRules.codeFromScan(" DESK-00001 ")).isEqualTo("DESK-00001");
        assertThat(LabelRules.codeFromScan("https://app.example.com/scan/DESK-00001?o=ORG-ABC123")).isEqualTo("DESK-00001");
        assertThat(LabelRules.codeFromScan("HTTPS://staging.example.com/app/scan/LAB%2F2")).isEqualTo("LAB/2");
        // a URL that is not a label's is no code
        assertThat(LabelRules.codeFromScan("https://evil.example.com/login")).isNull();
        assertThat(LabelRules.codeFromScan("https://bad host/scan/x")).isNull();
        assertThat(LabelRules.codeFromScan("")).isNull();
        assertThat(LabelRules.codeFromScan(null)).isNull();
        assertThat(LabelRules.codeFromScan("X".repeat(61))).isNull();
    }
}
