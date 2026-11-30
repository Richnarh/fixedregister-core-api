package com.pointregister.organisation.api;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.pointregister.organisation.domain.Branch;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/**
 * A branch as the API reads and writes it. On create and PATCH only the editable fields are taken (name, code,
 * type, contact and location fields, the manager); the tree fields change through move, the status through
 * close and reopen. A PATCH sends the {@code version} it read; a stale one is a 409 {@code VERSION_CONFLICT}.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public class BranchDTO {
    private UUID id;
    private UUID parentId;
    private String label;
    private String path;
    private Integer depth;
    @Size(max = 40)
    private String code;
    @Size(min = 1, max = 160)
    private String name;
    private Branch.Type type;
    @Size(max = 4)
    private String regionCode;
    @Size(max = 120)
    private String city;
    @Size(max = 40)
    private String digitalAddress;
    @DecimalMin("-90") @DecimalMax("90")
    private BigDecimal gpsLat;
    @DecimalMin("-180") @DecimalMax("180")
    private BigDecimal gpsLng;
    private UUID managerMembershipId;
    @Size(max = 30)
    private String phone;
    private Branch.Status status;
    private OffsetDateTime closedAt;
    private Long version;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;
    /** Only in the tree view. */
    private List<BranchDTO> children;

    /** The fields a client can never set directly. */
    // managerMembershipId is set through member management (not built yet), which checks it belongs to the organisation
    public static final String[] READ_ONLY = {"id", "parentId", "managerMembershipId", "label", "path", "depth", "status", "closedAt", "version",
            "createdAt", "updatedAt", "children", "organisationId", "createdBy", "updatedBy", "deletedAt"};

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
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

    public Branch.Type getType() {
        return type;
    }

    public void setType(Branch.Type type) {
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

    public Branch.Status getStatus() {
        return status;
    }

    public void setStatus(Branch.Status status) {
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

    public List<BranchDTO> getChildren() {
        return children;
    }

    public void setChildren(List<BranchDTO> children) {
        this.children = children;
    }
}
