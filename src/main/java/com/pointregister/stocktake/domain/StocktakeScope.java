package com.pointregister.stocktake.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;

import java.util.UUID;

/** A location a stock-take counts, with everything below it. */
@Entity
@Table(name = "stocktake_scope")
public class StocktakeScope extends OrganisationRecord {
    public static final String _stocktakeId = "stocktakeId";
    @Column(name = "stocktake_id", nullable = false)
    private UUID stocktakeId;

    @Column(name = "branch_id", nullable = false)
    private UUID branchId;

    @Column(name = "location_id", nullable = false)
    private UUID locationId;

    public UUID getStocktakeId() {
        return stocktakeId;
    }

    public void setStocktakeId(UUID stocktakeId) {
        this.stocktakeId = stocktakeId;
    }

    public UUID getBranchId() {
        return branchId;
    }

    public void setBranchId(UUID branchId) {
        this.branchId = branchId;
    }

    public UUID getLocationId() {
        return locationId;
    }

    public void setLocationId(UUID locationId) {
        this.locationId = locationId;
    }

    public static QueryBuilder<StocktakeScope> query(EntityManager em) {
        return new QueryBuilder<>(em, StocktakeScope.class);
    }
}
