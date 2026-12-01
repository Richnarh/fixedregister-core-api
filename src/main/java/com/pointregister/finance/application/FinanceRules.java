package com.pointregister.finance.application;

import com.pointregister.exception.ApiError;
import com.pointregister.finance.domain.GraClassRate;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Finance decisions that need no database: the yearly capital allowance of a pool, and how revaluations and
 * impairments move the books. The tax figures are what the platform calculates and presents; a Ghanaian tax adviser
 * confirms them, and the platform files nothing.
 */
public final class FinanceRules {
    private FinanceRules() {
    }

    // ---- GRA capital allowances

    /** A pool's year: opening written-down value + additions − disposal proceeds, the allowance, a balancing charge, the closing value. */
    public record PoolYear(BigDecimal opening, BigDecimal additions, BigDecimal proceeds, BigDecimal allowance, BigDecimal balancingCharge,
                           BigDecimal closing) {
    }

    /**
     * The year's computation. Reducing balance: the class rate on (opening + additions − proceeds). Straight line and
     * useful life: {@code straightLineAllowance} (worked out per asset: cost × rate, or cost ÷ life), never more than
     * what is left. Proceeds above what is in the pool are a balancing charge, for the adviser to review.
     */
    public static PoolYear poolYear(GraClassRate.Method method, BigDecimal ratePercent, BigDecimal opening, BigDecimal additions,
                                    BigDecimal proceeds, BigDecimal straightLineAllowance) {
        BigDecimal o = nz(opening);
        BigDecimal a = nz(additions);
        BigDecimal p = nz(proceeds);
        BigDecimal base = o.add(a).subtract(p);
        BigDecimal charge = BigDecimal.ZERO;
        if (base.signum() < 0) {
            charge = base.negate();
            base = BigDecimal.ZERO;
        }
        BigDecimal allowance = switch (method) {
            case REDUCING_BALANCE -> round(base.multiply(nz(ratePercent)).divide(BigDecimal.valueOf(100), 10, RoundingMode.HALF_UP));
            case STRAIGHT_LINE, USEFUL_LIFE -> round(nz(straightLineAllowance)).min(base);
        };
        return new PoolYear(round(o), round(a), round(p), allowance, round(charge), round(base.subtract(allowance)));
    }

    // ---- revaluation and impairment

    /** How a revaluation moves the books: to the surplus, to the income statement, and what is left of each. */
    public record Revaluation(BigDecimal difference, BigDecimal toSurplus, BigDecimal toIncome, BigDecimal surplusAfter,
                              BigDecimal expensedAfter) {
    }

    /**
     * From carrying amount to the revalued amount. An increase first reverses decreases expensed before (as income), the
     * rest goes to the revaluation surplus; a decrease first uses up the surplus, the rest is expensed. {@code toIncome}
     * is positive for income, negative for an expense.
     */
    public static Revaluation revalue(BigDecimal carrying, BigDecimal revalued, BigDecimal surplus, BigDecimal expensed) {
        BigDecimal diff = round(revalued.subtract(carrying));
        BigDecimal s = nz(surplus);
        BigDecimal e = nz(expensed);
        if (diff.signum() >= 0) {
            BigDecimal reverse = diff.min(e);
            BigDecimal toSurplus = diff.subtract(reverse);
            return new Revaluation(diff, toSurplus, reverse, s.add(toSurplus), e.subtract(reverse));
        }
        BigDecimal decrease = diff.negate();
        BigDecimal fromSurplus = decrease.min(s);
        BigDecimal expense = decrease.subtract(fromSurplus);
        return new Revaluation(diff, fromSurplus.negate(), expense.negate(), s.subtract(fromSurplus), e.add(expense));
    }

    /**
     * 400 {@code IMPAIRMENT_INVALID} unless the recoverable amount is below the carrying amount (and not negative); the
     * loss.
     */
    public static BigDecimal impairmentLoss(BigDecimal carrying, BigDecimal recoverable) {
        if (recoverable == null || recoverable.signum() < 0 || recoverable.compareTo(carrying) >= 0) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "An impairment brings the carrying amount down to a lower recoverable amount.",
                    "IMPAIRMENT_INVALID");
        }
        return round(carrying.subtract(recoverable));
    }

    /**
     * The most an impairment reversal may add back: no more than the impairments recorded, and never above the carrying
     * amount the asset would have had without them ({@code unimpairedNbv}, depreciated all along on its full value: IAS
     * 36.117). 400 {@code REVERSAL_INVALID} above it.
     */
    public static BigDecimal reversal(BigDecimal amount, BigDecimal impairment, BigDecimal nbv, BigDecimal unimpairedNbv) {
        BigDecimal cap = nz(impairment).min(nz(unimpairedNbv).subtract(nz(nbv)).max(BigDecimal.ZERO));
        if (amount == null || amount.signum() <= 0 || amount.compareTo(cap) > 0) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "A reversal is above 0 and at most " + round(cap).toPlainString()
                    + " (the impairment, up to the value without it).", "REVERSAL_INVALID");
        }
        return round(amount);
    }

    /** 400 {@code AMOUNT_INVALID} for a negative amount or more than 2 decimals; null stays null. */
    public static BigDecimal money(BigDecimal value) {
        if (value == null) return null;
        if (value.signum() < 0 || value.stripTrailingZeros().scale() > 2 || value.precision() - value.scale() > 14) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Enter an amount of 0 or more, with at most 2 decimals.", "AMOUNT_INVALID");
        }
        return value;
    }

    static BigDecimal nz(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }

    static BigDecimal round(BigDecimal v) {
        return v.setScale(2, RoundingMode.HALF_UP);
    }
}
