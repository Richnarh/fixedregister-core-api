package com.pointregister.transfer.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;

import java.util.UUID;

/** Links the records one physical asset has had in each organisation it went through (same lineage_id). */
@Entity
@Table(name = "asset_lineage")
public class AssetLineage extends OrganisationRecord {
    public static final String _lineageId = "lineageId";
    @Column(name = "lineage_id", nullable = false)
    private UUID lineageId;

    public static final String _assetId = "assetId";
    @Column(name = "asset_id", nullable = false)
    private UUID assetId;

    public static final String _sequence = "sequence";
    @Column(name = "sequence", nullable = false)
    private int sequence;

    public static final String _fromTransferId = "fromTransferId";
    @Column(name = "from_transfer_id")
    private UUID fromTransferId;

    public UUID getLineageId() {
        return lineageId;
    }

    public void setLineageId(UUID lineageId) {
        this.lineageId = lineageId;
    }

    public UUID getAssetId() {
        return assetId;
    }

    public void setAssetId(UUID assetId) {
        this.assetId = assetId;
    }

    public int getSequence() {
        return sequence;
    }

    public void setSequence(int sequence) {
        this.sequence = sequence;
    }

    public UUID getFromTransferId() {
        return fromTransferId;
    }

    public void setFromTransferId(UUID fromTransferId) {
        this.fromTransferId = fromTransferId;
    }

    public static QueryBuilder<AssetLineage> query(EntityManager em) {
        return new QueryBuilder<>(em, AssetLineage.class);
    }
}
