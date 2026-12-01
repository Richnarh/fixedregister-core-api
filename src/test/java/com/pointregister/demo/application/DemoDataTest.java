package com.pointregister.demo.application;

import com.pointregister.finance.application.OpeningSheet;
import com.pointregister.finance.domain.AssetBook;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** The demo data's pure parts: the opening balance workbook it fills reads back, and its kinds of assets. No Spring, no database. */
class DemoDataTest {

    @Test
    void theOpeningBalanceWorkbookReadsBackAsTheImportReadsIt() {
        Map<String, Object> asset = new LinkedHashMap<>();
        asset.put("asset_code", "RG-000123");
        asset.put("cost", new BigDecimal("7800.00"));
        asset.put("in_service_date", LocalDate.of(2022, 3, 14));
        asset.put("method", "STRAIGHT_LINE");
        asset.put("life_months", 48);
        asset.put("residual", new BigDecimal("390.00"));
        asset.put("accumulated", new BigDecimal("6020.50"));
        asset.put("last_period", "2026-08");
        Map<String, Object> pool = new LinkedHashMap<>();
        pool.put("gra_class", "CLASS_1");
        pool.put("year", 2026);
        pool.put("wdv", new BigDecimal("84250.00"));

        var parsed = OpeningSheet.read(DemoFinance.fill(OpeningSheet.template(), List.of(asset), List.of(pool)));

        assertThat(parsed.fileErrors()).isEmpty();
        assertThat(parsed.assets()).hasSize(1);
        assertThat(parsed.pools()).hasSize(1);
        var row = parsed.assets().getFirst();
        assertThat(row.number()).isEqualTo(3);
        assertThat(row.values().get("asset_code")).isEqualTo("RG-000123");
        assertThat(String.valueOf(row.values().get("last_period"))).isEqualTo("2026-08");
        assertThat(((Number) row.values().get("accumulated")).doubleValue()).isEqualTo(6020.50);
    }

    @Test
    void kindsOfAssetsHaveTheirCostsLivesAndTaxClasses() {
        DemoVolume.Profile vehicle = DemoVolume.profile("VEHICLES");
        assertThat(vehicle.low()).isGreaterThanOrEqualTo(100_000);
        assertThat(vehicle.life()).isEqualTo(96);
        assertThat(DemoVolume.profile("STUDENT_FURNITURE").high()).isLessThan(10_000);
        assertThat(DemoVolume.profile("SOMETHING_ELSE").models()).isNotEmpty();
        assertThat(DemoFinance.graClass("COMPUTERS")).isEqualTo(AssetBook.GraClass.CLASS_1);
        assertThat(DemoFinance.graClass("VEHICLES")).isEqualTo(AssetBook.GraClass.CLASS_2);
        assertThat(DemoFinance.graClass("LIBRARY_FURNITURE")).isEqualTo(AssetBook.GraClass.CLASS_3);
    }

    @Test
    void namesAndPicturesAreMadeWithoutADatabase() {
        assertThat(DemoVolume.fullName(12345)).contains(" ");
        assertThat(DemoVolume.fullName(-7)).contains(" ");
        byte[] png = DemoContext.png("A caption much longer than thirty characters", "Ridgeview Group (Demo)");
        assertThat(png).startsWith((byte) 0x89, (byte) 'P', (byte) 'N', (byte) 'G');
    }
}
