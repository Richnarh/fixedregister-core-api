package com.pointregister.entities;

import com.pointregister.utils.JavaUtils;
import jakarta.persistence.*;

import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.UUID;

/**
 * The base of every entity: a UUID v7 id generated in Java, an optimistic-lock {@code version} and a soft-delete
 * {@code deleted_at}. Timestamps and created_by/updated_by come from {@link Auditable}.
 * <p>
 * The id is assigned on construction-less persist (see {@link #assignId()}) or up front with {@link #ensureId()},
 * for example when a row must be referenced before it is saved (sign-up sets the new organisation as the tenant).
 */
@MappedSuperclass
public abstract class BaseModel extends Auditable {

    public static final String _id = "id";
    @Id
    @Basic(optional = false)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    public static final String _version = "version";
    @Version
    @Column(name = "version", nullable = false)
    private long version;

    public static final String _deletedAt = "deletedAt";
    @Column(name = "deleted_at")
    private OffsetDateTime deletedAt;

    @PrePersist
    protected void assignId() {
        ensureId();
    }

    /** Gives the entity its id now if it has none, and returns it. */
    public UUID ensureId() {
        if (this.id == null) {
            this.id = JavaUtils.genId();
        }
        return this.id;
    }

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public long getVersion() {
        return version;
    }

    public void setVersion(long version) {
        this.version = version;
    }

    public OffsetDateTime getDeletedAt() {
        return deletedAt;
    }

    public void setDeletedAt(OffsetDateTime deletedAt) {
        this.deletedAt = deletedAt;
    }

    public boolean isDeleted() {
        return deletedAt != null;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        BaseModel that = (BaseModel) o;
        return id != null && Objects.equals(id, that.id);
    }

    @Override
    public int hashCode() {
        int hash = 9;
        hash = 91 * hash + Objects.hashCode(this.id);
        return hash;
    }
}
