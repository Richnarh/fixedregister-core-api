package com.pointregister.finance.domain;

import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * A GRA capital allowance rate of a class, valid from a date (global reference data, read only: a change in the law is
 * a new row, not a code change). Not a tenant table.
 */
@Entity
@Table(name = "gra_class_rate")
public class GraClassRate {
    public enum Method { REDUCING_BALANCE, STRAIGHT_LINE, USEFUL_LIFE }

    public static final String _id = "id";
    @Id
    @Column(name = "id")
    private UUID id;

    public static final String _graClass = "graClass";
    @Enumerated(EnumType.STRING)
    @Column(name = "gra_class", nullable = false)
    private AssetBook.GraClass graClass;

    public static final String _description = "description";
    @Column(name = "description", nullable = false)
    private String description;

    public static final String _rate = "rate";
    @Column(name = "rate")
    private BigDecimal rate;

    public static final String _method = "method";
    @Enumerated(EnumType.STRING)
    @Column(name = "method", nullable = false)
    private Method method;

    public static final String _pooled = "pooled";
    @Column(name = "pooled", nullable = false)
    private boolean pooled;

    public static final String _validFrom = "validFrom";
    @Column(name = "valid_from", nullable = false)
    private LocalDate validFrom;

    public static final String _validTo = "validTo";
    @Column(name = "valid_to")
    private LocalDate validTo;

    public UUID getId() {
        return id;
    }

    public AssetBook.GraClass getGraClass() {
        return graClass;
    }

    public String getDescription() {
        return description;
    }

    public BigDecimal getRate() {
        return rate;
    }

    public Method getMethod() {
        return method;
    }

    public boolean isPooled() {
        return pooled;
    }

    public LocalDate getValidFrom() {
        return validFrom;
    }

    public LocalDate getValidTo() {
        return validTo;
    }

    public static QueryBuilder<GraClassRate> query(EntityManager em) {
        return new QueryBuilder<>(em, GraClassRate.class);
    }
}
