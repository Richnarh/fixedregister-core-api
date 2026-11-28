package com.fixedregister.reference.domain;

import com.fixedregister.entities.BaseModel;
import com.fixedregister.factory.QueryBuilder;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Table;

/** One of the 16 regions of Ghana (seeded by V8). */
@Entity
@Table(name = "region")
public class Region extends BaseModel {
    public static final String _code = "code";
    @Column(name = "code", nullable = false, unique = true)
    private String code;

    public static final String _name = "name";
    @Column(name = "name", nullable = false)
    private String name;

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

    public static QueryBuilder<Region> query(EntityManager em) {
        return new QueryBuilder<>(em, Region.class);
    }
}
