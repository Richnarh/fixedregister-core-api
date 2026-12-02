package com.pointregister.realestate.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** The lease of a unit: the tenant, the term and the rent; the hash of the tenant link (the link itself is shown once). */
@Entity
@Table(name = "re_lease")
public class ReLease extends OrganisationRecord {
    public enum RentPeriod { MONTHLY, QUARTERLY, YEARLY }

    public enum Status { ACTIVE, ENDED }

    public static final String _locationId = "locationId";
    @Column(name = "location_id", nullable = false)
    private UUID locationId;

    public static final String _tenantName = "tenantName";
    @Column(name = "tenant_name", nullable = false)
    private String tenantName;

    public static final String _tenantPhone = "tenantPhone";
    @Column(name = "tenant_phone")
    private String tenantPhone;

    public static final String _tenantEmail = "tenantEmail";
    @Column(name = "tenant_email")
    private String tenantEmail;

    public static final String _startsOn = "startsOn";
    @Column(name = "starts_on", nullable = false)
    private LocalDate startsOn;

    public static final String _endsOn = "endsOn";
    @Column(name = "ends_on", nullable = false)
    private LocalDate endsOn;

    public static final String _rentAmount = "rentAmount";
    @Column(name = "rent_amount", nullable = false)
    private BigDecimal rentAmount;

    public static final String _rentPeriod = "rentPeriod";
    @Enumerated(EnumType.STRING)
    @Column(name = "rent_period", nullable = false)
    private RentPeriod rentPeriod = RentPeriod.MONTHLY;

    public static final String _currency = "currency";
    @Column(name = "currency", nullable = false)
    private String currency = "GHS";

    public static final String _deposit = "deposit";
    @Column(name = "deposit")
    private BigDecimal deposit;

    public static final String _status = "status";
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private Status status = Status.ACTIVE;

    public static final String _endedOn = "endedOn";
    @Column(name = "ended_on")
    private LocalDate endedOn;

    public static final String _notes = "notes";
    @Column(name = "notes")
    private String notes;

    public static final String _tenantTokenHash = "tenantTokenHash";
    @Column(name = "tenant_token_hash")
    private String tenantTokenHash;

    public static final String _tenantLinkAt = "tenantLinkAt";
    @Column(name = "tenant_link_at")
    private OffsetDateTime tenantLinkAt;

    public static final String _alertedFor = "alertedFor";
    @Column(name = "alerted_for")
    private LocalDate alertedFor;

    public UUID getLocationId() {
        return locationId;
    }

    public void setLocationId(UUID locationId) {
        this.locationId = locationId;
    }

    public String getTenantName() {
        return tenantName;
    }

    public void setTenantName(String tenantName) {
        this.tenantName = tenantName;
    }

    public String getTenantPhone() {
        return tenantPhone;
    }

    public void setTenantPhone(String tenantPhone) {
        this.tenantPhone = tenantPhone;
    }

    public String getTenantEmail() {
        return tenantEmail;
    }

    public void setTenantEmail(String tenantEmail) {
        this.tenantEmail = tenantEmail;
    }

    public LocalDate getStartsOn() {
        return startsOn;
    }

    public void setStartsOn(LocalDate startsOn) {
        this.startsOn = startsOn;
    }

    public LocalDate getEndsOn() {
        return endsOn;
    }

    public void setEndsOn(LocalDate endsOn) {
        this.endsOn = endsOn;
    }

    public BigDecimal getRentAmount() {
        return rentAmount;
    }

    public void setRentAmount(BigDecimal rentAmount) {
        this.rentAmount = rentAmount;
    }

    public RentPeriod getRentPeriod() {
        return rentPeriod;
    }

    public void setRentPeriod(RentPeriod rentPeriod) {
        this.rentPeriod = rentPeriod;
    }

    public String getCurrency() {
        return currency;
    }

    public void setCurrency(String currency) {
        this.currency = currency;
    }

    public BigDecimal getDeposit() {
        return deposit;
    }

    public void setDeposit(BigDecimal deposit) {
        this.deposit = deposit;
    }

    public Status getStatus() {
        return status;
    }

    public void setStatus(Status status) {
        this.status = status;
    }

    public LocalDate getEndedOn() {
        return endedOn;
    }

    public void setEndedOn(LocalDate endedOn) {
        this.endedOn = endedOn;
    }

    public String getNotes() {
        return notes;
    }

    public void setNotes(String notes) {
        this.notes = notes;
    }

    public String getTenantTokenHash() {
        return tenantTokenHash;
    }

    public void setTenantTokenHash(String tenantTokenHash) {
        this.tenantTokenHash = tenantTokenHash;
    }

    public OffsetDateTime getTenantLinkAt() {
        return tenantLinkAt;
    }

    public void setTenantLinkAt(OffsetDateTime tenantLinkAt) {
        this.tenantLinkAt = tenantLinkAt;
    }

    public LocalDate getAlertedFor() {
        return alertedFor;
    }

    public void setAlertedFor(LocalDate alertedFor) {
        this.alertedFor = alertedFor;
    }

    public static QueryBuilder<ReLease> query(EntityManager em) {
        return new QueryBuilder<>(em, ReLease.class);
    }
}
