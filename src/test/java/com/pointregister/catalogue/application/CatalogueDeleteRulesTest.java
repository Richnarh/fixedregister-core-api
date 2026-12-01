package com.pointregister.catalogue.application;

import com.pointregister.exception.ApiError;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** When a category or field may be deleted. No Spring, no database. */
class CatalogueDeleteRulesTest {

    @Test
    void onlyOneNeverUsedIsDeleted() {
        var free = CatalogueDeleteRules.check(false, List.of(), "category");
        assertThat(free.deletable()).isTrue();
        assertThat(free.blockedBy()).isNull();
        CatalogueDeleteRules.requireDeletable(free, "CATEGORY");

        // a use counted at zero is no use
        assertThat(CatalogueDeleteRules.check(false, List.of(new CatalogueUsage.Use("ASSETS", "0 assets", 0)), "category").deletable())
                .isTrue();
    }

    @Test
    void oneInUseIsArchivedWithTheReason() {
        var used = CatalogueDeleteRules.check(false, List.of(
                new CatalogueUsage.Use("ASSETS", CatalogueDeleteRules.count(12, "asset", "assets"), 12),
                new CatalogueUsage.Use("SAVED_VIEWS", CatalogueDeleteRules.count(1, "saved view", "saved views"), 1)), "category");
        assertThat(used.deletable()).isFalse();
        assertThat(used.blockedBy()).isEqualTo(CatalogueDeleteRules.Block.IN_USE);
        assertThat(used.reason()).isEqualTo("Used by 12 assets and 1 saved view.");
        assertThat(used.uses()).hasSize(2);
        assertThat(code(() -> CatalogueDeleteRules.requireDeletable(used, "CATEGORY"))).isEqualTo("CATEGORY_IN_USE");
        assertThat(code(() -> CatalogueDeleteRules.requireDeletable(used, "FIELD"))).isEqualTo("FIELD_IN_USE");
    }

    @Test
    void theTemplatesAreNeverDeleted() {
        var template = CatalogueDeleteRules.check(true, List.of(), "field");
        assertThat(template.deletable()).isFalse();
        assertThat(template.blockedBy()).isEqualTo(CatalogueDeleteRules.Block.TEMPLATE);
        assertThat(code(() -> CatalogueDeleteRules.requireDeletable(template, "FIELD"))).isEqualTo("TEMPLATE_NOT_DELETABLE");
    }

    @Test
    void theNameIsTypedToConfirm() {
        CatalogueDeleteRules.requireName("  laptops ", "Laptops");
        assertThat(code(() -> CatalogueDeleteRules.requireName("Laptop", "Laptops"))).isEqualTo("CONFIRM_NAME_MISMATCH");
        assertThat(code(() -> CatalogueDeleteRules.requireName(null, "Laptops"))).isEqualTo("CONFIRM_NAME_MISMATCH");
        assertThat(code(() -> CatalogueDeleteRules.requireName("  ", "Laptops"))).isEqualTo("CONFIRM_NAME_MISMATCH");
    }

    @Test
    void reasonsReadAsASentence() {
        assertThat(CatalogueDeleteRules.join(List.of("a"))).isEqualTo("a");
        assertThat(CatalogueDeleteRules.join(List.of("a", "b"))).isEqualTo("a and b");
        assertThat(CatalogueDeleteRules.join(List.of("a", "b", "c"))).isEqualTo("a, b and c");
        assertThat(CatalogueDeleteRules.count(1, "asset", "assets")).isEqualTo("1 asset");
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
