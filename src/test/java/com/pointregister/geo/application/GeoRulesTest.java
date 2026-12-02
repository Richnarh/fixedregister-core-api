package com.pointregister.geo.application;

import com.pointregister.exception.ApiError;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

class GeoRulesTest {

    private static JsonNode json(String s) {
        return GeoRules.JSON.readTree(s);
    }

    @Test
    void aSquareParcelHasItsAreaBoxAndCentre() {
        // a 100 m square (0.000899 degrees) near Kumasi (6.69 N), its ring left open: it is closed for it
        GeoRules.Shape s = GeoRules.shape(json("""
                {"type": "Polygon", "coordinates": [[[-1.620000, 6.690000], [-1.619096, 6.690000], [-1.619096, 6.690899], [-1.620000, 6.690899]]]}"""));
        assertThat(s.type()).isEqualTo("Polygon");
        assertThat(s.areaM2().doubleValue()).isCloseTo(10_000, within(150.0));
        assertThat(s.box().minLat()).isEqualByComparingTo("6.690000");
        assertThat(s.box().maxLng()).isEqualByComparingTo("-1.619096");
        assertThat(s.centre().lat().doubleValue()).isCloseTo(6.6904495, within(0.000002));
        assertThat(s.centre().lng().doubleValue()).isCloseTo(-1.619548, within(0.000002));
        assertThat(json(s.geoJson()).path("coordinates").get(0).size()).isEqualTo(5);
    }

    @Test
    void aHoleIsTakenFromTheArea() {
        GeoRules.Shape s = GeoRules.shape(json("""
                {"type": "Polygon", "coordinates": [
                  [[0, 0], [0.002, 0], [0.002, 0.002], [0, 0.002], [0, 0]],
                  [[0.0005, 0.0005], [0.0015, 0.0005], [0.0015, 0.0015], [0.0005, 0.0015], [0.0005, 0.0005]]]}"""));
        double outer = 0.002 * Math.PI / 180 * GeoRules.R;
        double inner = 0.001 * Math.PI / 180 * GeoRules.R;
        assertThat(s.areaM2().doubleValue()).isCloseTo(outer * outer - inner * inner, within(5.0));
    }

    @Test
    void aPointIsItsOwnBoxAndCentre() {
        GeoRules.Shape s = GeoRules.shape(json("{\"type\": \"Point\", \"coordinates\": [-0.186964, 5.603717]}"));
        assertThat(s.areaM2()).isNull();
        assertThat(s.centre().lat()).isEqualByComparingTo("5.603717");
        assertThat(s.box().minLng()).isEqualByComparingTo(s.box().maxLng());
    }

    @Test
    void badShapesAreRefused() {
        assertCode(() -> GeoRules.shape(json("{\"type\": \"LineString\", \"coordinates\": [[0, 0], [1, 1]]}")), "GEOMETRY_INVALID");
        assertCode(() -> GeoRules.shape(json("{\"type\": \"Polygon\", \"coordinates\": [[[0, 0], [1, 1], [0, 0]]]}")), "GEOMETRY_INVALID");
        assertCode(() -> GeoRules.shape(json("{\"type\": \"Point\", \"coordinates\": [200, 5]}")), "GEOMETRY_INVALID");
        assertCode(() -> GeoRules.shape(json("{\"type\": \"Polygon\", \"coordinates\": [[[0, 0], [1, 1], [2, 2], [0, 0]]]}")), "GEOMETRY_INVALID");
        assertCode(() -> GeoRules.shape(null), "GEOMETRY_INVALID");
        // a continent-sized polygon would not fit the area column
        assertCode(() -> GeoRules.shape(json("{\"type\": \"Polygon\", \"coordinates\": [[[-60, -60], [60, -60], [60, 60], [-60, 60], [-60, -60]]]}")),
                "GEOMETRY_INVALID");
    }

    @Test
    void aViewportIsMinLngMinLatMaxLngMaxLat() {
        GeoRules.Box b = GeoRules.box("-3.3,4.7,1.2,11.2");
        assertThat(b.minLat()).isEqualByComparingTo("4.7");
        assertThat(b.maxLng()).isEqualByComparingTo("1.2");
        assertThat(b.contains(new BigDecimal("5.6"), new BigDecimal("-0.18"))).isTrue();
        assertThat(GeoRules.box(" ")).isNull();
        assertCode(() -> GeoRules.box("1,2,3"), "BBOX_INVALID");
        assertCode(() -> GeoRules.box("1.2,11.2,-3.3,4.7"), "BBOX_INVALID");
        assertCode(() -> GeoRules.box("a,b,c,d"), "BBOX_INVALID");
    }

    @Test
    void positionsAndLayersAreChecked() {
        assertThat(GeoRules.point(new BigDecimal("5.6037171"), new BigDecimal("-0.18")).lat()).isEqualByComparingTo("5.603717");
        assertCode(() -> GeoRules.point(new BigDecimal("91"), BigDecimal.ZERO), "POSITION_INVALID");
        assertCode(() -> GeoRules.point(null, BigDecimal.ZERO), "POSITION_INVALID");
        assertCode(() -> GeoRules.accuracy(new BigDecimal("-1")), "POSITION_INVALID");
        assertThat(GeoService.layers("assets, features")).containsExactly("assets", "features");
        assertThat(GeoService.layers(null)).containsExactlyInAnyOrder("branches", "locations", "assets", "features");
        assertCode(() -> GeoService.layers("roads"), "LAYER_INVALID");
    }

    private static void assertCode(Runnable r, String code) {
        assertThatThrownBy(r::run).isInstanceOf(ApiError.class).extracting(e -> ((ApiError) e).getDetails()).isEqualTo(code);
    }
}
