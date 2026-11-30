package com.pointregister.reference.domain;

import com.pointregister.entities.BaseModel;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Table;

/** A permission code such as {@code BRANCH_MANAGE} (seeded by V8). */
@Entity
@Table(name = "permission")
public class Permission extends BaseModel {
    public static final String _code = "code";
    @Column(name = "code", nullable = false, unique = true)
    private String code;

    @Column(name = "description", nullable = false)
    private String description;

    public String getCode() {
        return code;
    }

    public void setCode(String code) {
        this.code = code;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public static QueryBuilder<Permission> query(EntityManager em) {
        return new QueryBuilder<>(em, Permission.class);
    }
}
