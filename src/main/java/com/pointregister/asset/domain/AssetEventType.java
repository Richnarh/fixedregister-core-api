package com.pointregister.asset.domain;

/**
 * Every event type of the asset ledger ({@code asset_event.event_type}). The database checks only the form of the
 * name (V31), so a workflow adds its types here.
 */
public enum AssetEventType {
    // Phase 2: the register
    REGISTERED,
    UPDATED,
    MEDIA_ATTACHED,
    MEDIA_LOCKED,

    // custody
    ASSIGNED,
    RETURNED,
    CHECKED_OUT,
    CHECKED_IN,

    // place: a single-scan move within a branch
    MOVED,

    // movements (the movement module)
    MOVEMENT_DISPATCHED,
    MOVEMENT_RECEIVED,
    MOVEMENT_RECALLED,
    MOVEMENT_CANCELLED,
    SENT_TO_THIRD_PARTY,
    RETURNED_FROM_THIRD_PARTY,
    REPORTED_SHORT,
    MOVEMENT_DIFFERENCE_RESOLVED,

    // condition
    CONDITION_CHANGED,
    STATUS_CHANGED,
    DAMAGE_REPORTED,
    DAMAGE_RESOLVED,
    FOUND,

    // stock-take
    STOCKTAKE_COUNTED,
    STOCKTAKE_MISSING,
    STOCKTAKE_RELOCATED,

    // exits
    EXIT_REQUESTED,
    EXIT_REJECTED,
    EXIT_CANCELLED,
    DISPOSED,

    // transfers between organisations (the transfer module)
    TRANSFER_REQUESTED,
    TRANSFER_CLOSED,
    TRANSFERRED_OUT,
    TRANSFERRED_IN,

    // maintenance (the maintenance module)
    FAULT_REPORTED,
    REPAIR_STARTED,
    REPAIR_FINISHED,
    SERVICE_COMPLETED,
    INSPECTION_COMPLETED,
    CALIBRATED,
    METER_READING,
    DOWNTIME_STARTED,
    DOWNTIME_ENDED,

    // finance (the finance module)
    VALUE_ADJUSTED,

    // mobile sync: an offline edit that clashed with the server, settled on the web
    SYNC_CONFLICT_RESOLVED;

    /** The type named, or null when the name is not one of the ledger's types. */
    public static AssetEventType of(String name) {
        if (name == null) return null;
        try {
            return valueOf(name);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
