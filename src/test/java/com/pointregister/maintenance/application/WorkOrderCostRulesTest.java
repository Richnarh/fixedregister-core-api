package com.pointregister.maintenance.application;

import com.pointregister.exception.ApiError;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WorkOrderCostRulesTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Test
    void labourIsHoursAtARateOrAFlatAmount() {
        assertThat(WorkOrderCostService.labourAmount(new BigDecimal("2.5"), new BigDecimal("40"), null)).isEqualByComparingTo("100.00");
        assertThat(WorkOrderCostService.labourAmount(null, null, new BigDecimal("75"))).isEqualByComparingTo("75.00");
        assertCode(() -> WorkOrderCostService.labourAmount(new BigDecimal("1"), null, new BigDecimal("5")), "HOURS_OR_AMOUNT");
        assertCode(() -> WorkOrderCostService.labourAmount(null, new BigDecimal("40"), null), "HOURS_OR_AMOUNT");
        assertCode(() -> WorkOrderCostService.labourAmount(new BigDecimal("3"), null, null), "RATE_UNKNOWN");
    }

    @Test
    void aPartFitsCategoriesOrAssetsByTheirIds() {
        UUID c = UUID.randomUUID();
        String stored = PartsService.compatible(JSON.readTree("{\"categoryIds\":[\"" + c + "\",\"" + c + "\"],\"assetIds\":[]}"));
        assertThat(JSON.readTree(stored).get("categoryIds")).hasSize(1);
        assertThat(PartsService.compatible(null)).isEqualTo("{}");
        assertCode(() -> PartsService.compatible(JSON.readTree("{\"models\":[]}")), "COMPATIBLE_INVALID");
        assertCode(() -> PartsService.compatible(JSON.readTree("{\"assetIds\":[\"not-an-id\"]}")), "COMPATIBLE_INVALID");
        assertCode(() -> PartsService.compatible(JSON.readTree("[]")), "COMPATIBLE_INVALID");
    }

    private static void assertCode(Runnable r, String code) {
        assertThatThrownBy(r::run).isInstanceOf(ApiError.class).extracting(e -> ((ApiError) e).getDetails()).isEqualTo(code);
    }
}
