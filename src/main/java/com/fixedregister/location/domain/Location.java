package com.fixedregister.location.domain;

import com.fixedregister.entities.OrganisationRecord;
import com.fixedregister.factory.QueryBuilder;
import jakarta.persistence.*;
import org.hibernate.annotations.ColumnTransformer;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * A site, building, floor or room under a branch. Each branch has its own tree: {@code path} is an ltree of location
 * labels from the branch's top location ({@code l1.l7.l9}), so moving the branch in the branch tree leaves it alone.
 * A child is always of a later {@link Type} than its parent, so a tree is at most four deep. The branch is fixed.
 */
@Entity
@Table(name = "location")
public class Location extends OrganisationRecord {
    public static final int MAX_DEPTH = 4;

    /** In tree order: a location holds only locations of a later type. */
    public enum Type {
        SITE, BUILDING, FLOOR, ROOM;

        /** Whether a location of this type may hold one of {@code child}'s type. */
        public boolean mayHold(Type child) {
            return child.ordinal() > ordinal();
        }
    }

    public enum Status { ACTIVE, CLOSED }

    public static final String _branchId = "branchId";
    @Column(name = "branch_id", nullable = false, updatable = false)
    private UUID branchId;

    public static final String _parentId = "parentId";
    @Column(name = "parent_id")
    private UUID parentId;

    /** Short tree label from the organisation's counter: l1, l2 and so on. */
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

    public static final String _type = "type";
    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false)
    private Type type;

    public static final String _name = "name";
    @Column(name = "name", nullable = false)
    private String name;

    public static final String _code = "code";
    @Column(name = "code")
    private String code;

    @Column(name = "digital_address")
    private String digitalAddress;

    @Column(name = "gps_lat", precision = 9, scale = 6)
    private BigDecimal gpsLat;

    @Column(name = "gps_lng", precision = 9, scale = 6)
    private BigDecimal gpsLng;

    @Column(name = "notes")
    private String notes;

    public static final String _status = "status";
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private Status status = Status.ACTIVE;

    @Column(name = "closed_at")
    private OffsetDateTime closedAt;

    public boolean isActive() {
        return status == Status.ACTIVE;
    }

    public UUID getBranchId() {
        return branchId;
    }

    public void setBranchId(UUID branchId) {
        this.branchId = branchId;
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

    public String getCode() {
        return code;
    }

    public void setCode(String code) {
        this.code = code;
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

    public String getNotes() {
        return notes;
    }

    public void setNotes(String notes) {
        this.notes = notes;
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

    public static QueryBuilder<Location> query(EntityManager em) {
        return new QueryBuilder<>(em, Location.class);
    }
}
