package com.pointregister.stocktake.application;

import com.pointregister.asset.application.AssetHold;
import com.pointregister.factory.CrudService;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * An open stock-take (counting or reconciling) holds the assets on its lines: no move, exit, stock-take adjustment by
 * anything else, or status or place edit until it closes. Custody is not held: handing an asset over does not change
 * what is counted.
 */
@Component
class StocktakeHold implements AssetHold {
    private final CrudService cs;

    StocktakeHold(CrudService cs) {
        this.cs = cs;
    }

    @Override
    public List<Held> holds(Collection<UUID> assetIds, Purpose purpose) {
        if (assetIds.isEmpty() || purpose == Purpose.CUSTODY) return List.of();
        return cs.sql("""
                        SELECT l.asset_id, s.id, s.number FROM stocktake_variance l JOIN stocktake s ON s.id = l.stocktake_id
                        WHERE l.asset_id IN (:assets) AND s.status IN ('COUNTING', 'RECONCILING') AND s.deleted_at IS NULL""")
                .param("assets", List.copyOf(assetIds))
                .list(r -> new Held((UUID) r.get(0), StocktakeService.HOLD_KIND, (UUID) r.get(1), (String) r.get(2)));
    }
}
