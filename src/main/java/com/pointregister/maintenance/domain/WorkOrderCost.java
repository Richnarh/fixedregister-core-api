package com.pointregister.maintenance.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;

import java.math.BigDecimal;
import java.util.UUID;

/** A cost on a work order: parts (from a part movement), a vendor's charge, or other. */
@Entity
@Table(name = "work_order_cost")
public class WorkOrderCost extends OrganisationRecord {
    public enum Kind { PARTS, VENDOR, OTHER }

    public static final String _workOrderId = "workOrderId";
    @Column(name = "work_order_id", nullable = false)
    private UUID workOrderId;

    public static final String _kind = "kind";
    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false)
    private Kind kind;

    public static final String _description = "description";
    @Column(name = "description")
    private String description;

    public static final String _amount = "amount";
    @Column(name = "amount", nullable = false)
    private BigDecimal amount;

    public static final String _reference = "reference";
    @Column(name = "reference")
    private String reference;

    public static final String _partMovementId = "partMovementId";
    @Column(name = "part_movement_id")
    private UUID partMovementId;

    public UUID getWorkOrderId() {
        return workOrderId;
    }

    public void setWorkOrderId(UUID workOrderId) {
        this.workOrderId = workOrderId;
    }

    public Kind getKind() {
        return kind;
    }

    public void setKind(Kind kind) {
        this.kind = kind;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public void setAmount(BigDecimal amount) {
        this.amount = amount;
    }

    public String getReference() {
        return reference;
    }

    public void setReference(String reference) {
        this.reference = reference;
    }

    public UUID getPartMovementId() {
        return partMovementId;
    }

    public void setPartMovementId(UUID partMovementId) {
        this.partMovementId = partMovementId;
    }

    public static QueryBuilder<WorkOrderCost> query(EntityManager em) {
        return new QueryBuilder<>(em, WorkOrderCost.class);
    }
}
