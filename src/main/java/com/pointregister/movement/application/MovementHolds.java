package com.pointregister.movement.application;

import com.pointregister.asset.application.AssetHold;
import com.pointregister.factory.CrudService;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * An asset in an open movement (requested, on its way, or short and unresolved) cannot be moved again, handed to
 * someone, disposed of, adjusted in a stock-take or edited until the movement lets it go.
 * <p>
 * The one exception: an asset dispatched in a DISPOSAL movement may be disposed of; that exit is what completes the
 * movement.
 */
@Component
class MovementHolds implements AssetHold {
    private final CrudService cs;

    MovementHolds(CrudService cs) {
        this.cs = cs;
    }

    @Override
    public List<Held> holds(Collection<UUID> assetIds, Purpose purpose) {
        if (assetIds == null || assetIds.isEmpty()) return List.of();
        String disposalExempt = purpose == Purpose.DISPOSE ? " AND NOT (m.type = 'DISPOSAL' AND i.status = 'DISPATCHED')" : "";
        return cs.sql("SELECT i.asset_id, m.id, m.number FROM movement_item i JOIN movement m"
                        + " ON m.organisation_id = i.organisation_id AND m.id = i.movement_id"
                        + " WHERE i.held AND i.deleted_at IS NULL AND i.asset_id IN (:assets)" + disposalExempt
                        + " ORDER BY m.number")
                .param("assets", List.copyOf(assetIds))
                .list(r -> new Held((UUID) r.get(0), LedgerAssetPort.HOLD_KIND, (UUID) r.get(1), r.getString(2)));
    }
}
