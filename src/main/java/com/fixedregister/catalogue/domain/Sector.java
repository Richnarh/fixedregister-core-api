package com.fixedregister.catalogue.domain;

import com.fixedregister.entities.BaseModel;
import com.fixedregister.factory.QueryBuilder;
import jakarta.persistence.*;

import java.util.UUID;

/** A sector of the catalogue (Education, General Business, ...), seeded by V19. Read only for the app. */
@Entity
@Table(name = "sector")
public class Sector extends BaseModel {
    public static final String _code = "code";
    @Column(name = "code", nullable = false)
    private String code;

    public static final String _name = "name";
    @Column(name = "name", nullable = false)
    private String name;

    public static final String _description = "description";
    @Column(name = "description", nullable = false)
    private String description;

    public static final String _monthlyPrice = "monthlyPrice";
    @Column(name = "monthly_price", precision = 12, scale = 2)
    private java.math.BigDecimal monthlyPrice;

    public static final String _currency = "currency";
    @Column(name = "currency", nullable = false)
    private String currency;

    public static final String _trialDays = "trialDays";
    @Column(name = "trial_days", nullable = false)
    private int trialDays;

    public static final String _sortOrder = "sortOrder";
    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    public static final String _active = "active";
    @Column(name = "is_active", nullable = false)
    private boolean active;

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

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public java.math.BigDecimal getMonthlyPrice() {
        return monthlyPrice;
    }

    public void setMonthlyPrice(java.math.BigDecimal monthlyPrice) {
        this.monthlyPrice = monthlyPrice;
    }

    public String getCurrency() {
        return currency;
    }

    public void setCurrency(String currency) {
        this.currency = currency;
    }

    public int getTrialDays() {
        return trialDays;
    }

    public void setTrialDays(int trialDays) {
        this.trialDays = trialDays;
    }

    public int getSortOrder() {
        return sortOrder;
    }

    public void setSortOrder(int sortOrder) {
        this.sortOrder = sortOrder;
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }

    public static QueryBuilder<Sector> query(EntityManager em) {
        return new QueryBuilder<>(em, Sector.class);
    }
}
