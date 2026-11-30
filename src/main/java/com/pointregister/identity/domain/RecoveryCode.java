package com.pointregister.identity.domain;

import com.pointregister.entities.BaseModel;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

/** A single-use recovery code (10 per person), stored as a hash; shown to the person once. */
@Entity
@Table(name = "recovery_code")
public class RecoveryCode extends BaseModel {
    public static final String _userId = "userId";
    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    public static final String _codeHash = "codeHash";
    @Column(name = "code_hash", nullable = false)
    private String codeHash;

    public static final String _usedAt = "usedAt";
    @Column(name = "used_at")
    private OffsetDateTime usedAt;

    public UUID getUserId() {
        return userId;
    }

    public void setUserId(UUID userId) {
        this.userId = userId;
    }

    public String getCodeHash() {
        return codeHash;
    }

    public void setCodeHash(String codeHash) {
        this.codeHash = codeHash;
    }

    public OffsetDateTime getUsedAt() {
        return usedAt;
    }

    public void setUsedAt(OffsetDateTime usedAt) {
        this.usedAt = usedAt;
    }

    public static QueryBuilder<RecoveryCode> query(EntityManager em) {
        return new QueryBuilder<>(em, RecoveryCode.class);
    }
}
