package com.pointregister.transfer.application;

import com.pointregister.asset.application.AssetHold;
import com.pointregister.factory.CrudService;
import com.pointregister.utils.AppTime;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * A submitted transfer holds its assets until it closes: they are not moved, disposed of, counted in a stock-take
 * adjustment or edited (status, place) elsewhere, nor handed to a custodian (submitting needed them back). A transfer
 * waiting for the receiver past its date has expired and holds nothing. The query runs on the sender's side (the
 * assets are the sender's), where row-level security shows its transfers.
 */
@Component
class TransferHold implements AssetHold {
    private final CrudService cs;

    TransferHold(CrudService cs) {
        this.cs = cs;
    }

    @Override
    public List<Held> holds(Collection<UUID> assetIds, Purpose purpose) {
        if (assetIds.isEmpty()) return List.of();
        return cs.sql("""
                        SELECT i.source_asset_id, t.id, t.number FROM org_transfer_item i JOIN org_transfer t ON t.id = i.transfer_id
                        WHERE i.source_asset_id IN (:assets) AND i.deleted_at IS NULL AND t.deleted_at IS NULL
                          AND i.status = 'INCLUDED'
                          AND t.status IN ('PENDING_SENDER_APPROVAL', 'PENDING_RECEIVER', 'CHANGES_REQUESTED', 'ACCEPTED', 'IN_TRANSIT')
                          AND NOT (t.status = 'PENDING_RECEIVER' AND t.expires_at <= :now)""")
                .param("assets", List.copyOf(assetIds))
                .param("now", AppTime.now())
                .list(r -> new Held((UUID) r.get(0), TransferService.HOLD_KIND, (UUID) r.get(1), (String) r.get(2)));
    }
}
