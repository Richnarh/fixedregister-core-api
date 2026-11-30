package com.pointregister.inventory.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;

import java.time.LocalDate;
import java.time.OffsetDateTime;

/** One month-end snapshot of the organisation's inventory: its rows are in {@code inventory_snapshot}. Never changed. */
@Entity
@Table(name = "inventory_snapshot_run")
public class InventorySnapshotRun extends OrganisationRecord {

    /** The month's last day. */
    public static final String _period = "period";
    @Column(name = "period", nullable = false, updatable = false)
    private LocalDate period;

    public static final String _takenAt = "takenAt";
    @Column(name = "taken_at", nullable = false, updatable = false)
    private OffsetDateTime takenAt;

    public static final String _assets = "assets";
    @Column(name = "assets", nullable = false, updatable = false)
    private int assets;

    public LocalDate getPeriod() {
        return period;
    }

    public void setPeriod(LocalDate period) {
        this.period = period;
    }

    public OffsetDateTime getTakenAt() {
        return takenAt;
    }

    public void setTakenAt(OffsetDateTime takenAt) {
        this.takenAt = takenAt;
    }

    public int getAssets() {
        return assets;
    }

    public void setAssets(int assets) {
        this.assets = assets;
    }

    public static QueryBuilder<InventorySnapshotRun> query(EntityManager em) {
        return new QueryBuilder<>(em, InventorySnapshotRun.class);
    }
}
