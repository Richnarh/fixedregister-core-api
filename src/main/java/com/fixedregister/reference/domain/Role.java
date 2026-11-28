package com.fixedregister.reference.domain;

import com.fixedregister.entities.BaseModel;
import com.fixedregister.factory.QueryBuilder;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Table;

/** A role a membership carries (7 system roles in Phase 1, seeded by V8). */
@Entity
@Table(name = "role")
public class Role extends BaseModel {
    public static final String OWNER = "OWNER";
    public static final String ADMIN = "ADMIN";

    public static final String _code = "code";
    @Column(name = "code", nullable = false, unique = true)
    private String code;

    public static final String _name = "name";
    @Column(name = "name", nullable = false)
    private String name;

    @Column(name = "is_system", nullable = false)
    private boolean system = true;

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

    public boolean isSystem() {
        return system;
    }

    public void setSystem(boolean system) {
        this.system = system;
    }

    public static QueryBuilder<Role> query(EntityManager em) {
        return new QueryBuilder<>(em, Role.class);
    }
}
