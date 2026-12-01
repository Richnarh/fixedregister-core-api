package com.pointregister.finance.application;

import com.pointregister.exception.ApiError;
import com.pointregister.finance.domain.AssetBook.Method;
import com.pointregister.finance.domain.FinanceSettings.Convention;
import com.pointregister.finance.domain.GraClassRate;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;

import static org.assertj.core.api.Assertions.assertThat;

/** Worked examples of the depreciation engine and the finance rules, checked by hand. No Spring, no database. */
class DepreciationRulesTest {
    private static final BigDecimal SIX_K = new BigDecimal("6000.00");

    private static DepreciationRules.State laptop(LocalDate inService) {
        return new DepreciationRules.State(Method.STRAIGHT_LINE, SIX_K, BigDecimal.ZERO, 36, null, null, BigDecimal.ZERO, SIX_K, 0,
                inService, null);
    }

    @Test
    void theLaptopOfTheSpec() {
        // GH₵6,000 in service on 10 March, 3 years, no residual: 166.67 a month from March (mid-month)
        var c = DepreciationRules.chargeTo(laptop(LocalDate.parse("2026-03-10")), YearMonth.of(2026, 3), Convention.MID_MONTH, null, null);
        assertThat(c.amount()).isEqualByComparingTo("166.67");
        assertThat(c.months()).isEqualTo(1);
        assertThat(c.chargedTo()).isEqualTo(YearMonth.of(2026, 3));
        assertThat(c.nbvAfter()).isEqualByComparingTo("5833.33");
    }

    @Test
    void midMonthAndFullMonth() {
        // in service on the 16th: from the next month under mid-month, from that month under full month
        var mid = DepreciationRules.chargeTo(laptop(LocalDate.parse("2026-03-16")), YearMonth.of(2026, 3), Convention.MID_MONTH, null, null);
        assertThat(mid.none()).isTrue();
        var full = DepreciationRules.chargeTo(laptop(LocalDate.parse("2026-03-16")), YearMonth.of(2026, 3), Convention.FULL_MONTH, null, null);
        assertThat(full.amount()).isEqualByComparingTo("166.67");
        assertThat(DepreciationRules.firstMonth(LocalDate.parse("2026-03-15"), Convention.MID_MONTH)).isEqualTo(YearMonth.of(2026, 3));
    }

    @Test
    void dailyProRata() {
        // in service on 16 April (30 days): 15 days of 166.67
        var c = DepreciationRules.chargeTo(laptop(LocalDate.parse("2026-04-16")), YearMonth.of(2026, 4), Convention.DAILY, null, null);
        assertThat(c.amount()).isEqualByComparingTo("83.34");
    }

    @Test
    void aBackdatedAssetIsCaughtUpInOneLine() {
        // March closed without it: April's run charges March and April together
        var c = DepreciationRules.chargeTo(laptop(LocalDate.parse("2026-03-10")), YearMonth.of(2026, 4), Convention.MID_MONTH, null, null);
        assertThat(c.months()).isEqualTo(2);
        assertThat(c.amount()).isEqualByComparingTo("333.34");
    }

    @Test
    void theLastMonthEndsExactlyAtTheResidual() {
        var s = laptop(LocalDate.parse("2026-01-05"));
        var c = DepreciationRules.chargeTo(s, YearMonth.of(2029, 6), Convention.MID_MONTH, null, null);
        assertThat(c.months()).isEqualTo(36);
        assertThat(c.amount()).isEqualByComparingTo("6000.00");
        assertThat(c.nbvAfter()).isEqualByComparingTo("0");
        assertThat(c.finalCharge()).isTrue();
        assertThat(c.chargedTo()).isEqualTo(YearMonth.of(2028, 12));
        // nothing more after the end of its life
        var after = DepreciationRules.chargeTo(new DepreciationRules.State(Method.STRAIGHT_LINE, SIX_K, BigDecimal.ZERO, 36, null, null,
                BigDecimal.ZERO, c.nbvAfter(), 36, s.inService(), c.chargedTo()), YearMonth.of(2029, 1), Convention.MID_MONTH, null, null);
        assertThat(after.none()).isTrue();
    }

    @Test
    void reducingBalanceAndResidual() {
        // 25% a year on GH₵12,000: 250 the first month, 244.79 the next (on 11,750)
        var s = new DepreciationRules.State(Method.REDUCING_BALANCE, new BigDecimal("12000"), new BigDecimal("1000"), null,
                new BigDecimal("25"), null, BigDecimal.ZERO, new BigDecimal("12000"), 0, LocalDate.parse("2026-01-01"), null);
        var c = DepreciationRules.chargeTo(s, YearMonth.of(2026, 2), Convention.MID_MONTH, null, null);
        assertThat(c.amount()).isEqualByComparingTo("494.79");
        // never below the residual
        var low = new DepreciationRules.State(Method.REDUCING_BALANCE, new BigDecimal("12000"), new BigDecimal("1000"), null,
                new BigDecimal("25"), null, BigDecimal.ZERO, new BigDecimal("1010"), 80, LocalDate.parse("2020-01-01"), YearMonth.of(2026, 1));
        var end = DepreciationRules.chargeTo(low, YearMonth.of(2026, 3), Convention.MID_MONTH, null, null);
        assertThat(end.nbvAfter()).isEqualByComparingTo("1000");
        assertThat(end.finalCharge()).isTrue();
    }

    @Test
    void unitsOfProduction() {
        // GH₵100,000, 10,000 hours: 250 hours used this month is 2,500
        var s = new DepreciationRules.State(Method.UNITS_OF_PRODUCTION, new BigDecimal("100000"), BigDecimal.ZERO, null, null,
                new BigDecimal("10000"), BigDecimal.ZERO, new BigDecimal("100000"), 0, LocalDate.parse("2026-01-01"), null);
        var c = DepreciationRules.chargeTo(s, YearMonth.of(2026, 1), Convention.MID_MONTH, m -> new BigDecimal("250"), null);
        assertThat(c.amount()).isEqualByComparingTo("2500.00");
        assertThat(c.unitsUsedAfter()).isEqualByComparingTo("250");
        // no reading: no charge, but the month is taken
        var idle = DepreciationRules.chargeTo(s, YearMonth.of(2026, 1), Convention.MID_MONTH, m -> null, null);
        assertThat(idle.amount()).isEqualByComparingTo("0");
    }

    @Test
    void landIsNeverDepreciated() {
        var s = new DepreciationRules.State(Method.NONE, new BigDecimal("500000"), BigDecimal.ZERO, null, null, null, BigDecimal.ZERO,
                new BigDecimal("500000"), 0, LocalDate.parse("2020-01-01"), null);
        assertThat(DepreciationRules.chargeTo(s, YearMonth.of(2026, 1), Convention.MID_MONTH, null, null).none()).isTrue();
    }

    @Test
    void theMonthOfDisposalMirrorsTheConvention() {
        var s = laptop(LocalDate.parse("2026-01-05"));
        // sold on 10 March: January and February only (mid-month); sold on 20 March: March too
        assertThat(DepreciationRules.chargeTo(s, YearMonth.of(2026, 6), Convention.MID_MONTH, null, LocalDate.parse("2026-03-10")).months())
                .isEqualTo(2);
        assertThat(DepreciationRules.chargeTo(s, YearMonth.of(2026, 6), Convention.MID_MONTH, null, LocalDate.parse("2026-03-20")).months())
                .isEqualTo(3);
        assertThat(DepreciationRules.chargeTo(s, YearMonth.of(2026, 6), Convention.FULL_MONTH, null, LocalDate.parse("2026-03-20")).months())
                .isEqualTo(2);
    }

    @Test
    void financialYear() {
        assertThat(DepreciationRules.financialYear(YearMonth.of(2026, 7), 7)).isEqualTo(2026);
        assertThat(DepreciationRules.financialYear(YearMonth.of(2026, 6), 7)).isEqualTo(2025);
        assertThat(DepreciationRules.residual(new BigDecimal("6000"), new BigDecimal("10"))).isEqualByComparingTo("600");
    }

    @Test
    void graPools() {
        // Class 1 at 40%: 10,000 opening + 6,000 laptop = 16,000; allowance 6,400; closing 9,600
        var p = FinanceRules.poolYear(GraClassRate.Method.REDUCING_BALANCE, new BigDecimal("40"), new BigDecimal("10000"),
                new BigDecimal("6000"), BigDecimal.ZERO, null);
        assertThat(p.allowance()).isEqualByComparingTo("6400");
        assertThat(p.closing()).isEqualByComparingTo("9600");
        // a bus sold for 45,000 out of a 30,000 pool: a balancing charge of 15,000, nothing to allow
        var bus = FinanceRules.poolYear(GraClassRate.Method.REDUCING_BALANCE, new BigDecimal("30"), new BigDecimal("30000"),
                BigDecimal.ZERO, new BigDecimal("45000"), null);
        assertThat(bus.balancingCharge()).isEqualByComparingTo("15000");
        assertThat(bus.allowance()).isEqualByComparingTo("0");
        assertThat(bus.closing()).isEqualByComparingTo("0");
        // buildings, straight line: the per-asset allowance, never more than what is left
        var building = FinanceRules.poolYear(GraClassRate.Method.STRAIGHT_LINE, new BigDecimal("10"), new BigDecimal("5000"),
                BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("8000"));
        assertThat(building.allowance()).isEqualByComparingTo("5000");
    }

    @Test
    void revaluationRules() {
        // up by 50,000 with nothing expensed before: all to the surplus
        var up = FinanceRules.revalue(new BigDecimal("200000"), new BigDecimal("250000"), BigDecimal.ZERO, BigDecimal.ZERO);
        assertThat(up.toSurplus()).isEqualByComparingTo("50000");
        assertThat(up.toIncome()).isEqualByComparingTo("0");
        // down by 70,000 with 50,000 of surplus: 50,000 off the surplus, 20,000 expensed
        var down = FinanceRules.revalue(new BigDecimal("250000"), new BigDecimal("180000"), new BigDecimal("50000"), BigDecimal.ZERO);
        assertThat(down.toSurplus()).isEqualByComparingTo("-50000");
        assertThat(down.toIncome()).isEqualByComparingTo("-20000");
        assertThat(down.expensedAfter()).isEqualByComparingTo("20000");
        // back up by 30,000: 20,000 reverses the expense, 10,000 to the surplus
        var back = FinanceRules.revalue(new BigDecimal("180000"), new BigDecimal("210000"), BigDecimal.ZERO, new BigDecimal("20000"));
        assertThat(back.toIncome()).isEqualByComparingTo("20000");
        assertThat(back.toSurplus()).isEqualByComparingTo("10000");
    }

    @Test
    void impairmentAndItsReversal() {
        assertThat(FinanceRules.impairmentLoss(new BigDecimal("10000"), new BigDecimal("7000"))).isEqualByComparingTo("3000");
        assertThat(code(() -> FinanceRules.impairmentLoss(new BigDecimal("10000"), new BigDecimal("12000")))).isEqualTo("IMPAIRMENT_INVALID");
        // impaired by 3,000 (nbv 7,000): back to at most the value without the impairment, never more than the 3,000
        assertThat(FinanceRules.reversal(new BigDecimal("3000"), new BigDecimal("3000"), new BigDecimal("7000"), new BigDecimal("10000")))
                .isEqualByComparingTo("3000");
        // later depreciated: on 6,000 now, the unimpaired value 8,500 (more depreciation on the bigger base) caps it at 2,500
        assertThat(FinanceRules.reversal(new BigDecimal("2500"), new BigDecimal("3000"), new BigDecimal("6000"), new BigDecimal("8500")))
                .isEqualByComparingTo("2500");
        assertThat(code(() -> FinanceRules.reversal(new BigDecimal("2500.01"), new BigDecimal("3000"), new BigDecimal("6000"),
                new BigDecimal("8500")))).isEqualTo("REVERSAL_INVALID");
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
