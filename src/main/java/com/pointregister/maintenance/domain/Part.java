package com.pointregister.maintenance.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;
import org.hibernate.annotations.ColumnTransformer;

import java.util.UUID;

/** A spare part of the catalogue. */
@Entity
@Table(name = "part")
public class Part extends OrganisationRecord {
    public static final String _partNumber = "partNumber";
    @Column(name = "part_number", nullable = false)
    private String partNumber;

    public static final String _name = "name";
    @Column(name = "name", nullable = false)
    private String name;

    public static final String _unit = "unit";
    @Column(name = "unit", nullable = false)
    private String unit = "each";

    public static final String _category = "category";
    @Column(name = "category")
    private String category;

    public static final String _compatible = "compatible";
    @ColumnTransformer(write = "?::jsonb")
    @Column(name = "compatible", columnDefinition = "jsonb", nullable = false)
    private String compatible = "{}";

    public static final String _preferredVendorId = "preferredVendorId";
    @Column(name = "preferred_vendor_id")
    private UUID preferredVendorId;

    public static final String _active = "active";
    @Column(name = "active", nullable = false)
    private boolean active = true;

    public String getPartNumber() {
        return partNumber;
    }

    public void setPartNumber(String partNumber) {
        this.partNumber = partNumber;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getUnit() {
        return unit;
    }

    public void setUnit(String unit) {
        this.unit = unit;
    }

    public String getCategory() {
        return category;
    }

    public void setCategory(String category) {
        this.category = category;
    }

    public String getCompatible() {
        return compatible;
    }

    public void setCompatible(String compatible) {
        this.compatible = compatible;
    }

    public UUID getPreferredVendorId() {
        return preferredVendorId;
    }

    public void setPreferredVendorId(UUID preferredVendorId) {
        this.preferredVendorId = preferredVendorId;
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }

    public static QueryBuilder<Part> query(EntityManager em) {
        return new QueryBuilder<>(em, Part.class);
    }
}
