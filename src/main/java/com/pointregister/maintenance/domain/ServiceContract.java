package com.pointregister.maintenance.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;
import org.hibernate.annotations.ColumnTransformer;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** A vendor's service contract: what it covers, its dates and its service-level targets. */
@Entity
@Table(name = "service_contract")
public class ServiceContract extends OrganisationRecord {
    public static final String _vendorId = "vendorId";
    @Column(name = "vendor_id", nullable = false)
    private UUID vendorId;

    public static final String _number = "number";
    @Column(name = "number", nullable = false)
    private String number;

    public static final String _scope = "scope";
    @ColumnTransformer(write = "?::jsonb")
    @Column(name = "scope", columnDefinition = "jsonb", nullable = false)
    private String scope = "{}";

    public static final String _startDate = "startDate";
    @Column(name = "start_date", nullable = false)
    private LocalDate startDate;

    public static final String _endDate = "endDate";
    @Column(name = "end_date", nullable = false)
    private LocalDate endDate;

    public static final String _value = "value";
    @Column(name = "value")
    private BigDecimal value;

    public static final String _currency = "currency";
    @Column(name = "currency", nullable = false)
    private String currency = "GHS";

    public static final String _paymentTerms = "paymentTerms";
    @Column(name = "payment_terms")
    private String paymentTerms;

    public static final String _visitsPerYear = "visitsPerYear";
    @Column(name = "visits_per_year")
    private Integer visitsPerYear;

    public static final String _targets = "targets";
    @ColumnTransformer(write = "?::jsonb")
    @Column(name = "targets", columnDefinition = "jsonb", nullable = false)
    private String targets = "{}";

    public static final String _partsIncluded = "partsIncluded";
    @Column(name = "parts_included", nullable = false)
    private boolean partsIncluded;

    public static final String _notes = "notes";
    @Column(name = "notes")
    private String notes;

    public static final String _active = "active";
    @Column(name = "active", nullable = false)
    private boolean active = true;

    public UUID getVendorId() {
        return vendorId;
    }

    public void setVendorId(UUID vendorId) {
        this.vendorId = vendorId;
    }

    public String getNumber() {
        return number;
    }

    public void setNumber(String number) {
        this.number = number;
    }

    public String getScope() {
        return scope;
    }

    public void setScope(String scope) {
        this.scope = scope;
    }

    public LocalDate getStartDate() {
        return startDate;
    }

    public void setStartDate(LocalDate startDate) {
        this.startDate = startDate;
    }

    public LocalDate getEndDate() {
        return endDate;
    }

    public void setEndDate(LocalDate endDate) {
        this.endDate = endDate;
    }

    public BigDecimal getValue() {
        return value;
    }

    public void setValue(BigDecimal value) {
        this.value = value;
    }

    public String getCurrency() {
        return currency;
    }

    public void setCurrency(String currency) {
        this.currency = currency;
    }

    public String getPaymentTerms() {
        return paymentTerms;
    }

    public void setPaymentTerms(String paymentTerms) {
        this.paymentTerms = paymentTerms;
    }

    public Integer getVisitsPerYear() {
        return visitsPerYear;
    }

    public void setVisitsPerYear(Integer visitsPerYear) {
        this.visitsPerYear = visitsPerYear;
    }

    public String getTargets() {
        return targets;
    }

    public void setTargets(String targets) {
        this.targets = targets;
    }

    public boolean isPartsIncluded() {
        return partsIncluded;
    }

    public void setPartsIncluded(boolean partsIncluded) {
        this.partsIncluded = partsIncluded;
    }

    public String getNotes() {
        return notes;
    }

    public void setNotes(String notes) {
        this.notes = notes;
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }

    public static QueryBuilder<ServiceContract> query(EntityManager em) {
        return new QueryBuilder<>(em, ServiceContract.class);
    }
}
