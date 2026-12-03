package com.pointregister.asset.application;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * A module that can hold assets (an open movement, a pending exit, an open stock-take) implements this, so the asset
 * module can refuse what the hold forbids without knowing the other modules. {@link AssetLedger#requireFree} asks
 * every implementation.
 */
public interface AssetHold {

    /** What an action on an asset is for; a hold decides which of them it blocks. */
    enum Purpose {
        /** A change of place: a move, a transfer, a check-out to a third party. */
        MOVE,
        /** A change of holder: assign, return, check-out to a member, check-in. */
        CUSTODY,
        /** An exit (sale, donation, scrapping ...). */
        DISPOSE,
        /** A stock-take adjustment (marking missing or found, relocating). */
        ADJUST,
        /** A plain edit of status or place on the asset form. */
        EDIT
    }

    /**
     * One hold: the asset, what holds it ({@code MOVEMENT}, {@code EXIT}, {@code STOCKTAKE} ...), that record's id,
     * and a reference people recognise (a movement number, a stock-take name).
     */
    record Held(UUID assetId, String kind, UUID refId, String reference, String message) {
        public Held(UUID assetId, String kind, UUID refId, String reference) {
            this(assetId, kind, refId, reference, null);
        }
    }

    /** The holds this module has on any of these assets that block the purpose; empty when none does. */
    List<Held> holds(Collection<UUID> assetIds, Purpose purpose);
}
