package com.pointregister.maintenance.application;

import com.pointregister.maintenance.domain.WorkOrder;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Service contracts as the work orders see them: which contract covers an asset (with a vendor, or any vendor), and
 * its targets. The contract side of the module implements it; with no implementation (or no cover) the organisation's
 * targets apply.
 */
public interface ContractCover {

    /** A contract's cover: its vendor, its targets by priority (a priority left out takes the organisation's), parts included. */
    record Cover(UUID contractId, UUID vendorId, Map<WorkOrder.Priority, MaintenanceRules.Target> targets, boolean partsIncluded) {
    }

    /** The active contract covering the asset today (for that vendor when given), if any. */
    Optional<Cover> coverFor(UUID assetId, UUID vendorId);

    /** The contract named, if it is the organisation's and active. */
    Optional<Cover> cover(UUID contractId);
}
