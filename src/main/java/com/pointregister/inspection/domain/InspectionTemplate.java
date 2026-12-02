package com.pointregister.inspection.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;
import org.hibernate.annotations.ColumnTransformer;

import java.util.UUID;

/** A checklist: the items an inspection of its kind checks (V62). */
@Entity
@Table(name = "inspection_template")
public class InspectionTemplate extends OrganisationRecord {
    public static final String _name = "name";
    @Column(name = "name", nullable = false)
    private String name;

    public static final String _kind = "kind";
    @Column(name = "kind", nullable = false)
    private String kind;

    public static final String _sectorCode = "sectorCode";
    @Column(name = "sector_code")
    private String sectorCode;

    public static final String _categoryId = "categoryId";
    @Column(name = "category_id")
    private UUID categoryId;

    public static final String _items = "items";
    @ColumnTransformer(write = "?::jsonb")
    @Column(name = "items", columnDefinition = "jsonb", nullable = false)
    private String items;

    public static final String _active = "active";
    @Column(name = "active", nullable = false)
    private boolean active = true;

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getKind() {
        return kind;
    }

    public void setKind(String kind) {
        this.kind = kind;
    }

    public String getSectorCode() {
        return sectorCode;
    }

    public void setSectorCode(String sectorCode) {
        this.sectorCode = sectorCode;
    }

    public UUID getCategoryId() {
        return categoryId;
    }

    public void setCategoryId(UUID categoryId) {
        this.categoryId = categoryId;
    }

    public String getItems() {
        return items;
    }

    public void setItems(String items) {
        this.items = items;
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }

    public static QueryBuilder<InspectionTemplate> query(EntityManager em) {
        return new QueryBuilder<>(em, InspectionTemplate.class);
    }
}
