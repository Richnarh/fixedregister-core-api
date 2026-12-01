package com.pointregister.asset.application;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Told when an asset leaves the register by a road outside the disposal workflow: a Phase 3 exit completing, or a
 * Phase 4 transfer to another organisation. The finance module implements it, so the books are closed (depreciation to
 * the date, the gain or loss, the tax pool) and an executed disposal is recorded, without the asset or transfer modules
 * knowing finance. It runs in the caller's transaction, with the organisation bound, just before the asset's status
 * changes; what it throws stops the exit.
 */
public interface AssetLeaving {

    /** Where the leaving comes from. */
    enum Source { EXIT, TRANSFER }

    /**
     * One asset leaving. {@code sourceId} is the exit or transfer (one disposal per source: a transfer's assets share
     * it), {@code reference} its number, {@code kind} the exit type ({@code SOLD}, {@code DONATED} ...) or the transfer's
     * reason, {@code counterparty} the buyer, recipient or receiving organisation.
     */
    record Leaving(UUID organisationId, UUID assetId, LocalDate date, BigDecimal proceeds, String currency, Source source, UUID sourceId,
                   String reference, String kind, String reason, String counterparty) {
    }

    void leaving(Leaving l);
}
