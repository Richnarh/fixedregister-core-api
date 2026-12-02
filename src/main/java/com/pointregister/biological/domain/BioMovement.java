package com.pointregister.biological.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** A change of a group's quantity: a birth, a purchase, a death, a sale, a transfer ... (V65). */
@Entity
@Table(name = "bio_movement")
public class BioMovement extends OrganisationRecord {
    public enum Kind { OPENING, BIRTH, PURCHASE, DEATH, SALE, CULL, TRANSFER_IN, TRANSFER_OUT, HARVEST, COUNT_ADJUST }

    public static final String _groupId = "groupId";
    @Column(name = "group_id", nullable = false)
    private UUID groupId;

    public static final String _kind = "kind";
    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false)
    private Kind kind;

    public static final String _quantity = "quantity";
    @Column(name = "quantity", nullable = false)
    private BigDecimal quantity;

    public static final String _movedOn = "movedOn";
    @Column(name = "moved_on", nullable = false)
    private LocalDate movedOn;

    public static final String _unitPrice = "unitPrice";
    @Column(name = "unit_price")
    private BigDecimal unitPrice;

    public static final String _amount = "amount";
    @Column(name = "amount")
    private BigDecimal amount;

    public static final String _counterparty = "counterparty";
    @Column(name = "counterparty")
    private String counterparty;

    public static final String _reason = "reason";
    @Column(name = "reason")
    private String reason;

    public static final String _counterpartGroupId = "counterpartGroupId";
    @Column(name = "counterpart_group_id")
    private UUID counterpartGroupId;

    public static final String _quantityAfter = "quantityAfter";
    @Column(name = "quantity_after", nullable = false)
    private BigDecimal quantityAfter;

    public static final String _byMembershipId = "byMembershipId";
    @Column(name = "by_membership_id")
    private UUID byMembershipId;

    public UUID getGroupId() {
        return groupId;
    }

    public void setGroupId(UUID groupId) {
        this.groupId = groupId;
    }

    public Kind getKind() {
        return kind;
    }

    public void setKind(Kind kind) {
        this.kind = kind;
    }

    public BigDecimal getQuantity() {
        return quantity;
    }

    public void setQuantity(BigDecimal quantity) {
        this.quantity = quantity;
    }

    public LocalDate getMovedOn() {
        return movedOn;
    }

    public void setMovedOn(LocalDate movedOn) {
        this.movedOn = movedOn;
    }

    public BigDecimal getUnitPrice() {
        return unitPrice;
    }

    public void setUnitPrice(BigDecimal unitPrice) {
        this.unitPrice = unitPrice;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public void setAmount(BigDecimal amount) {
        this.amount = amount;
    }

    public String getCounterparty() {
        return counterparty;
    }

    public void setCounterparty(String counterparty) {
        this.counterparty = counterparty;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }

    public UUID getCounterpartGroupId() {
        return counterpartGroupId;
    }

    public void setCounterpartGroupId(UUID counterpartGroupId) {
        this.counterpartGroupId = counterpartGroupId;
    }

    public BigDecimal getQuantityAfter() {
        return quantityAfter;
    }

    public void setQuantityAfter(BigDecimal quantityAfter) {
        this.quantityAfter = quantityAfter;
    }

    public UUID getByMembershipId() {
        return byMembershipId;
    }

    public void setByMembershipId(UUID byMembershipId) {
        this.byMembershipId = byMembershipId;
    }

    public static QueryBuilder<BioMovement> query(EntityManager em) {
        return new QueryBuilder<>(em, BioMovement.class);
    }
}
