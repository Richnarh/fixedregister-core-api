package com.pointregister.maintenance.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;

import java.math.BigDecimal;
import java.util.UUID;

/** A part's stock in one store, at its moving average cost. */
@Entity
@Table(name = "part_stock")
public class PartStock extends OrganisationRecord {
    public static final String _partId = "partId";
    @Column(name = "part_id", nullable = false)
    private UUID partId;

    public static final String _storeId = "storeId";
    @Column(name = "store_id", nullable = false)
    private UUID storeId;

    public static final String _quantity = "quantity";
    @Column(name = "quantity", nullable = false)
    private BigDecimal quantity = BigDecimal.ZERO;

    public static final String _avgCost = "avgCost";
    @Column(name = "avg_cost", nullable = false)
    private BigDecimal avgCost = BigDecimal.ZERO;

    public static final String _minLevel = "minLevel";
    @Column(name = "min_level")
    private BigDecimal minLevel;

    public static final String _reorderLevel = "reorderLevel";
    @Column(name = "reorder_level")
    private BigDecimal reorderLevel;

    public UUID getPartId() {
        return partId;
    }

    public void setPartId(UUID partId) {
        this.partId = partId;
    }

    public UUID getStoreId() {
        return storeId;
    }

    public void setStoreId(UUID storeId) {
        this.storeId = storeId;
    }

    public BigDecimal getQuantity() {
        return quantity;
    }

    public void setQuantity(BigDecimal quantity) {
        this.quantity = quantity;
    }

    public BigDecimal getAvgCost() {
        return avgCost;
    }

    public void setAvgCost(BigDecimal avgCost) {
        this.avgCost = avgCost;
    }

    public BigDecimal getMinLevel() {
        return minLevel;
    }

    public void setMinLevel(BigDecimal minLevel) {
        this.minLevel = minLevel;
    }

    public BigDecimal getReorderLevel() {
        return reorderLevel;
    }

    public void setReorderLevel(BigDecimal reorderLevel) {
        this.reorderLevel = reorderLevel;
    }

    public static QueryBuilder<PartStock> query(EntityManager em) {
        return new QueryBuilder<>(em, PartStock.class);
    }
}
