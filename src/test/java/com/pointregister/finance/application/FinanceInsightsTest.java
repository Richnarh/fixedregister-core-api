package com.pointregister.finance.application;

import com.pointregister.exception.ApiError;
import com.pointregister.finance.domain.AssetBook;
import com.pointregister.finance.domain.FinanceSettings;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FinanceInsightsTest {

    @Test
    void theLaptopDepreciates16667AMonthFromMarchToTheEndOfItsLife() {
        // GH₵6,000, in service on 10 March, 3 years, no residual value, mid-month convention
        DepreciationRules.State laptop = new DepreciationRules.State(AssetBook.Method.STRAIGHT_LINE, new BigDecimal("6000.00"), BigDecimal.ZERO, 36,
                null, null, BigDecimal.ZERO, new BigDecimal("6000.00"), 0, LocalDate.of(2026, 3, 10), null);
        List<FinanceInsights.ScheduleLine> lines = FinanceInsights.project(laptop, BigDecimal.ZERO, BigDecimal.ZERO, FinanceSettings.Convention.MID_MONTH);
        assertThat(lines).hasSize(36);
        assertThat(lines.getFirst().month()).isEqualTo(YearMonth.of(2026, 3));
        assertThat(lines.getFirst().charge()).isEqualByComparingTo("166.67");
        assertThat(lines.getLast().month()).isEqualTo(YearMonth.of(2029, 2));
        assertThat(lines.getLast().nbv()).isEqualByComparingTo("0");
        assertThat(lines.getLast().accumulated()).isEqualByComparingTo("6000.00");
        assertThat(lines.stream().map(FinanceInsights.ScheduleLine::charge).reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo("6000.00");
    }

    @Test
    void aScheduleContinuesFromTheLastMonthCharged() {
        DepreciationRules.State half = new DepreciationRules.State(AssetBook.Method.STRAIGHT_LINE, new BigDecimal("1200.00"), BigDecimal.ZERO, 12,
                null, null, BigDecimal.ZERO, new BigDecimal("600.00"), 6, LocalDate.of(2026, 1, 1), YearMonth.of(2026, 6));
        List<FinanceInsights.ScheduleLine> lines = FinanceInsights.project(half, new BigDecimal("600.00"), BigDecimal.ZERO,
                FinanceSettings.Convention.FULL_MONTH);
        assertThat(lines).hasSize(6);
        assertThat(lines.getFirst().month()).isEqualTo(YearMonth.of(2026, 7));
        assertThat(lines.getLast().nbv()).isEqualByComparingTo("0");
        // nothing in service, or nothing to charge: no lines
        DepreciationRules.State land = new DepreciationRules.State(AssetBook.Method.NONE, new BigDecimal("90000"), BigDecimal.ZERO, null, null, null,
                BigDecimal.ZERO, new BigDecimal("90000"), 0, LocalDate.of(2020, 1, 1), null);
        assertThat(FinanceInsights.project(land, BigDecimal.ZERO, BigDecimal.ZERO, FinanceSettings.Convention.MID_MONTH)).isEmpty();
    }

    @Test
    void theFinancialYearStartsInItsMonth() {
        assertThat(FinanceInsights.yearStart(LocalDate.of(2026, 12, 1), 1)).isEqualTo(LocalDate.of(2026, 1, 1));
        assertThat(FinanceInsights.yearStart(LocalDate.of(2026, 3, 31), 7)).isEqualTo(LocalDate.of(2025, 7, 1));
        assertThat(FinanceInsights.yearStart(LocalDate.of(2026, 7, 1), 7)).isEqualTo(LocalDate.of(2026, 7, 1));
    }

    @Test
    void theScheduleTiesOpeningAndMovementsToClosing() {
        FinanceReports.Move bus = new FinanceReports.Move();
        bus.opening = new BigDecimal("40000");
        bus.depreciation = new BigDecimal("1800");
        bus.disposals = new BigDecimal("38200");
        FinanceReports.Move school = new FinanceReports.Move();
        school.opening = new BigDecimal("500000");
        school.revaluation = new BigDecimal("150000");
        school.depreciation = new BigDecimal("10000");
        school.closing = new BigDecimal("640000");
        assertThat(bus.difference()).isEqualByComparingTo("0");
        assertThat(school.difference()).isEqualByComparingTo("0");
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        Map<String, FinanceReports.Move> groups = FinanceReports.grouped(Map.of(a, bus, b, school), id -> id.equals(a) ? "Vehicles" : "Buildings");
        assertThat(groups.keySet()).containsExactly("Buildings", "Vehicles");
        school.closing = new BigDecimal("639000");
        assertThat(school.difference()).isEqualByComparingTo("-1000");
    }

    @Test
    void aReportPeriodDefaultsToTheFinancialYearSoFar() {
        LocalDate today = LocalDate.of(2026, 12, 1);
        FinanceReports.Period p = FinanceReports.period(null, null, today, 1);
        assertThat(p.from()).isEqualTo(LocalDate.of(2026, 1, 1));
        assertThat(p.to()).isEqualTo(today);
        assertThatThrownBy(() -> FinanceReports.period(today, today.minusDays(1), today, 1)).isInstanceOf(ApiError.class)
                .extracting(e -> ((ApiError) e).getDetails()).isEqualTo("PERIOD_INVALID");
        assertThatThrownBy(() -> FinanceReports.type("cash-flow")).isInstanceOf(ApiError.class)
                .extracting(e -> ((ApiError) e).getDetails()).isEqualTo("REPORT_NOT_FOUND");
        assertThat(FinanceReports.type("nbv-register")).isEqualTo(FinanceReports.Type.NBV_REGISTER);
    }
}
