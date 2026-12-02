package com.pointregister.biological.application;

import com.pointregister.biological.domain.BioMovement;
import com.pointregister.exception.ApiError;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.EnumSet;
import java.util.Set;

/** The pure rules of biological assets: movement directions, quantities, fair value less costs to sell, and the gain or loss. */
final class BiologicalRules {
    /** Movements that add to a group. */
    static final Set<BioMovement.Kind> IN = EnumSet.of(BioMovement.Kind.OPENING, BioMovement.Kind.BIRTH, BioMovement.Kind.PURCHASE,
            BioMovement.Kind.TRANSFER_IN);
    /** Movements that take from a group. */
    static final Set<BioMovement.Kind> OUT = EnumSet.of(BioMovement.Kind.DEATH, BioMovement.Kind.SALE, BioMovement.Kind.CULL,
            BioMovement.Kind.TRANSFER_OUT, BioMovement.Kind.HARVEST);
    /** Movements a person records directly (openings come with the group, count adjustments from counts, transfers in from the other side). */
    static final Set<BioMovement.Kind> RECORDABLE = EnumSet.of(BioMovement.Kind.BIRTH, BioMovement.Kind.PURCHASE, BioMovement.Kind.DEATH,
            BioMovement.Kind.SALE, BioMovement.Kind.CULL, BioMovement.Kind.TRANSFER_OUT, BioMovement.Kind.HARVEST);
    static final BigDecimal MAX_QUANTITY = new BigDecimal("99999999999.999");
    static final BigDecimal MAX_MONEY = new BigDecimal("99999999999999.99");
    /** Prices per unit fit numeric(14, 2). */
    static final BigDecimal MAX_PRICE = new BigDecimal("999999999999.99");
    /** Movements that must say what they were worth: a purchase, a sale, a harvest. */
    static final Set<BioMovement.Kind> PRICED = EnumSet.of(BioMovement.Kind.PURCHASE, BioMovement.Kind.SALE, BioMovement.Kind.HARVEST);

    private BiologicalRules() {
    }

    /** A quantity: more than 0, at most 3 decimals, within the column (400 {@code QUANTITY_INVALID}). */
    static BigDecimal quantity(BigDecimal q) {
        if (q == null || q.signum() <= 0 || q.stripTrailingZeros().scale() > 3 || q.compareTo(MAX_QUANTITY) > 0) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Give a quantity above 0, with at most 3 decimals.", "QUANTITY_INVALID");
        }
        return q;
    }

    /** A count: 0 or more, at most 3 decimals (400 {@code QUANTITY_INVALID}). */
    static BigDecimal counted(BigDecimal q) {
        if (q == null || q.signum() < 0 || q.stripTrailingZeros().scale() > 3 || q.compareTo(MAX_QUANTITY) > 0) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Count 0 or more, with at most 3 decimals.", "QUANTITY_INVALID");
        }
        return q;
    }

    /** The quantity signed by the movement's direction. */
    static BigDecimal signed(BioMovement.Kind kind, BigDecimal quantity) {
        return OUT.contains(kind) ? quantity.negate() : quantity;
    }

    /** An amount or price: 0 or more, at most 2 decimals (400 {@code AMOUNT_INVALID}); null when not given. */
    static BigDecimal money(BigDecimal v) {
        if (v == null) return null;
        if (v.signum() < 0 || v.stripTrailingZeros().scale() > 2 || v.compareTo(MAX_MONEY) > 0) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Amounts are 0 or more, with at most 2 decimals.", "AMOUNT_INVALID");
        }
        return v.setScale(2, RoundingMode.UNNECESSARY);
    }

    /** A price per unit: 0 or more, at most 2 decimals, within numeric(14, 2) (400 {@code AMOUNT_INVALID}); null when not given. */
    static BigDecimal price(BigDecimal v) {
        BigDecimal p = money(v);
        if (p != null && p.compareTo(MAX_PRICE) > 0) throw new ApiError(HttpStatus.BAD_REQUEST, "The price is too large.", "AMOUNT_INVALID");
        return p;
    }

    /** 400 {@code QUANTITY_INVALID} when the group would hold more than its column allows. */
    static BigDecimal requireFits(BigDecimal quantity) {
        if (quantity.compareTo(MAX_QUANTITY) > 0) throw new ApiError(HttpStatus.BAD_REQUEST, "The group would hold too much.", "QUANTITY_INVALID");
        return quantity;
    }

    /** Costs to sell as a percentage: 0 to 100, 2 decimals (400 {@code PERCENT_INVALID}); 0 when not given. */
    static BigDecimal percent(BigDecimal p) {
        if (p == null) return BigDecimal.ZERO.setScale(2);
        if (p.signum() < 0 || p.compareTo(BigDecimal.valueOf(100)) > 0 || p.stripTrailingZeros().scale() > 2) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Costs to sell are a percentage from 0 to 100.", "PERCENT_INVALID");
        }
        return p.setScale(2, RoundingMode.UNNECESSARY);
    }

    /** Fair value less costs to sell: quantity × price × (1 − costs to sell %), to the cent. */
    static BigDecimal fairValue(BigDecimal quantity, BigDecimal pricePerUnit, BigDecimal costToSellPercent) {
        BigDecimal keep = BigDecimal.ONE.subtract(costToSellPercent.movePointLeft(2));
        BigDecimal v = quantity.multiply(pricePerUnit).multiply(keep).setScale(2, RoundingMode.HALF_UP);
        if (v.compareTo(MAX_MONEY) > 0) throw new ApiError(HttpStatus.BAD_REQUEST, "The value is too large.", "AMOUNT_INVALID");
        return v;
    }

    /**
     * The gain (or loss, negative) of the period, IAS 41: the change in fair value less costs to sell, after taking out
     * what came in at a price (purchases, transfers in) and adding back what left at a value (sales, culls, harvests,
     * transfers out). Births and deaths are part of the gain or loss.
     */
    static BigDecimal gainLoss(BigDecimal value, BigDecimal previous, BigDecimal cameIn, BigDecimal wentOut) {
        return value.subtract(previous).subtract(cameIn).add(wentOut).setScale(2, RoundingMode.HALF_UP);
    }

    /** The value per unit a transfer carries: the source's fair value less costs to sell per unit; null when it was never valued. */
    static BigDecimal unitValue(BigDecimal pricePerUnit, BigDecimal costToSellPercent) {
        if (pricePerUnit == null) return null;
        BigDecimal pct = costToSellPercent == null ? BigDecimal.ZERO : costToSellPercent;
        return pricePerUnit.multiply(BigDecimal.ONE.subtract(pct.movePointLeft(2))).setScale(2, RoundingMode.HALF_UP);
    }
}
