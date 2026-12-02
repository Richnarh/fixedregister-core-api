package com.pointregister.catalogue.application;

import com.pointregister.catalogue.domain.TemplateCategory;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Unit tests of the template copy's ordering: no Spring, no database. */
class SectorServiceTest {

    @Test
    void parentsComeBeforeTheirChildrenWhateverTheStoredOrder() {
        List<TemplateCategory> ordered = SectorService.parentsFirst(List.of(
                category("DESKS", "FURNITURE"), category("LAPTOPS", "COMPUTERS"), category("COMPUTERS", "ICT"),
                category("FURNITURE", null), category("ICT", null)));
        List<String> codes = ordered.stream().map(TemplateCategory::getCode).toList();
        assertThat(codes).containsExactlyInAnyOrder("DESKS", "LAPTOPS", "COMPUTERS", "FURNITURE", "ICT");
        assertThat(codes.indexOf("FURNITURE")).isLessThan(codes.indexOf("DESKS"));
        assertThat(codes.indexOf("ICT")).isLessThan(codes.indexOf("COMPUTERS"));
        assertThat(codes.indexOf("COMPUTERS")).isLessThan(codes.indexOf("LAPTOPS"));
    }

    @Test
    void siblingsKeepTheirOrder() {
        List<TemplateCategory> ordered = SectorService.parentsFirst(List.of(
                category("A", null), category("A1", "A"), category("A2", "A"), category("B", null)));
        assertThat(ordered.stream().map(TemplateCategory::getCode)).containsExactly("A", "A1", "A2", "B");
    }

    @Test
    void aParentOutsideTheListIsTakenAsThereACycleIsATemplateError() {
        // an upgrade copies only the new categories: their parent is one the organisation has (the validator refuses
        // a template whose parent is missing altogether)
        assertThat(SectorService.parentsFirst(List.of(category("A1", "A"), category("A11", "A1"))).stream().map(TemplateCategory::getCode))
                .containsExactly("A1", "A11");
        assertThatThrownBy(() -> SectorService.parentsFirst(List.of(category("A", "B"), category("B", "A"))))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("cycle");
    }

    @Test
    void jsonColumnsAreReturnedAsJson() {
        assertThat(SectorService.json("[\"Wood\", \"Metal\"]").size()).isEqualTo(2);
        assertThat(SectorService.json("{\"min\": 1}").path("min").asInt()).isEqualTo(1);
        assertThat(SectorService.json(null).isNull()).isTrue();
    }

    private static TemplateCategory category(String code, String parent) {
        TemplateCategory c = new TemplateCategory();
        c.setCode(code);
        c.setParentCode(parent);
        c.setName(code);
        return c;
    }
}
