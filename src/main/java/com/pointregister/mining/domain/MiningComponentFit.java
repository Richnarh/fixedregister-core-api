package com.pointregister.mining.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

/** A major component fitted to a machine, from when to when, with both meters at each end. */
@Entity
@Table(name = "mining_component_fit")
public class MiningComponentFit extends OrganisationRecord {
    public enum Reason { REBUILD, FAILED, EXCHANGE, SOLD, OTHER }

    public static final String _componentId = "componentId";
    @Column(name = "component_id", nullable = false)
    private UUID componentId;

    public static final String _machineId = "machineId";
    @Column(name = "machine_id", nullable = false)
    private UUID machineId;

    public static final String _fittedAt = "fittedAt";
    @Column(name = "fitted_at", nullable = false)
    private OffsetDateTime fittedAt;

    public static final String _machineHoursAtFit = "machineHoursAtFit";
    @Column(name = "machine_hours_at_fit", nullable = false)
    private BigDecimal machineHoursAtFit;

    public static final String _componentHoursAtFit = "componentHoursAtFit";
    @Column(name = "component_hours_at_fit", nullable = false)
    private BigDecimal componentHoursAtFit;

    public static final String _removedAt = "removedAt";
    @Column(name = "removed_at")
    private OffsetDateTime removedAt;

    public static final String _machineHoursAtRemoval = "machineHoursAtRemoval";
    @Column(name = "machine_hours_at_removal")
    private BigDecimal machineHoursAtRemoval;

    public static final String _componentHoursAtRemoval = "componentHoursAtRemoval";
    @Column(name = "component_hours_at_removal")
    private BigDecimal componentHoursAtRemoval;

    public static final String _removalReason = "removalReason";
    @Enumerated(EnumType.STRING)
    @Column(name = "removal_reason")
    private Reason removalReason;

    public static final String _rebuilt = "rebuilt";
    @Column(name = "rebuilt", nullable = false)
    private boolean rebuilt;

    public static final String _note = "note";
    @Column(name = "note")
    private String note;

    public UUID getComponentId() {
        return componentId;
    }

    public void setComponentId(UUID componentId) {
        this.componentId = componentId;
    }

    public UUID getMachineId() {
        return machineId;
    }

    public void setMachineId(UUID machineId) {
        this.machineId = machineId;
    }

    public OffsetDateTime getFittedAt() {
        return fittedAt;
    }

    public void setFittedAt(OffsetDateTime fittedAt) {
        this.fittedAt = fittedAt;
    }

    public BigDecimal getMachineHoursAtFit() {
        return machineHoursAtFit;
    }

    public void setMachineHoursAtFit(BigDecimal machineHoursAtFit) {
        this.machineHoursAtFit = machineHoursAtFit;
    }

    public BigDecimal getComponentHoursAtFit() {
        return componentHoursAtFit;
    }

    public void setComponentHoursAtFit(BigDecimal componentHoursAtFit) {
        this.componentHoursAtFit = componentHoursAtFit;
    }

    public OffsetDateTime getRemovedAt() {
        return removedAt;
    }

    public void setRemovedAt(OffsetDateTime removedAt) {
        this.removedAt = removedAt;
    }

    public BigDecimal getMachineHoursAtRemoval() {
        return machineHoursAtRemoval;
    }

    public void setMachineHoursAtRemoval(BigDecimal machineHoursAtRemoval) {
        this.machineHoursAtRemoval = machineHoursAtRemoval;
    }

    public BigDecimal getComponentHoursAtRemoval() {
        return componentHoursAtRemoval;
    }

    public void setComponentHoursAtRemoval(BigDecimal componentHoursAtRemoval) {
        this.componentHoursAtRemoval = componentHoursAtRemoval;
    }

    public Reason getRemovalReason() {
        return removalReason;
    }

    public void setRemovalReason(Reason removalReason) {
        this.removalReason = removalReason;
    }

    public boolean isRebuilt() {
        return rebuilt;
    }

    public void setRebuilt(boolean rebuilt) {
        this.rebuilt = rebuilt;
    }

    public String getNote() {
        return note;
    }

    public void setNote(String note) {
        this.note = note;
    }

    public static QueryBuilder<MiningComponentFit> query(EntityManager em) {
        return new QueryBuilder<>(em, MiningComponentFit.class);
    }
}
