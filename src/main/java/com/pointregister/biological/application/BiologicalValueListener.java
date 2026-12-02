package com.pointregister.biological.application;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Told when a biological asset group is valued, in the valuing transaction (the organisation bound): the books journal
 * the gain or loss in fair value less costs to sell (IAS 41). What it throws stops the valuation.
 */
public interface BiologicalValueListener {

    /** A valuation: the group, the date, the new fair value less costs to sell, the one before, and the gain (or loss, negative). */
    record Valued(UUID organisationId, UUID groupId, String groupCode, UUID branchId, UUID valuationId, LocalDate valuedOn, BigDecimal fairValue,
                  BigDecimal previousValue, BigDecimal gainLoss) {
    }

    void valued(Valued v);

    /** A movement at a price (a purchase, a sale, a cull or a harvest with its amount), in the recording transaction. */
    record Moved(UUID organisationId, UUID groupId, String groupCode, UUID branchId, UUID movementId, String kind, LocalDate movedOn,
                 BigDecimal amount, boolean in) {
    }

    default void moved(Moved m) {
    }
}
