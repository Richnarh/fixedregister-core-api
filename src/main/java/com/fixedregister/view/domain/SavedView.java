package com.fixedregister.view.domain;

import com.fixedregister.entities.OrganisationRecord;
import com.fixedregister.factory.QueryBuilder;
import jakarta.persistence.*;
import org.hibernate.annotations.ColumnTransformer;

import java.util.UUID;

/** A member's named search of the asset list, with columns and sort; {@code shared} lists it for the organisation. */
@Entity
@Table(name = "saved_view")
public class SavedView extends OrganisationRecord {

    public static final String _ownerMembershipId = "ownerMembershipId";
    @Column(name = "owner_membership_id", nullable = false, updatable = false)
    private UUID ownerMembershipId;

    public static final String _name = "name";
    @Column(name = "name", nullable = false)
    private String name;

    public static final String _shared = "shared";
    @Column(name = "shared", nullable = false)
    private boolean shared;

    /** The search filter as JSON (an {@code AssetFilter}). */
    @Column(name = "filters", nullable = false, columnDefinition = "jsonb")
    @ColumnTransformer(write = "?::jsonb")
    private String filters = "{}";

    /** The column keys to show, as a JSON array. */
    @Column(name = "columns", nullable = false, columnDefinition = "jsonb")
    @ColumnTransformer(write = "?::jsonb")
    private String columns = "[]";

    @Column(name = "sort")
    private String sort;

    @Column(name = "descending", nullable = false)
    private boolean descending;

    public UUID getOwnerMembershipId() {
        return ownerMembershipId;
    }

    public void setOwnerMembershipId(UUID ownerMembershipId) {
        this.ownerMembershipId = ownerMembershipId;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public boolean isShared() {
        return shared;
    }

    public void setShared(boolean shared) {
        this.shared = shared;
    }

    public String getFilters() {
        return filters;
    }

    public void setFilters(String filters) {
        this.filters = filters;
    }

    public String getColumns() {
        return columns;
    }

    public void setColumns(String columns) {
        this.columns = columns;
    }

    public String getSort() {
        return sort;
    }

    public void setSort(String sort) {
        this.sort = sort;
    }

    public boolean isDescending() {
        return descending;
    }

    public void setDescending(boolean descending) {
        this.descending = descending;
    }

    public static QueryBuilder<SavedView> query(EntityManager em) {
        return new QueryBuilder<>(em, SavedView.class);
    }
}
