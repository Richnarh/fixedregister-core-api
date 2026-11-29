package com.fixedregister.asset.application;

import com.fixedregister.asset.application.AssetCodes.Parts;
import com.fixedregister.asset.application.AssetCodes.Scope;
import com.fixedregister.exception.ApiError;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** The form of asset codes, the uniqueness scopes and code patterns. No Spring, no database. */
class AssetCodesTest {
    private static final Parts SCHOOL = new Parts("EDUCATION", "Accra East", "STUDENT_FURNITURE", LocalDate.of(2026, 11, 29));

    @Test
    void codesAreStoredInCapitals() {
        assertThat(AssetCodes.normalise("  sch-dsk-0001 ")).isEqualTo("SCH-DSK-0001");
        assertThat(AssetCodes.normalise("LAB/2026.07_3")).isEqualTo("LAB/2026.07_3");
        assertThat(AssetCodes.valid("7")).isTrue();
        assertThat(AssetCodes.valid("-DESK")).isFalse();
        assertThat(AssetCodes.valid("DESK 1")).isFalse();
        assertThat(AssetCodes.valid("A".repeat(61))).isFalse();
        assertThat(AssetCodes.valid(null)).isFalse();
        assertThat(code(() -> AssetCodes.normalise("DÉSK"))).isEqualTo("ASSET_CODE_INVALID");
    }

    @Test
    void eachScopeHasItsKey() {
        UUID branch = UUID.randomUUID();
        assertThat(AssetCodes.scopeKey(Scope.ORGANISATION, "EDUCATION", branch)).isEqualTo("ORG");
        assertThat(AssetCodes.scopeKey(Scope.SECTOR, "EDUCATION", branch)).isEqualTo("S:EDUCATION");
        assertThat(AssetCodes.scopeKey(Scope.BRANCH, "EDUCATION", branch)).isEqualTo("B:" + branch);
    }

    @Test
    void aPatternRendersCodes() {
        AssetCodes.Template t = AssetCodes.template("{branch}-{CAT}-{YY}{SEQ:4}", SCHOOL);
        assertThat(t.prefix()).isEqualTo("ACCRAEAST-STUDENT_FURNITURE-26");
        assertThat(t.suffix()).isEmpty();
        assertThat(t.render(7)).isEqualTo("ACCRAEAST-STUDENT_FURNITURE-260007");
        // a counter past its width keeps counting
        assertThat(t.render(123456)).isEqualTo("ACCRAEAST-STUDENT_FURNITURE-26123456");
        assertThat(AssetCodes.template(AssetCodes.DEFAULT_PATTERN, SCHOOL).render(1)).isEqualTo("STUDENT_FURNITURE-00001");
        assertThat(AssetCodes.template("{SECTOR}/{YYYY}/{SEQ:3}/A", SCHOOL).render(12)).isEqualTo("EDUCATION/2026/012/A");
        // a token with nothing usable becomes X; values are cut to 20 characters
        assertThat(AssetCodes.template("{BRANCH}-{SEQ:2}", new Parts("S", "--", "C", LocalDate.now())).render(1)).isEqualTo("X-01");
        assertThat(AssetCodes.clean("a".repeat(30))).hasSize(20);
    }

    @Test
    void countersArePerScopeAndPrefix() {
        AssetCodes.Template desks = AssetCodes.template("{CAT}-{SEQ:4}", SCHOOL);
        AssetCodes.Template computers = AssetCodes.template("{CAT}-{SEQ:4}", new Parts("EDUCATION", "B1", "COMPUTERS", LocalDate.now()));
        assertThat(AssetCodes.counterKey("ORG", desks)).isNotEqualTo(AssetCodes.counterKey("ORG", computers));
        assertThat(AssetCodes.counterKey("ORG", desks)).isNotEqualTo(AssetCodes.counterKey("B:x", desks));
        assertThat(AssetCodes.counterKey("ORG", desks)).isEqualTo("ORG|STUDENT_FURNITURE-{4}");
        // the same text with another width is another counter
        assertThat(AssetCodes.counterKey("ORG", AssetCodes.template("{CAT}-{SEQ:5}", SCHOOL))).isNotEqualTo(AssetCodes.counterKey("ORG", desks));
    }

    @Test
    void badPatternsAreRefused() {
        assertThat(AssetCodes.checkPattern(" {cat}-{seq:5} ")).isEqualTo("{CAT}-{SEQ:5}");
        for (String bad : new String[]{"", "{CAT}", "{SEQ:3}-{SEQ:3}", "{SEQ}", "{SEQ:0}", "{SEQ:10}", "{COLOUR}-{SEQ:3}",
                "{CAT:4}-{SEQ:3}", "DESK {SEQ:3}", "-{SEQ:3}", "{CAT-{SEQ:3}", "{CAT}}{SEQ:3}",
                "{SECTOR}-{BRANCH}-{CAT}-{SEQ:9}", "x".repeat(101)}) {
            assertThat(code(() -> AssetCodes.checkPattern(bad))).as(bad).isEqualTo("CODE_PATTERN_INVALID");
        }
        assertThat(AssetCodes.checkPattern("{SECTOR}-{BRANCH}-{SEQ:5}")).isNotNull();
    }

    @Test
    void paddingIsZeroFilled() {
        assertThat(AssetCodes.pad(7, 3)).isEqualTo("007");
        assertThat(AssetCodes.pad(1234, 3)).isEqualTo("1234");
    }

    private static String code(Runnable r) {
        try {
            r.run();
        } catch (ApiError e) {
            return e.getDetails();
        }
        throw new AssertionError("no ApiError");
    }
}
