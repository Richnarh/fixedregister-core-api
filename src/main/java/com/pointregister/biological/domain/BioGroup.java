package com.pointregister.biological.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** A group of biological assets (a flock, a herd, a pond, a crop or tree block) with its quantity and fair value (V65). */
@Entity
@Table(name = "bio_group")
public class BioGroup extends OrganisationRecord {
    public enum Kind { LIVESTOCK, POULTRY, FISH, CROP, TREE, OTHER }

    public enum Status { ACTIVE, CLOSED }

    public static final String _code = "code";
    @Column(name = "code", nullable = false)
    private String code;

    public static final String _name = "name";
    @Column(name = "name", nullable = false)
    private String name;

    public static final String _kind = "kind";
    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false)
    private Kind kind;

    public static final String _species = "species";
    @Column(name = "species")
    private String species;

    public static final String _unit = "unit";
    @Column(name = "unit", nullable = false)
    private String unit = "head";

    public static final String _branchId = "branchId";
    @Column(name = "branch_id", nullable = false)
    private UUID branchId;

    public static final String _locationId = "locationId";
    @Column(name = "location_id")
    private UUID locationId;

    public static final String _sectorCode = "sectorCode";
    @Column(name = "sector_code")
    private String sectorCode;

    public static final String _quantity = "quantity";
    @Column(name = "quantity", nullable = false)
    private BigDecimal quantity = BigDecimal.ZERO;

    public static final String _pricePerUnit = "pricePerUnit";
    @Column(name = "price_per_unit")
    private BigDecimal pricePerUnit;

    public static final String _costToSellPercent = "costToSellPercent";
    @Column(name = "cost_to_sell_percent")
    private BigDecimal costToSellPercent;

    public static final String _fairValue = "fairValue";
    @Column(name = "fair_value", nullable = false)
    private BigDecimal fairValue = BigDecimal.ZERO;

    public static final String _valuedOn = "valuedOn";
    @Column(name = "valued_on")
    private LocalDate valuedOn;

    public static final String _startedOn = "startedOn";
    @Column(name = "started_on", nullable = false)
    private LocalDate startedOn;

    public static final String _status = "status";
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private Status status = Status.ACTIVE;

    public static final String _note = "note";
    @Column(name = "note")
    private String note;

    public String getCode() {
        return code;
    }

    public void setCode(String code) {
        this.code = code;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public Kind getKind() {
        return kind;
    }

    public void setKind(Kind kind) {
        this.kind = kind;
    }

    public String getSpecies() {
        return species;
    }

    public void setSpecies(String species) {
        this.species = species;
    }

    public String getUnit() {
        return unit;
    }

    public void setUnit(String unit) {
        this.unit = unit;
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

    public String getSectorCode() {
        return sectorCode;
    }

    public void setSectorCode(String sectorCode) {
        this.sectorCode = sectorCode;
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

    public LocalDate getValuedOn() {
        return valuedOn;
    }

    public void setValuedOn(LocalDate valuedOn) {
        this.valuedOn = valuedOn;
    }

    public LocalDate getStartedOn() {
        return startedOn;
    }

    public void setStartedOn(LocalDate startedOn) {
        this.startedOn = startedOn;
    }

    public Status getStatus() {
        return status;
    }

    public void setStatus(Status status) {
        this.status = status;
    }

    public String getNote() {
        return note;
    }

    public void setNote(String note) {
        this.note = note;
    }

    public static QueryBuilder<BioGroup> query(EntityManager em) {
        return new QueryBuilder<>(em, BioGroup.class);
    }
}
