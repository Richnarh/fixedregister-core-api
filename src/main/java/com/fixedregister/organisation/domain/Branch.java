package com.fixedregister.organisation.domain;

import com.fixedregister.entities.OrganisationRecord;
import com.fixedregister.factory.QueryBuilder;
import jakarta.persistence.*;
import org.hibernate.annotations.ColumnTransformer;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * A node of the organisation's branch tree. {@code path} is an ltree of labels from the root, e.g. {@code b1.b4.b9},
 * so a subtree is {@code path <@ :path} and the breadcrumbs are {@code path @> :path}. Depth is capped at 5.
 */
@Entity
@Table(name = "branch")
public class Branch extends OrganisationRecord {
    public static final int MAX_DEPTH = 5;

    public enum Type { HEAD_OFFICE, DIVISION, BRANCH, DEPOT, CAMPUS, CLINIC, SITE_OFFICE, OTHER }

    public enum Status { ACTIVE, CLOSED }

    public static final String _parentId = "parentId";
    @Column(name = "parent_id")
    private UUID parentId;

    /** Short tree label from the organisation's counter: b1, b2 and so on. */
    public static final String _label = "label";
    @Column(name = "label", nullable = false, updatable = false)
    private String label;

    public static final String _path = "path";
    @Column(name = "path", nullable = false, columnDefinition = "ltree")
    @ColumnTransformer(write = "?::ltree")
    private String path;

    public static final String _depth = "depth";
    @Column(name = "depth", nullable = false)
    private int depth;

    public static final String _code = "code";
    @Column(name = "code")
    private String code;

    public static final String _name = "name";
    @Column(name = "name", nullable = false)
    private String name;

    public static final String _type = "type";
    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false)
    private Type type;

    @Column(name = "region_code")
    private String regionCode;

    @Column(name = "city")
    private String city;

    @Column(name = "digital_address")
    private String digitalAddress;

    @Column(name = "gps_lat", precision = 9, scale = 6)
    private BigDecimal gpsLat;

    @Column(name = "gps_lng", precision = 9, scale = 6)
    private BigDecimal gpsLng;

    @Column(name = "manager_membership_id")
    private UUID managerMembershipId;

    @Column(name = "phone")
    private String phone;

    public static final String _status = "status";
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private Status status = Status.ACTIVE;

    @Column(name = "closed_at")
    private OffsetDateTime closedAt;

    public boolean isActive() {
        return status == Status.ACTIVE;
    }

    public UUID getParentId() {
        return parentId;
    }

    public void setParentId(UUID parentId) {
        this.parentId = parentId;
    }

    public String getLabel() {
        return label;
    }

    public void setLabel(String label) {
        this.label = label;
    }

    public String getPath() {
        return path;
    }

    public void setPath(String path) {
        this.path = path;
    }

    public int getDepth() {
        return depth;
    }

    public void setDepth(int depth) {
        this.depth = depth;
    }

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

    public Type getType() {
        return type;
    }

    public void setType(Type type) {
        this.type = type;
    }

    public String getRegionCode() {
        return regionCode;
    }

    public void setRegionCode(String regionCode) {
        this.regionCode = regionCode;
    }

    public String getCity() {
        return city;
    }

    public void setCity(String city) {
        this.city = city;
    }

    public String getDigitalAddress() {
        return digitalAddress;
    }

    public void setDigitalAddress(String digitalAddress) {
        this.digitalAddress = digitalAddress;
    }

    public BigDecimal getGpsLat() {
        return gpsLat;
    }

    public void setGpsLat(BigDecimal gpsLat) {
        this.gpsLat = gpsLat;
    }

    public BigDecimal getGpsLng() {
        return gpsLng;
    }

    public void setGpsLng(BigDecimal gpsLng) {
        this.gpsLng = gpsLng;
    }

    public UUID getManagerMembershipId() {
        return managerMembershipId;
    }

    public void setManagerMembershipId(UUID managerMembershipId) {
        this.managerMembershipId = managerMembershipId;
    }

    public String getPhone() {
        return phone;
    }

    public void setPhone(String phone) {
        this.phone = phone;
    }

    public Status getStatus() {
        return status;
    }

    public void setStatus(Status status) {
        this.status = status;
    }

    public OffsetDateTime getClosedAt() {
        return closedAt;
    }

    public void setClosedAt(OffsetDateTime closedAt) {
        this.closedAt = closedAt;
    }

    public static QueryBuilder<Branch> query(EntityManager em) {
        return new QueryBuilder<>(em, Branch.class);
    }
}
