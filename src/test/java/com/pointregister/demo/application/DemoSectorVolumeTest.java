package com.pointregister.demo.application;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.HashSet;
import java.util.Random;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** The demo volume's generators make what the services accept: valid checklists and answers, herds that fit. */
class DemoSectorVolumeTest {

    @Test
    void checklistsAreWellFormed() {
        Set<String> names = new HashSet<>();
        for (DemoSectorVolume.Checklist k : DemoSectorVolume.CHECKLISTS) {
            assertThat(names.add(k.name())).isTrue();
            assertThat(k.kind()).matches("^[A-Z][A-Z_]{1,39}$");
            assertThat(k.subject()).isIn("ASSET", "LOCATION", "FEATURE");
            Set<String> keys = new HashSet<>();
            for (DemoSectorVolume.Item i : k.items()) {
                assertThat(i.key()).matches("^[a-z][a-z0-9_]{0,39}$");
                assertThat(keys.add(i.key())).isTrue();
                if (i.type().equals("CHOICE")) assertThat(i.options()).containsAll(i.fail());
                if (i.type().equals("NUMBER")) assertThat(new BigDecimal(i.min())).isLessThan(new BigDecimal(i.max()));
                if (i.unit() != null) assertThat(i.unit().length()).isLessThanOrEqualTo(20);
            }
        }
        assertThat(DemoSectorVolume.CHECKLISTS.getLast().subject()).isEqualTo("FEATURE");
    }

    @Test
    void answersAreValidAndMostlyPass() {
        Random r = new Random(1);
        int answered = 0;
        int failed = 0;
        for (int n = 0; n < 500; n++) {
            for (DemoSectorVolume.Checklist k : DemoSectorVolume.CHECKLISTS) {
                for (DemoSectorVolume.Item i : k.items()) {
                    String v = DemoSectorVolume.answer(i, r);
                    if (v == null) {
                        assertThat(i.required()).isFalse();
                        continue;
                    }
                    switch (i.type()) {
                        case "CHECK" -> assertThat(v).isIn("true", "false");
                        case "PASS_FAIL" -> assertThat(v).isIn("PASS", "FAIL", "NA");
                        case "CHOICE" -> assertThat(i.options()).contains(v);
                        case "NUMBER" -> assertThat(new BigDecimal(v)).isNotNull();
                        default -> { }
                    }
                    answered++;
                    if (DemoSectorVolume.failed(i, v)) failed++;
                }
            }
        }
        assertThat(failed).isBetween(answered / 50, answered / 5);
    }

    @Test
    void herdsHaveUniqueCodesAndSaneShares() {
        Set<String> codes = new HashSet<>();
        for (DemoSectorVolume.Herd h : DemoSectorVolume.HERDS) {
            assertThat(codes.add(h.code())).isTrue();
            assertThat(h.opening()).isPositive();
            assertThat(h.price()).isPositive();
            assertThat(h.costToSell()).isBetween(0.0, 100.0);
            // what leaves in a month (at most 1.3 times each share) never empties the group
            assertThat(1.3 * (h.deaths() + h.sales() + h.harvest()) + 0.01).isLessThan(1.0);
        }
        assertThat(codes).doesNotContain("FLOCK-A", "FLOCK-B", "GOATS", "POND-2");
    }
}
