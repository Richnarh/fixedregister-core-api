package com.pointregister.location.api;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.pointregister.location.domain.Location;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/**
 * A location as the API reads and writes it. Create takes the branch (or a parent, whose branch it takes), the type
 * and the editable fields; PATCH takes the editable fields and the type. The tree fields change through move, the
 * status through close and reopen, and the branch never. A PATCH sends the {@code version} it read; a stale one is a
 * 409 {@code VERSION_CONFLICT}. An empty code, digital address or notes clears it; {@code clearGps} clears the GPS.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public class LocationDTO {
    private UUID id;
    private UUID branchId;
    private UUID parentId;
    private String label;
    private String path;
    private Integer depth;
    private Location.Type type;
    @Size(max = 160)
    private String name;
    @Size(max = 40)
    private String code;
    @Size(max = 20)
    private String digitalAddress;
    @DecimalMin("-90") @DecimalMax("90")
    private BigDecimal gpsLat;
    @DecimalMin("-180") @DecimalMax("180")
    private BigDecimal gpsLng;
    /** PATCH only: true removes the GPS position. */
    private Boolean clearGps;
    @Size(max = 1000)
    private String notes;
    private Location.Status status;
    private OffsetDateTime closedAt;
    private Long version;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;
    /** Only in the tree view. */
    private List<LocationDTO> children;

    /** The fields a client never sets through create or PATCH. */
    public static final String[] READ_ONLY = {"id", "branchId", "parentId", "label", "path", "depth", "status", "closedAt",
            "version", "createdAt", "updatedAt", "children", "clearGps", "organisationId", "createdBy", "updatedBy", "deletedAt"};

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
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

    public Integer getDepth() {
        return depth;
    }

    public void setDepth(Integer depth) {
        this.depth = depth;
    }

    public Location.Type getType() {
        return type;
    }

    public void setType(Location.Type type) {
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

    public Boolean getClearGps() {
        return clearGps;
    }

    public void setClearGps(Boolean clearGps) {
        this.clearGps = clearGps;
    }

    public String getNotes() {
        return notes;
    }

    public void setNotes(String notes) {
        this.notes = notes;
    }

    public Location.Status getStatus() {
        return status;
    }

    public void setStatus(Location.Status status) {
        this.status = status;
    }

    public OffsetDateTime getClosedAt() {
        return closedAt;
    }

    public void setClosedAt(OffsetDateTime closedAt) {
        this.closedAt = closedAt;
    }

    public Long getVersion() {
        return version;
    }

    public void setVersion(Long version) {
        this.version = version;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(OffsetDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public OffsetDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(OffsetDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }

    public List<LocationDTO> getChildren() {
        return children;
    }

    public void setChildren(List<LocationDTO> children) {
        this.children = children;
    }
}
