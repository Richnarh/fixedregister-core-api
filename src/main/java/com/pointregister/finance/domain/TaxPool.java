package com.pointregister.finance.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;

import java.util.UUID;

/** A GRA capital allowance pool: one per class (mining and petroleum: one per operation). */
@Entity
@Table(name = "tax_pool")
public class TaxPool extends OrganisationRecord {
    public static final String _graClass = "graClass";
    @Enumerated(EnumType.STRING)
    @Column(name = "gra_class", nullable = false)
    private AssetBook.GraClass graClass;

    public static final String _operation = "operation";
    @Column(name = "operation")
    private String operation;

    public static final String _name = "name";
    @Column(name = "name", nullable = false)
    private String name;

    public AssetBook.GraClass getGraClass() {
        return graClass;
    }

    public void setGraClass(AssetBook.GraClass graClass) {
        this.graClass = graClass;
    }

    public String getOperation() {
        return operation;
    }

    public void setOperation(String operation) {
        this.operation = operation;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public static QueryBuilder<TaxPool> query(EntityManager em) {
        return new QueryBuilder<>(em, TaxPool.class);
    }
}
