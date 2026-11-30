package com.pointregister.asset.application;

import com.pointregister.asset.domain.Asset;
import com.pointregister.factory.CrudService;
import com.pointregister.location.application.LocationOccupancy;
import org.springframework.stereotype.Component;

import java.util.UUID;

/** A location holding assets that are not disposed of cannot be closed (409 LOCATION_HAS_ASSETS). */
@Component
class AssetOccupancy implements LocationOccupancy {
    private final CrudService cs;

    AssetOccupancy(CrudService cs) {
        this.cs = cs;
    }

    @Override
    public long countIn(UUID locationId) {
        return Asset.query(cs.getEm())
                .where(Asset._locationId, locationId)
                .andWhere(Asset._status, "<>", Asset.Status.DISPOSED)
                .andWhereIsNull(Asset._deletedAt)
                .count();
    }

    @Override
    public String blockedCode() {
        return "LOCATION_HAS_ASSETS";
    }

    @Override
    public String blockedMessage() {
        return "Move the assets in it to another location first.";
    }
}
