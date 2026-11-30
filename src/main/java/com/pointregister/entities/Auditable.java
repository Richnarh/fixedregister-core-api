package com.pointregister.entities;

import com.pointregister.utils.AppTime;
import jakarta.persistence.Column;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.MappedSuperclass;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import org.springframework.data.annotation.CreatedBy;
import org.springframework.data.annotation.LastModifiedBy;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.OffsetDateTime;

/**
 * The four audit columns every table carries.
 * <p>
 * {@code created_by} / {@code updated_by} are filled by Spring Data's {@link AuditingEntityListener} from
 * {@link com.pointregister.config.Auditor}: the signed-in person's email, never their user id. Nothing is filled in when
 * nobody is signed in, so a value the code set itself (for example {@code "customer"} on a public link) is kept.
 * <p>
 * {@code created_at} / {@code updated_at} are stamped here rather than by {@code @CreatedDate}, so a row that
 * already has a {@code created_at} (seeders, imports) keeps it.
 */
@MappedSuperclass
@EntityListeners(AuditingEntityListener.class)
public abstract class Auditable {
    public static final String _createdBy = "createdBy";
    @CreatedBy
    @Column(name = "created_by")
    private String createdBy;

    public static final String _createdAt = "createdAt";
    @Column(name = "created_at", updatable = false)
    private OffsetDateTime createdAt;

    public static final String _updatedBy = "updatedBy";
    @LastModifiedBy
    @Column(name = "updated_by")
    private String updatedBy;

    public static final String _updatedAt = "updatedAt";
    @Column(name = "updated_at")
    private OffsetDateTime updatedAt;

    @PrePersist
    protected void stampCreated() {
        OffsetDateTime now = AppTime.now();
        if (createdAt == null) createdAt = now;
        updatedAt = now;
    }

    @PreUpdate
    protected void stampUpdated() {
        updatedAt = AppTime.now();
    }

    public String getCreatedBy() {
        return createdBy;
    }

    public void setCreatedBy(String createdBy) {
        this.createdBy = createdBy;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(OffsetDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public String getUpdatedBy() {
        return updatedBy;
    }

    public void setUpdatedBy(String updatedBy) {
        this.updatedBy = updatedBy;
    }

    public OffsetDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(OffsetDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }
}
