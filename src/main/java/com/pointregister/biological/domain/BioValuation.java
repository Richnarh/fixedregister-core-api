package com.pointregister.biological.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** A valuation of a group at fair value less costs to sell, and the gain or loss since the last (V65). */
@Entity
@Table(name = "bio_valuation")
public class BioValuation extends OrganisationRecord {
    public static final String _groupId = "groupId";
    @Column(name = "group_id", nullable = false)
    private UUID groupId;

    public static final String _valuedOn = "valuedOn";
    @Column(name = "valued_on", nullable = false)
    private LocalDate valuedOn;

    public static final String _quantity = "quantity";
    @Column(name = "quantity", nullable = false)
    private BigDecimal quantity;

    public static final String _pricePerUnit = "pricePerUnit";
    @Column(name = "price_per_unit", nullable = false)
    private BigDecimal pricePerUnit;

    public static final String _costToSellPercent = "costToSellPercent";
    @Column(name = "cost_to_sell_percent", nullable = false)
    private BigDecimal costToSellPercent = BigDecimal.ZERO;

    public static final String _fairValue = "fairValue";
    @Column(name = "fair_value", nullable = false)
    private BigDecimal fairValue;

    public static final String _previousValue = "previousValue";
    @Column(name = "previous_value", nullable = false)
    private BigDecimal previousValue;

    public static final String _gainLoss = "gainLoss";
    @Column(name = "gain_loss", nullable = false)
    private BigDecimal gainLoss;

    public static final String _source = "source";
    @Column(name = "source")
    private String source;

    public static final String _note = "note";
    @Column(name = "note")
    private String note;

    public static final String _byMembershipId = "byMembershipId";
    @Column(name = "by_membership_id")
    private UUID byMembershipId;

    public UUID getGroupId() {
        return groupId;
    }

    public void setGroupId(UUID groupId) {
        this.groupId = groupId;
    }

    public LocalDate getValuedOn() {
        return valuedOn;
    }

    public void setValuedOn(LocalDate valuedOn) {
        this.valuedOn = valuedOn;
    }

    public BigDecimal getQuantity() {
        return quantity;
    }

    public void setQuantity(BigDecimal quantity) {
        this.quantity = quantity;
    }

    public BigDecimal getPricePerUnit() {
        return pricePerUnit;
    }

    public void setPricePerUnit(BigDecimal pricePerUnit) {
        this.pricePerUnit = pricePerUnit;
    }

    public BigDecimal getCostToSellPercent() {
        return costToSellPercent;
    }

    public void setCostToSellPercent(BigDecimal costToSellPercent) {
        this.costToSellPercent = costToSellPercent;
    }

    public BigDecimal getFairValue() {
        return fairValue;
    }

    public void setFairValue(BigDecimal fairValue) {
        this.fairValue = fairValue;
    }

    public BigDecimal getPreviousValue() {
        return previousValue;
    }

    public void setPreviousValue(BigDecimal previousValue) {
        this.previousValue = previousValue;
    }

    public BigDecimal getGainLoss() {
        return gainLoss;
    }

    public void setGainLoss(BigDecimal gainLoss) {
        this.gainLoss = gainLoss;
    }

    public String getSource() {
        return source;
    }

    public void setSource(String source) {
        this.source = source;
    }

    public String getNote() {
        return note;
    }

    public void setNote(String note) {
        this.note = note;
    }

    public UUID getByMembershipId() {
        return byMembershipId;
    }

    public void setByMembershipId(UUID byMembershipId) {
        this.byMembershipId = byMembershipId;
    }

    public static QueryBuilder<BioValuation> query(EntityManager em) {
        return new QueryBuilder<>(em, BioValuation.class);
    }
}
