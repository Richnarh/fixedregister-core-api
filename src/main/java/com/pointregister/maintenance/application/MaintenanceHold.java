package com.pointregister.maintenance.application;

import com.pointregister.asset.application.AssetHold;
import com.pointregister.factory.CrudService;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * An asset taken out of service by an open work order (UNDER_REPAIR) is held until the work order ends: it is not
 * disposed of or transferred to another organisation (both DISPOSE) and its status and place are not edited on the
 * asset form. Moves stay free: an off-site repair is a movement of its own, and the asset may be moved to a workshop.
 */
@Component
class MaintenanceHold implements AssetHold {
    private final CrudService cs;

    MaintenanceHold(CrudService cs) {
        this.cs = cs;
    }

    @Override
    public List<Held> holds(Collection<UUID> assetIds, Purpose purpose) {
        if (assetIds.isEmpty() || (purpose != Purpose.DISPOSE && purpose != Purpose.EDIT)) return List.of();
        return cs.sql("""
                        SELECT w.asset_id, w.id, w.number FROM work_order w
                        WHERE w.asset_id IN (:assets) AND w.deleted_at IS NULL AND w.out_of_service
                          AND w.status IN ('OPEN', 'PENDING_APPROVAL', 'ASSIGNED', 'IN_PROGRESS', 'ON_HOLD')""")
                .param("assets", List.copyOf(assetIds))
                .list(r -> new Held((UUID) r.get(0), WorkOrderService.HOLD_KIND, (UUID) r.get(1), (String) r.get(2)));
    }
}
