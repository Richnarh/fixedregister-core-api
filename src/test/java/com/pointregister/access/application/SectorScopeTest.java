package com.pointregister.access.application;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** Which sectors a membership reaches, and how requested sector codes are stored. No Spring, no database. */
class SectorScopeTest {

    @Test
    void allReachesEverySectorAndSelectedOnlyItsOwn() {
        assertThat(SectorScope.everything().reaches("EDUCATION")).isTrue();
        assertThat(SectorScope.everything().reaches(null)).isTrue();
        SectorScope school = new SectorScope(false, Set.of("EDUCATION"));
        assertThat(school.reaches("EDUCATION")).isTrue();
        assertThat(school.reaches("GENERAL_BUSINESS")).isFalse();
        assertThat(school.reaches(null)).isFalse();
        assertThat(new SectorScope(false, null).reaches("EDUCATION")).isFalse();
        assertThat(school.filter(List.of("GENERAL_BUSINESS", "EDUCATION"))).containsExactly("EDUCATION");
        assertThat(SectorScope.everything().filter(List.of("B", "A"))).containsExactly("A", "B");
    }

    @Test
    void sectorCodesAreTrimmedInCapitalsOnceEach() {
        assertThat(MembershipRules.sectorCodes(Arrays.asList(" education", "EDUCATION", null, " ", "general_business")))
                .containsExactly("EDUCATION", "GENERAL_BUSINESS");
        assertThat(MembershipRules.sectorCodes(null)).isEmpty();
    }
}
