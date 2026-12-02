package com.pointregister.site.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;

import java.math.BigDecimal;
import java.util.UUID;

/** A third-party site where assets are placed: a customer outlet, a customer site, customer premises (V64). */
@Entity
@Table(name = "customer_site")
public class CustomerSite extends OrganisationRecord {
    public enum Status { ACTIVE, CLOSED }

    public static final String _code = "code";
    @Column(name = "code", nullable = false)
    private String code;

    public static final String _name = "name";
    @Column(name = "name", nullable = false)
    private String name;

    public static final String _thirdPartyId = "thirdPartyId";
    @Column(name = "third_party_id")
    private UUID thirdPartyId;

    public static final String _branchId = "branchId";
    @Column(name = "branch_id", nullable = false)
    private UUID branchId;

    public static final String _sectorCode = "sectorCode";
    @Column(name = "sector_code")
    private String sectorCode;

    public static final String _address = "address";
    @Column(name = "address")
    private String address;

    public static final String _contactName = "contactName";
    @Column(name = "contact_name")
    private String contactName;

    public static final String _contactPhone = "contactPhone";
    @Column(name = "contact_phone")
    private String contactPhone;

    public static final String _lat = "lat";
    @Column(name = "lat")
    private BigDecimal lat;

    public static final String _lng = "lng";
    @Column(name = "lng")
    private BigDecimal lng;

    public static final String _featureId = "featureId";
    @Column(name = "feature_id")
    private UUID featureId;

    public static final String _status = "status";
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private Status status = Status.ACTIVE;

    public static final String _note = "note";
    @Column(name = "note")
    private String note;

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

    public UUID getThirdPartyId() {
        return thirdPartyId;
    }

    public void setThirdPartyId(UUID thirdPartyId) {
        this.thirdPartyId = thirdPartyId;
    }

    public UUID getBranchId() {
        return branchId;
    }

    public void setBranchId(UUID branchId) {
        this.branchId = branchId;
    }

    public String getSectorCode() {
        return sectorCode;
    }

    public void setSectorCode(String sectorCode) {
        this.sectorCode = sectorCode;
    }

    public String getAddress() {
        return address;
    }

    public void setAddress(String address) {
        this.address = address;
    }

    public String getContactName() {
        return contactName;
    }

    public void setContactName(String contactName) {
        this.contactName = contactName;
    }

    public String getContactPhone() {
        return contactPhone;
    }

    public void setContactPhone(String contactPhone) {
        this.contactPhone = contactPhone;
    }

    public BigDecimal getLat() {
        return lat;
    }

    public void setLat(BigDecimal lat) {
        this.lat = lat;
    }

    public BigDecimal getLng() {
        return lng;
    }

    public void setLng(BigDecimal lng) {
        this.lng = lng;
    }

    public UUID getFeatureId() {
        return featureId;
    }

    public void setFeatureId(UUID featureId) {
        this.featureId = featureId;
    }

    public Status getStatus() {
        return status;
    }

    public void setStatus(Status status) {
        this.status = status;
    }

    public String getNote() {
        return note;
    }

    public void setNote(String note) {
        this.note = note;
    }

    public static QueryBuilder<CustomerSite> query(EntityManager em) {
        return new QueryBuilder<>(em, CustomerSite.class);
    }
}
