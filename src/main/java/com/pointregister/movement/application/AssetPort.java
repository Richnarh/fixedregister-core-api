package com.pointregister.movement.application;

import com.pointregister.asset.domain.Asset;
import com.pointregister.asset.domain.AssetEventType;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.Map;
import java.util.UUID;

/**
 * What movements need from the asset register, in one place: reading the assets a movement names, and changing
 * their place, status and condition through the asset ledger (which locks each asset, checks the status change and
 * writes its event in the same transaction). {@link LedgerAssetPort} implements it over {@code AssetLedger}.
 */
interface AssetPort {

    /** What a movement keeps and shows of an asset. */
    record AssetInfo(UUID id, String code, String name, String sectorCode, UUID categoryId, String categoryName,
                     UUID branchId, UUID locationId, UUID custodianMembershipId, Asset.Status status,
                     Asset.Condition condition, BigDecimal cost, String currency) {
    }

    /** The assets, all reachable by the signed-in person; 404 {@code ASSET_NOT_FOUND} when any one is not. */
    Map<UUID, AssetInfo> requireReachable(Collection<UUID> ids);

    /** The assets as they are now, without a reach check (the movement was already found within reach). */
    Map<UUID, AssetInfo> read(Collection<UUID> ids);

    /**
     * 409 {@code ASSET_HELD} when anything holds one of these assets against a move (custody, a stock-take, an exit,
     * another movement); the movement {@code except} (the caller's own) is ignored.
     */
    void requireFree(Collection<UUID> ids, UUID except);

    /**
     * 409 {@code ASSET_CODE_TAKEN} when the asset's code cannot follow it into the branch (codes unique per branch and
     * the code already used there). Checked for every asset before a receipt changes any.
     */
    void checkCodeFollows(UUID assetId, UUID toBranchId);

    /** Changes the asset; null values are left as they are. Returns the event's id. */
    UUID apply(UUID assetId, AssetEventType type, Asset.Status status, Asset.Condition condition, Map<String, Object> data);

    /**
     * Places the asset in the branch and location (null: none), with the status and condition (null: unchanged).
     * When the branch changes under branch-scoped codes, its code follows it. Returns the event's id.
     */
    UUID place(UUID assetId, UUID branchId, UUID locationId, Asset.Status status, Asset.Condition condition,
               AssetEventType type, Map<String, Object> data);

    /** An event that changes nothing on the asset. */
    UUID record(UUID assetId, AssetEventType type, Map<String, Object> data);
}
