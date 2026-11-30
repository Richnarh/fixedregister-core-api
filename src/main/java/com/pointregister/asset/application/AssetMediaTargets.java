package com.pointregister.asset.application;

import com.pointregister.access.application.AccessService;
import com.pointregister.asset.domain.Asset;
import com.pointregister.factory.CrudService;
import com.pointregister.media.application.MediaTargets;
import com.pointregister.organisation.domain.Branch;
import org.springframework.stereotype.Component;

import java.util.Set;
import java.util.UUID;

/**
 * Tells the media module who may see a file on an asset or on one of its events: whoever can see the asset (it exists
 * in their organisation and its branch is within reach). Depends on no service, so the media module (which asks here)
 * and the asset register (which attaches through it) never form a bean cycle.
 */
@Component
class AssetMediaTargets implements MediaTargets {
    static final String ASSET = "asset";
    static final String ASSET_EVENT = "asset_event";

    private final CrudService cs;
    private final AccessService access;

    AssetMediaTargets(CrudService cs, AccessService access) {
        this.cs = cs;
        this.access = access;
    }

    @Override
    public Set<String> types() {
        return Set.of(ASSET, ASSET_EVENT);
    }

    @Override
    public boolean canSee(String targetType, UUID targetId) {
        if (targetId == null) return false;
        UUID assetId = switch (targetType == null ? "" : targetType) {
            case ASSET -> targetId;
            // asset_event has no entity: read its asset (row-level security keeps it to the organisation)
            case ASSET_EVENT -> cs.sql("SELECT asset_id FROM asset_event WHERE id = :id").param("id", targetId).scalar(UUID.class);
            default -> null;
        };
        return assetId != null && reachable(assetId);
    }

    /** The asset exists (not removed) in the organisation and its branch is within reach. */
    boolean reachable(UUID assetId) {
        Asset asset = cs.findById(Asset.class, assetId).orElse(null);
        if (asset == null || asset.getDeletedAt() != null || !access.sectorScope().reaches(asset.getSectorCode())) return false;
        Branch branch = cs.findById(Branch.class, asset.getBranchId()).orElse(null);
        return branch != null && access.scope().reaches(branch.getPath());
    }
}
