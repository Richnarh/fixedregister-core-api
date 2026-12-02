package com.pointregister.manufacturing.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.util.UUID;

/** A line of a machine's parts list: one part of the stores' catalogue, how many are fitted and where. */
@Entity
@Table(name = "machine_part")
public class MachinePart extends OrganisationRecord {

    public static final String _assetId = "assetId";
    @Column(name = "asset_id", nullable = false)
    private UUID assetId;

    public static final String _partId = "partId";
    @Column(name = "part_id", nullable = false)
    private UUID partId;

    public static final String _quantity = "quantity";
    @Column(name = "quantity", nullable = false)
    private BigDecimal quantity = BigDecimal.ONE;

    public static final String _position = "position";
    @Column(name = "position")
    private String position;

    public static final String _note = "note";
    @Column(name = "note")
    private String note;

    public UUID getAssetId() {
        return assetId;
    }

    public void setAssetId(UUID assetId) {
        this.assetId = assetId;
    }

    public UUID getPartId() {
        return partId;
    }

    public void setPartId(UUID partId) {
        this.partId = partId;
    }

    public BigDecimal getQuantity() {
        return quantity;
    }

    public void setQuantity(BigDecimal quantity) {
        this.quantity = quantity;
    }

    public String getPosition() {
        return position;
    }

    public void setPosition(String position) {
        this.position = position;
    }

    public String getNote() {
        return note;
    }

    public void setNote(String note) {
        this.note = note;
    }

    public static QueryBuilder<MachinePart> query(EntityManager em) {
        return new QueryBuilder<>(em, MachinePart.class);
    }
}
