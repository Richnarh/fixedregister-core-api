package com.pointregister.maintenance.application;

import com.pointregister.exception.ApiError;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Spare-part stock decisions that need no database: the moving average cost per store, what an issue costs, and the
 * rule that stock never goes below zero.
 * <ul>
 *   <li>A receipt (or a transfer in, or a return) at a unit cost moves the average: (quantity × average + received ×
 *       its cost) ÷ the new quantity.</li>
 *   <li>An issue, an adjustment down or a transfer out leaves the average as it is and is valued at it.</li>
 *   <li>A store whose stock reaches zero keeps its last average, so a later return is valued sensibly.</li>
 * </ul>
 */
public final class StockRules {
    /** Quantities have 3 decimals, average costs 4, money 2 (the columns). */
    public static final int QTY_SCALE = 3;
    public static final int COST_SCALE = 4;
    public static final int MONEY_SCALE = 2;

    private StockRules() {
    }

    /** A store's stock of a part: what it holds and at what average cost. */
    public record Level(BigDecimal quantity, BigDecimal avgCost) {
        public Level {
            quantity = quantity == null ? BigDecimal.ZERO : quantity;
            avgCost = avgCost == null ? BigDecimal.ZERO : avgCost;
        }
    }

    /**
     * The stock after {@code quantity} more arrive at {@code unitCost} (a receipt, a transfer in or a return). 400
     * {@code QUANTITY_INVALID} for zero or less, {@code COST_INVALID} for a negative cost.
     */
    public static Level receive(Level now, BigDecimal quantity, BigDecimal unitCost) {
        requirePositive(quantity);
        if (unitCost == null || unitCost.signum() < 0) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Enter a unit cost of 0 or more.", "COST_INVALID");
        }
        BigDecimal newQty = now.quantity().add(quantity).setScale(QTY_SCALE, RoundingMode.HALF_UP);
        BigDecimal value = now.quantity().multiply(now.avgCost()).add(quantity.multiply(unitCost));
        BigDecimal avg = value.divide(newQty, COST_SCALE, RoundingMode.HALF_UP);
        return new Level(newQty, avg);
    }

    /**
     * The stock after {@code quantity} leave (an issue, an adjustment down or a transfer out); the average stays. 409
     * {@code STOCK_INSUFFICIENT} (what is there in {@code data}) when the store does not hold that much.
     */
    public static Level take(Level now, BigDecimal quantity) {
        requirePositive(quantity);
        if (now.quantity().compareTo(quantity) < 0) {
            throw new ApiError(HttpStatus.CONFLICT, "Only " + now.quantity().stripTrailingZeros().toPlainString()
                    + " in stock.", "STOCK_INSUFFICIENT", java.util.Map.of("available", now.quantity()));
        }
        return new Level(now.quantity().subtract(quantity).setScale(QTY_SCALE, RoundingMode.HALF_UP), now.avgCost());
    }

    /** What {@code quantity} is worth at the store's average cost, to the cent (a part's cost on a work order). */
    public static BigDecimal value(BigDecimal quantity, BigDecimal avgCost) {
        return quantity.multiply(avgCost).setScale(MONEY_SCALE, RoundingMode.HALF_UP);
    }

    /** Whether the stock is below its minimum level (none set: never). */
    public static boolean belowMinimum(BigDecimal quantity, BigDecimal minLevel) {
        return minLevel != null && quantity.compareTo(minLevel) < 0;
    }

    /**
     * How many to order to get back up: up to the reorder level (else the minimum) once below the minimum; zero
     * otherwise.
     */
    public static BigDecimal reorderSuggestion(BigDecimal quantity, BigDecimal minLevel, BigDecimal reorderLevel) {
        if (!belowMinimum(quantity, minLevel)) return BigDecimal.ZERO;
        BigDecimal target = reorderLevel != null && reorderLevel.compareTo(minLevel) > 0 ? reorderLevel : minLevel;
        return target.subtract(quantity).max(BigDecimal.ZERO);
    }

    /** 400 {@code QUANTITY_INVALID} unless more than zero, with at most 3 decimals. */
    public static BigDecimal requirePositive(BigDecimal quantity) {
        if (quantity == null || quantity.signum() <= 0 || quantity.stripTrailingZeros().scale() > QTY_SCALE) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Enter a quantity above 0, with at most 3 decimals.", "QUANTITY_INVALID");
        }
        return quantity;
    }
}
