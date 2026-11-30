package com.pointregister.location.domain;

import com.pointregister.exception.ApiError;
import com.pointregister.location.domain.Location.Type;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LocationRulesTest {

    @Test
    void digitalAddressesAreStoredInOneForm() {
        assertThat(LocationRules.normaliseDigitalAddress("GA-183-8164")).isEqualTo("GA-183-8164");
        assertThat(LocationRules.normaliseDigitalAddress(" ga 183 8164 ")).isEqualTo("GA-183-8164");
        assertThat(LocationRules.normaliseDigitalAddress("GA1838164")).isEqualTo("GA-183-8164");
        assertThat(LocationRules.normaliseDigitalAddress("AK48390123")).isEqualTo("AK-4839-0123");
        assertThat(LocationRules.normaliseDigitalAddress("ak-4839-0123")).isEqualTo("AK-4839-0123");
        assertThat(LocationRules.normaliseDigitalAddress("")).isNull();
        assertThat(LocationRules.normaliseDigitalAddress(null)).isNull();
        for (String bad : new String[]{"G-183-8164", "GA-18-8164", "GA-183-816", "GA-18345-8164", "Accra Mall", "GA-183-8164X"}) {
            assertThatThrownBy(() -> LocationRules.normaliseDigitalAddress(bad)).as(bad)
                    .isInstanceOf(ApiError.class).hasFieldOrPropertyWithValue("details", "DIGITAL_ADDRESS_INVALID");
        }
    }

    @Test
    void gpsComesInPairsAndInRange() {
        assertThatCode(() -> LocationRules.checkGps(null, null)).doesNotThrowAnyException();
        assertThatCode(() -> LocationRules.checkGps(new BigDecimal("5.603717"), new BigDecimal("-0.186964"))).doesNotThrowAnyException();
        assertThatCode(() -> LocationRules.checkGps(new BigDecimal("-90"), new BigDecimal("180"))).doesNotThrowAnyException();
        assertThatThrownBy(() -> LocationRules.checkGps(new BigDecimal("5.6"), null)).hasFieldOrPropertyWithValue("details", "GPS_INVALID");
        assertThatThrownBy(() -> LocationRules.checkGps(null, new BigDecimal("5.6"))).hasFieldOrPropertyWithValue("details", "GPS_INVALID");
        assertThatThrownBy(() -> LocationRules.checkGps(new BigDecimal("90.1"), BigDecimal.ZERO)).hasFieldOrPropertyWithValue("details", "GPS_INVALID");
        assertThatThrownBy(() -> LocationRules.checkGps(BigDecimal.ZERO, new BigDecimal("-180.5"))).hasFieldOrPropertyWithValue("details", "GPS_INVALID");
    }

    @Test
    void aLocationHoldsOnlyLaterTypes() {
        // site > building > floor > room, levels may be skipped
        assertThatCode(() -> LocationRules.checkPlacement(null, Type.ROOM, List.of())).doesNotThrowAnyException();
        assertThatCode(() -> LocationRules.checkPlacement(Type.SITE, Type.BUILDING, List.of(Type.FLOOR, Type.ROOM))).doesNotThrowAnyException();
        assertThatCode(() -> LocationRules.checkPlacement(Type.SITE, Type.ROOM, List.of())).doesNotThrowAnyException();

        assertThatThrownBy(() -> LocationRules.checkPlacement(Type.FLOOR, Type.BUILDING, List.of()))
                .hasFieldOrPropertyWithValue("details", "LOCATION_TYPE_ORDER").hasMessageContaining("floor cannot hold a building");
        assertThatThrownBy(() -> LocationRules.checkPlacement(Type.ROOM, Type.ROOM, List.of()))
                .hasFieldOrPropertyWithValue("details", "LOCATION_TYPE_ORDER");
        // a building with floors inside cannot become a floor
        assertThatThrownBy(() -> LocationRules.checkPlacement(Type.SITE, Type.FLOOR, List.of(Type.FLOOR)))
                .hasFieldOrPropertyWithValue("details", "LOCATION_TYPE_ORDER").hasMessageContaining("this location does");
    }

    @Test
    void theTypeOrderKeepsTreesFourDeep() {
        // each level holds only later types, so the longest chain is site, building, floor, room
        int longest = 0;
        for (Type t : Type.values()) {
            int depth = 1;
            Type current = t;
            for (Type next : Type.values()) {
                if (current.mayHold(next)) {
                    depth++;
                    current = next;
                }
            }
            longest = Math.max(longest, depth);
        }
        assertThat(longest).isEqualTo(Location.MAX_DEPTH);
    }

    @Test
    void subtrees() {
        assertThat(LocationRules.isInSubtree("l1.l4", "l1")).isTrue();
        assertThat(LocationRules.isInSubtree("l1", "l1")).isTrue();
        assertThat(LocationRules.isInSubtree("l12", "l1")).isFalse();
        assertThat(LocationRules.isInSubtree("l1", "l1.l4")).isFalse();
    }
}
