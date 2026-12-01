package com.pointregister.finance.application;

import com.pointregister.finance.domain.AssetBook;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;

/** The opening balance file's checks, and the workbook written and read back. No Spring, no database. */
class OpeningBalanceRulesTest {
    private static final UUID DESK = UUID.randomUUID();
    private static final UUID BUS = UUID.randomUUID();
    private static final YearMonth CUT = YearMonth.of(2025, 12);

    private static OpeningBalanceRules.Known find(String code) {
        return switch (code.toLowerCase(Locale.ROOT)) {
            case "desk-1" -> new OpeningBalanceRules.Known(DESK, false);
            case "bus-1" -> new OpeningBalanceRules.Known(BUS, true);
            default -> null;
        };
    }

    private static OpeningSheet.Row asset(int n, Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return new OpeningSheet.Row(OpeningSheet.ASSETS, n, m);
    }

    private static OpeningSheet.Row pool(int n, Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return new OpeningSheet.Row(OpeningSheet.POOLS, n, m);
    }

    @Test
    void aGoodFileIsReadyToImport() {
        var parsed = new OpeningSheet.Parsed(List.of(asset(3, "asset_code", "DESK-1", "cost", 6000.0, "in_service_date",
                        LocalDate.parse("2023-03-10"), "method", "straight_line", "life_months", 36.0, "accumulated", 5500.0, "last_period", "2025-11")),
                List.of(pool(3, "gra_class", "class_1", "year", 2026.0, "wdv", 12500.5)), List.of());
        var r = OpeningBalanceRules.check(parsed, CUT, OpeningBalanceRulesTest::find);
        assertThat(r.valid()).isTrue();
        assertThat(r.assets()).hasSize(1);
        var o = r.assets().getFirst().opening();
        assertThat(o.method()).isEqualTo(AssetBook.Method.STRAIGHT_LINE);
        assertThat(o.lastPeriod()).isEqualTo(YearMonth.of(2025, 11));
        assertThat(r.totalCost()).isEqualByComparingTo("6000");
        assertThat(r.totalAccumulated()).isEqualByComparingTo("5500");
        assertThat(r.pools().getFirst().wdv()).isEqualByComparingTo("12500.50");
        // no last month given: the cut-over
        var noLast = OpeningBalanceRules.check(new OpeningSheet.Parsed(List.of(asset(3, "asset_code", "desk-1", "cost", 6000.0,
                "in_service_date", "2023-03-10", "accumulated", 0.0)), List.of(), List.of()), CUT, OpeningBalanceRulesTest::find);
        assertThat(noLast.assets().getFirst().opening().lastPeriod()).isEqualTo(CUT);
    }

    @Test
    void theChecksOfTheSpec() {
        var parsed = new OpeningSheet.Parsed(List.of(
                // accumulated above cost less residual: a negative net book value
                asset(3, "asset_code", "DESK-1", "cost", 6000.0, "in_service_date", "2023-03-10", "residual", 600.0, "accumulated", 5500.0),
                // unknown, and already depreciated on the platform
                asset(4, "asset_code", "NOPE", "cost", 10.0, "in_service_date", "2023-01-01", "accumulated", 0.0),
                asset(5, "asset_code", "BUS-1", "cost", 10.0, "in_service_date", "2023-01-01", "accumulated", 0.0),
                // after the cut-over, and straight line without a life
                asset(6, "asset_code", "DESK-1", "cost", 10.0, "in_service_date", "2023-01-01", "accumulated", 0.0, "last_period", "2026-02",
                        "method", "STRAIGHT_LINE")),
                List.of(pool(3, "gra_class", "MINING", "year", 2026.0, "wdv", 5.0), pool(4, "gra_class", "CLASS_9", "year", 2026.0, "wdv", 5.0)),
                List.of());
        var r = OpeningBalanceRules.check(parsed, CUT, OpeningBalanceRulesTest::find);
        assertThat(r.valid()).isFalse();
        List<String> where = r.problems().stream().map(p -> p.sheet() + ":" + p.row() + ":" + p.column()).toList();
        assertThat(where).contains("Assets:3:accumulated", "Assets:4:asset_code", "Assets:5:asset_code", "Assets:6:asset_code",
                "Assets:6:last_period", "Assets:6:life_months", "Pools:3:operation", "Pools:4:gra_class");
        assertThat(r.assets()).isEmpty();
    }

    @Test
    void totalsAgainstTheTrialBalance() {
        assertThat(OpeningBalanceRules.matches(new BigDecimal("100.00"), new BigDecimal("100"))).isTrue();
        assertThat(OpeningBalanceRules.matches(new BigDecimal("100.00"), new BigDecimal("100.01"))).isFalse();
        assertThat(OpeningBalanceRules.matches(new BigDecimal("100.00"), null)).isTrue();
    }

    @Test
    void theTemplateReadsBack() {
        byte[] xlsx = OpeningSheet.template();
        var parsed = OpeningSheet.read(xlsx);
        assertThat(parsed.fileErrors()).isEmpty();
        assertThat(parsed.assets()).isEmpty();
        assertThat(parsed.pools()).isEmpty();
        assertThat(OpeningSheet.read(new byte[]{1, 2, 3}).fileErrors()).isNotEmpty();
    }
}
