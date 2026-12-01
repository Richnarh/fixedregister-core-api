package com.pointregister.maintenance.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

/** A change of a part's stock in a store (append-only); quantity is signed. */
@Entity
@Table(name = "part_movement")
public class PartMovement extends OrganisationRecord {
    public enum Type { RECEIVE, ISSUE, RETURN, ADJUST, TRANSFER_OUT, TRANSFER_IN }

    public static final String _partId = "partId";
    @Column(name = "part_id", nullable = false)
    private UUID partId;

    public static final String _storeId = "storeId";
    @Column(name = "store_id", nullable = false)
    private UUID storeId;

    public static final String _type = "type";
    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false)
    private Type type;

    public static final String _quantity = "quantity";
    @Column(name = "quantity", nullable = false)
    private BigDecimal quantity;

    public static final String _unitCost = "unitCost";
    @Column(name = "unit_cost")
    private BigDecimal unitCost;

    public static final String _workOrderId = "workOrderId";
    @Column(name = "work_order_id")
    private UUID workOrderId;

    public static final String _counterpartStoreId = "counterpartStoreId";
    @Column(name = "counterpart_store_id")
    private UUID counterpartStoreId;

    public static final String _transferRef = "transferRef";
    @Column(name = "transfer_ref")
    private UUID transferRef;

    public static final String _reference = "reference";
    @Column(name = "reference")
    private String reference;

    public static final String _reason = "reason";
    @Column(name = "reason")
    private String reason;

    public static final String _at = "at";
    @Column(name = "at", nullable = false)
    private OffsetDateTime at;

    public static final String _byMembershipId = "byMembershipId";
    @Column(name = "by_membership_id")
    private UUID byMembershipId;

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

    public Type getType() {
        return type;
    }

    public void setType(Type type) {
        this.type = type;
    }

    public BigDecimal getQuantity() {
        return quantity;
    }

    public void setQuantity(BigDecimal quantity) {
        this.quantity = quantity;
    }

    public BigDecimal getUnitCost() {
        return unitCost;
    }

    public void setUnitCost(BigDecimal unitCost) {
        this.unitCost = unitCost;
    }

    public UUID getWorkOrderId() {
        return workOrderId;
    }

    public void setWorkOrderId(UUID workOrderId) {
        this.workOrderId = workOrderId;
    }

    public UUID getCounterpartStoreId() {
        return counterpartStoreId;
    }

    public void setCounterpartStoreId(UUID counterpartStoreId) {
        this.counterpartStoreId = counterpartStoreId;
    }

    public UUID getTransferRef() {
        return transferRef;
    }

    public void setTransferRef(UUID transferRef) {
        this.transferRef = transferRef;
    }

    public String getReference() {
        return reference;
    }

    public void setReference(String reference) {
        this.reference = reference;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }

    public OffsetDateTime getAt() {
        return at;
    }

    public void setAt(OffsetDateTime at) {
        this.at = at;
    }

    public UUID getByMembershipId() {
        return byMembershipId;
    }

    public void setByMembershipId(UUID byMembershipId) {
        this.byMembershipId = byMembershipId;
    }

    public static QueryBuilder<PartMovement> query(EntityManager em) {
        return new QueryBuilder<>(em, PartMovement.class);
    }
}
