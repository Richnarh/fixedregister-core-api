package com.pointregister.notification.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;
import org.hibernate.annotations.ColumnTransformer;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.UUID;

/** A date that must not pass unnoticed: an asset's tracked date field, a contract's end, a plan's due date. */
@Entity
@Table(name = "tracked_date")
public class TrackedDate extends OrganisationRecord {
    public enum Source { ASSET_FIELD, CONTRACT, PREVENTIVE }

    public enum Status { ACTIVE, RENEWED, CLOSED }

    public static final String _source = "source";
    @Enumerated(EnumType.STRING)
    @Column(name = "source")
    private Source source;

    public static final String _entityType = "entityType";
    @Column(name = "entity_type")
    private String entityType;

    public static final String _entityId = "entityId";
    @Column(name = "entity_id")
    private UUID entityId;

    public static final String _kind = "kind";
    @Column(name = "kind")
    private String kind;

    public static final String _label = "label";
    @Column(name = "label")
    private String label;

    public static final String _assetId = "assetId";
    @Column(name = "asset_id")
    private UUID assetId;

    public static final String _categoryId = "categoryId";
    @Column(name = "category_id")
    private UUID categoryId;

    public static final String _branchId = "branchId";
    @Column(name = "branch_id")
    private UUID branchId;

    public static final String _sectorCode = "sectorCode";
    @Column(name = "sector_code")
    private String sectorCode;

    public static final String _dueDate = "dueDate";
    @Column(name = "due_date")
    private LocalDate dueDate;

    public static final String _status = "status";
    @Enumerated(EnumType.STRING)
    @Column(name = "status")
    private Status status;

    public Source getSource() {
        return source;
    }

    public void setSource(Source source) {
        this.source = source;
    }

    public String getEntityType() {
        return entityType;
    }

    public void setEntityType(String entityType) {
        this.entityType = entityType;
    }

    public UUID getEntityId() {
        return entityId;
    }

    public void setEntityId(UUID entityId) {
        this.entityId = entityId;
    }

    public String getKind() {
        return kind;
    }

    public void setKind(String kind) {
        this.kind = kind;
    }

    public String getLabel() {
        return label;
    }

    public void setLabel(String label) {
        this.label = label;
    }

    public UUID getAssetId() {
        return assetId;
    }

    public void setAssetId(UUID assetId) {
        this.assetId = assetId;
    }

    public UUID getCategoryId() {
        return categoryId;
    }

    public void setCategoryId(UUID categoryId) {
        this.categoryId = categoryId;
    }

    public UUID getBranchId() {
        return branchId;
    }

    public void setBranchId(UUID branchId) {
        this.branchId = branchId;
    }

    public String getSectorCode() {
        return sectorCode;
    }

    public void setSectorCode(String sectorCode) {
        this.sectorCode = sectorCode;
    }

    public LocalDate getDueDate() {
        return dueDate;
    }

    public void setDueDate(LocalDate dueDate) {
        this.dueDate = dueDate;
    }

    public Status getStatus() {
        return status;
    }

    public void setStatus(Status status) {
        this.status = status;
    }

    public static QueryBuilder<TrackedDate> query(EntityManager em) {
        return new QueryBuilder<>(em, TrackedDate.class);
    }
}
