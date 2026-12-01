package com.pointregister.finance.application;

import com.pointregister.finance.domain.AssetBook;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.*;
import java.util.function.Function;

/**
 * The checks of an opening balance file (no database): each asset row names an asset on the register (once), with a
 * cost, a date in service, a method that has what it needs, accumulated depreciation not above cost less residual (so
 * the net book value is never below 0), and a last month depreciated not after the cut-over; each pool row a class, a
 * year and a written-down value. The totals are compared with the trial balance figures entered.
 */
public final class OpeningBalanceRules {
    static final int REPORT_MAX = 1000;

    private OpeningBalanceRules() {
    }

    public record Problem(String sheet, int row, String column, String message) {
    }

    /** An asset the file may name: its id, and whether the platform has depreciated or adjusted it already. */
    public record Known(UUID assetId, boolean started) {
    }

    public record AssetRow(int row, UUID assetId, FinanceLedger.Opening opening) {
    }

    public record PoolRow(int row, AssetBook.GraClass graClass, String operation, int year, BigDecimal wdv) {
    }

    public record Result(List<AssetRow> assets, List<PoolRow> pools, List<Problem> problems, int errorCount, BigDecimal totalCost,
                         BigDecimal totalAccumulated) {
        public boolean valid() {
            return errorCount == 0;
        }
    }

    /** {@code find}: an asset by its code or tag code (case not minded), or null. */
    public static Result check(OpeningSheet.Parsed parsed, YearMonth cutOver, Function<String, Known> find) {
        List<Problem> problems = new ArrayList<>();
        int[] errors = {0};
        java.util.function.Consumer<Problem> add = p -> {
            errors[0]++;
            if (problems.size() < REPORT_MAX) problems.add(p);
        };
        parsed.fileErrors().forEach(e -> add.accept(new Problem(null, 0, null, e)));
        List<AssetRow> assets = new ArrayList<>();
        Set<UUID> seen = new HashSet<>();
        BigDecimal totalCost = BigDecimal.ZERO;
        BigDecimal totalAcc = BigDecimal.ZERO;
        for (OpeningSheet.Row r : parsed.assets()) {
            int before = errors[0];
            String code = text(r, "asset_code");
            Known k = null;
            if (code == null) add.accept(p(r, "asset_code", "The asset code is required."));
            else {
                k = find.apply(code);
                if (k == null) add.accept(p(r, "asset_code", "No asset on the register has the code " + code + "."));
                else if (!seen.add(k.assetId())) add.accept(p(r, "asset_code", "The asset " + code + " is on two rows."));
                else if (k.started()) add.accept(p(r, "asset_code", "The asset " + code + " is depreciated on the platform already."));
            }
            BigDecimal cost = money(r, "cost", true, add);
            BigDecimal residual = money(r, "residual", false, add);
            BigDecimal acc = money(r, "accumulated", true, add);
            LocalDate inService = date(r, "in_service_date", true, add);
            AssetBook.Method method = null;
            String m = text(r, "method");
            if (m != null) {
                try {
                    method = AssetBook.Method.valueOf(m.toUpperCase(Locale.ROOT).replace(' ', '_'));
                    if (method == AssetBook.Method.POOL) throw new IllegalArgumentException();
                } catch (IllegalArgumentException e) {
                    add.accept(p(r, "method", "Use STRAIGHT_LINE, REDUCING_BALANCE, UNITS_OF_PRODUCTION or NONE."));
                }
            }
            Integer life = integer(r, "life_months", add);
            if (life != null && (life < 1 || life > 1200)) add.accept(p(r, "life_months", "A useful life is 1 to 1200 months."));
            BigDecimal rate = number(r, "annual_rate", add);
            if (rate != null && (rate.signum() <= 0 || rate.compareTo(BigDecimal.valueOf(100)) > 0)) {
                add.accept(p(r, "annual_rate", "An annual rate is above 0 and at most 100 %."));
            }
            if (method == AssetBook.Method.STRAIGHT_LINE && life == null) add.accept(p(r, "life_months", "Straight line needs the useful life."));
            if (method == AssetBook.Method.REDUCING_BALANCE && rate == null) add.accept(p(r, "annual_rate", "Reducing balance needs the rate."));
            YearMonth last = month(r, "last_period", add);
            if (last == null) last = cutOver;
            else if (last.isAfter(cutOver)) add.accept(p(r, "last_period", "The last month depreciated is after the cut-over " + cutOver + "."));
            if (inService != null && last != null && last.isBefore(YearMonth.from(inService).minusMonths(1))) {
                add.accept(p(r, "last_period", "The last month depreciated is before the date in service."));
            }
            BigDecimal res = residual == null ? BigDecimal.ZERO : residual;
            if (cost != null && acc != null) {
                if (res.compareTo(cost) > 0) add.accept(p(r, "residual", "The residual value is above the cost."));
                else if (acc.compareTo(cost.subtract(res)) > 0) {
                    add.accept(p(r, "accumulated", "Accumulated depreciation is above cost less residual value (the net book value would be below "
                            + res.toPlainString() + ")."));
                }
            }
            if (cost != null) totalCost = totalCost.add(cost);
            if (acc != null) totalAcc = totalAcc.add(acc);
            if (errors[0] == before && k != null) {
                assets.add(new AssetRow(r.number(), k.assetId(), new FinanceLedger.Opening(cost, inService, method, life, rate, res, acc, last)));
            }
        }
        List<PoolRow> pools = new ArrayList<>();
        Set<String> poolKeys = new HashSet<>();
        for (OpeningSheet.Row r : parsed.pools()) {
            int before = errors[0];
            AssetBook.GraClass gc = null;
            String c = text(r, "gra_class");
            if (c == null) add.accept(p(r, "gra_class", "The GRA class is required."));
            else {
                try {
                    gc = AssetBook.GraClass.valueOf(c.toUpperCase(Locale.ROOT).replace(' ', '_'));
                    if (gc == AssetBook.GraClass.NONE) throw new IllegalArgumentException();
                } catch (IllegalArgumentException e) {
                    add.accept(p(r, "gra_class", "Use CLASS_1 to CLASS_5, MINING or PETROLEUM."));
                }
            }
            String op = text(r, "operation");
            if ((gc == AssetBook.GraClass.MINING || gc == AssetBook.GraClass.PETROLEUM) && op == null) {
                add.accept(p(r, "operation", "Name the mining or petroleum operation."));
            }
            Integer year = integer(r, "year", add);
            if (year == null) add.accept(p(r, "year", "The year of assessment is required."));
            else if (year < 1990 || year > 2999) add.accept(p(r, "year", "Use a year such as 2026."));
            BigDecimal wdv = money(r, "wdv", true, add);
            if (gc != null && year != null && !poolKeys.add(gc + ":" + Objects.toString(op, "") + ":" + year)) {
                add.accept(p(r, "gra_class", "This pool and year are on two rows."));
            }
            if (errors[0] == before && gc != null && year != null && wdv != null) {
                pools.add(new PoolRow(r.number(), gc, gc == AssetBook.GraClass.MINING || gc == AssetBook.GraClass.PETROLEUM ? op : null, year, wdv));
            }
        }
        return new Result(assets, pools, problems, errors[0], totalCost.setScale(2, RoundingMode.HALF_UP), totalAcc.setScale(2, RoundingMode.HALF_UP));
    }

    /** Whether the totals match the trial balance figures entered (a figure not entered is not compared). */
    public static boolean matches(BigDecimal total, BigDecimal trial) {
        return trial == null || total.compareTo(trial) == 0;
    }

    // ---- cells

    private static Problem p(OpeningSheet.Row r, String column, String message) {
        return new Problem(r.sheet(), r.number(), column, message);
    }

    static String text(OpeningSheet.Row r, String key) {
        Object v = r.values().get(key);
        if (v == null) return null;
        if (v instanceof Double d && d == Math.rint(d)) return String.valueOf(d.longValue());
        String s = v.toString().trim();
        return s.isEmpty() ? null : s;
    }

    private static BigDecimal number(OpeningSheet.Row r, String key, java.util.function.Consumer<Problem> add) {
        Object v = r.values().get(key);
        if (v == null) return null;
        try {
            return v instanceof Double d ? BigDecimal.valueOf(d) : new BigDecimal(v.toString().trim().replace(",", ""));
        } catch (NumberFormatException e) {
            add.accept(p(r, key, "Not a number: " + v));
            return null;
        }
    }

    private static BigDecimal money(OpeningSheet.Row r, String key, boolean required, java.util.function.Consumer<Problem> add) {
        BigDecimal n = number(r, key, add);
        if (n == null) {
            if (required && !r.values().containsKey(key)) add.accept(p(r, key, "This column is required."));
            return null;
        }
        n = n.setScale(2, RoundingMode.HALF_UP);
        if (n.signum() < 0) {
            add.accept(p(r, key, "Enter an amount of 0 or more."));
            return null;
        }
        return n;
    }

    private static Integer integer(OpeningSheet.Row r, String key, java.util.function.Consumer<Problem> add) {
        BigDecimal n = number(r, key, add);
        if (n == null) return null;
        if (n.stripTrailingZeros().scale() > 0) {
            add.accept(p(r, key, "A whole number, please."));
            return null;
        }
        return n.intValueExact();
    }

    private static LocalDate date(OpeningSheet.Row r, String key, boolean required, java.util.function.Consumer<Problem> add) {
        Object v = r.values().get(key);
        if (v == null) {
            if (required) add.accept(p(r, key, "This column is required."));
            return null;
        }
        if (v instanceof LocalDate d) return d;
        try {
            return LocalDate.parse(v.toString().trim());
        } catch (DateTimeParseException e) {
            add.accept(p(r, key, "Use a date such as 2026-03-10."));
            return null;
        }
    }

    private static YearMonth month(OpeningSheet.Row r, String key, java.util.function.Consumer<Problem> add) {
        Object v = r.values().get(key);
        if (v == null) return null;
        if (v instanceof LocalDate d) return YearMonth.from(d);
        String s = v.toString().trim();
        try {
            return s.length() == 7 ? YearMonth.parse(s) : YearMonth.from(LocalDate.parse(s));
        } catch (DateTimeParseException e) {
            add.accept(p(r, key, "Use a month such as 2026-03."));
            return null;
        }
    }
}
