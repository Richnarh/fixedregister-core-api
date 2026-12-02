package com.pointregister.fleet.domain;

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

/** A driver of the organisation's vehicles: a member, or someone without an account, with the licence they hold. */
@Entity
@Table(name = "fleet_driver")
public class FleetDriver extends OrganisationRecord {
    public enum Status { ACTIVE, INACTIVE }

    public static final String _membershipId = "membershipId";
    @Column(name = "membership_id")
    private UUID membershipId;

    public static final String _fullName = "fullName";
    @Column(name = "full_name", nullable = false)
    private String fullName;

    public static final String _phone = "phone";
    @Column(name = "phone")
    private String phone;

    public static final String _branchId = "branchId";
    @Column(name = "branch_id", nullable = false)
    private UUID branchId;

    public static final String _licenceNumber = "licenceNumber";
    @Column(name = "licence_number", nullable = false)
    private String licenceNumber;

    public static final String _licenceClasses = "licenceClasses";
    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(name = "licence_classes", nullable = false, columnDefinition = "text[]")
    private List<String> licenceClasses = new ArrayList<>();

    public static final String _licenceExpiry = "licenceExpiry";
    @Column(name = "licence_expiry", nullable = false)
    private LocalDate licenceExpiry;

    public static final String _medicalExpiry = "medicalExpiry";
    @Column(name = "medical_expiry")
    private LocalDate medicalExpiry;

    public static final String _status = "status";
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private Status status = Status.ACTIVE;

    public static final String _notes = "notes";
    @Column(name = "notes")
    private String notes;

    public static final String _licenceAlertedFor = "licenceAlertedFor";
    @Column(name = "licence_alerted_for")
    private LocalDate licenceAlertedFor;

    public UUID getMembershipId() {
        return membershipId;
    }

    public void setMembershipId(UUID membershipId) {
        this.membershipId = membershipId;
    }

    public String getFullName() {
        return fullName;
    }

    public void setFullName(String fullName) {
        this.fullName = fullName;
    }

    public String getPhone() {
        return phone;
    }

    public void setPhone(String phone) {
        this.phone = phone;
    }

    public UUID getBranchId() {
        return branchId;
    }

    public void setBranchId(UUID branchId) {
        this.branchId = branchId;
    }

    public String getLicenceNumber() {
        return licenceNumber;
    }

    public void setLicenceNumber(String licenceNumber) {
        this.licenceNumber = licenceNumber;
    }

    public List<String> getLicenceClasses() {
        return licenceClasses;
    }

    public void setLicenceClasses(List<String> licenceClasses) {
        this.licenceClasses = licenceClasses;
    }

    public LocalDate getLicenceExpiry() {
        return licenceExpiry;
    }

    public void setLicenceExpiry(LocalDate licenceExpiry) {
        this.licenceExpiry = licenceExpiry;
    }

    public LocalDate getMedicalExpiry() {
        return medicalExpiry;
    }

    public void setMedicalExpiry(LocalDate medicalExpiry) {
        this.medicalExpiry = medicalExpiry;
    }

    public Status getStatus() {
        return status;
    }

    public void setStatus(Status status) {
        this.status = status;
    }

    public String getNotes() {
        return notes;
    }

    public void setNotes(String notes) {
        this.notes = notes;
    }

    public LocalDate getLicenceAlertedFor() {
        return licenceAlertedFor;
    }

    public void setLicenceAlertedFor(LocalDate licenceAlertedFor) {
        this.licenceAlertedFor = licenceAlertedFor;
    }

    public static QueryBuilder<FleetDriver> query(EntityManager em) {
        return new QueryBuilder<>(em, FleetDriver.class);
    }
}
