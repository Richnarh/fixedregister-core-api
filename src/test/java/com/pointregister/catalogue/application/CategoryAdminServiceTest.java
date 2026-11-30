package com.pointregister.catalogue.application;

import com.pointregister.exception.ApiError;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Codes and keys made from names, and the version check. No Spring, no database. */
class CategoryAdminServiceTest {

    @Test
    void aCodeIsMadeFromTheName() {
        assertThat(CategoryAdminService.codeFrom("Science lab – glassware")).isEqualTo("SCIENCE_LAB_GLASSWARE");
        assertThat(CategoryAdminService.codeFrom("Équipement scolaire")).isEqualTo("EQUIPEMENT_SCOLAIRE");
        assertThat(CategoryAdminService.codeFrom("  3D printers ")).isEqualTo("X_3D_PRINTERS");
        assertThat(CategoryAdminService.codeFrom("!!!")).isEqualTo("X_");
        assertThat(CategoryAdminService.codeFrom("A")).isEqualTo("A_1");
        assertThat(CategoryAdminService.codeFrom("x".repeat(60))).hasSize(40);
        for (String name : new String[]{"Science lab – glassware", "  3D printers ", "!!!", "A", "x".repeat(60), "Desks & chairs"}) {
            String code = CategoryAdminService.codeFrom(name);
            assertThat(code).as(name).matches(CategoryAdminService.CODE);
        }
        // a key is the same in small letters, and fits the key rule
        assertThat(CategoryAdminService.codeFrom("Serial no.").toLowerCase()).isEqualTo("serial_no").matches(CategoryAdminService.KEY);
    }

    @Test
    void aTakenCodeGetsANumber() {
        Set<String> taken = Set.of("DESKS", "DESKS_2");
        assertThat(CategoryAdminService.unique("DESKS", taken::contains, 40)).isEqualTo("DESKS_3");
        assertThat(CategoryAdminService.unique("CHAIRS", taken::contains, 40)).isEqualTo("CHAIRS");
        String long40 = "A".repeat(40);
        assertThat(CategoryAdminService.unique(long40, Set.of(long40)::contains, 40)).isEqualTo("A".repeat(38) + "_2").hasSize(40);
    }

    @Test
    void writesSendTheVersionTheyRead() {
        CategoryAdminService.checkVersion(3, 3L);
        assertThatThrownBy(() -> CategoryAdminService.checkVersion(3, 2L)).isInstanceOf(ApiError.class)
                .hasMessageContaining("changed by someone else");
        assertThatThrownBy(() -> CategoryAdminService.checkVersion(3, null)).isInstanceOf(ApiError.class)
                .hasMessageContaining("version");
    }

    @Test
    void removedOptionsAreThoseNoLongerListed() {
        assertThat(CategoryAdminService.removedOptions(java.util.List.of("Oak", "Pine", "Steel"), java.util.List.of("Pine", "Glass")))
                .containsExactly("Oak", "Steel");
        assertThat(CategoryAdminService.removedOptions(java.util.List.of("Oak"), java.util.List.of("Oak"))).isEmpty();
        assertThat(CategoryAdminService.removedOptions(null, java.util.List.of("Oak"))).isEmpty();
    }
}
