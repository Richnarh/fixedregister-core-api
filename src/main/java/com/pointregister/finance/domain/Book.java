package com.pointregister.finance.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;

import java.util.UUID;

/** One of the organisation's two books. */
@Entity
@Table(name = "book")
public class Book extends OrganisationRecord {
    public enum Type { ACCOUNTING, TAX }

    public static final String _type = "type";
    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false)
    private Type type;

    public static final String _name = "name";
    @Column(name = "name", nullable = false)
    private String name;

    public static final String _active = "active";
    @Column(name = "active", nullable = false)
    private boolean active = true;

    public Type getType() {
        return type;
    }

    public void setType(Type type) {
        this.type = type;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }

    public static QueryBuilder<Book> query(EntityManager em) {
        return new QueryBuilder<>(em, Book.class);
    }
}
