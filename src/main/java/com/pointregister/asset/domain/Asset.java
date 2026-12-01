package com.pointregister.asset.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;
import org.hibernate.annotations.ColumnTransformer;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * One asset of the register. The common columns are here; the fields of its category are in {@code attributes}
 * (JSON), checked against the field definitions before every save. Its history is in {@code asset_event}.
 */
@Entity
@Table(name = "asset")
public class Asset extends OrganisationRecord {
    /**
     * DISPOSED is set by the exit workflow only, TRANSFERRED_OUT by a completed transfer to another organisation (both
     * final: the asset has left); IN_TRANSIT and WITH_THIRD_PARTY by movements only. Moves between statuses follow
     * {@code AssetRules.TRANSITIONS}.
     */
    public enum Status { IN_USE, IN_STORE, UNDER_REPAIR, MISSING, IN_TRANSIT, WITH_THIRD_PARTY, DISPOSED, TRANSFERRED_OUT }

    /** How the organisation came by the asset; null when not recorded. */
    public enum AcquisitionType { PURCHASE, DONATION, LEASE, TRANSFER_IN, CONSTRUCTED, OTHER }

    public enum Condition { NEW, GOOD, FAIR, POOR, BROKEN }

    public static final String _sectorCode = "sectorCode";
    @Column(name = "sector_code", nullable = false)
    private String sectorCode;

    public static final String _categoryId = "categoryId";
    @Column(name = "category_id", nullable = false)
    private UUID categoryId;

    public static final String _branchId = "branchId";
    @Column(name = "branch_id", nullable = false)
    private UUID branchId;

    public static final String _locationId = "locationId";
    @Column(name = "location_id")
    private UUID locationId;

    public static final String _custodianMembershipId = "custodianMembershipId";
    @Column(name = "custodian_membership_id")
    private UUID custodianMembershipId;

    public static final String _code = "code";
    @Column(name = "code")
    private String code;

    public static final String _tagCode = "tagCode";
    @Column(name = "tag_code")
    private String tagCode;

    public static final String _name = "name";
    @Column(name = "name", nullable = false)
    private String name;

    public static final String _description = "description";
    @Column(name = "description")
    private String description;

    public static final String _status = "status";
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private Status status = Status.IN_USE;

    public static final String _acquiredCondition = "acquiredCondition";
    @Enumerated(EnumType.STRING)
    @Column(name = "acquired_condition")
    private Condition acquiredCondition;

    public static final String _currentCondition = "currentCondition";
    @Enumerated(EnumType.STRING)
    @Column(name = "current_condition")
    private Condition currentCondition;

    public static final String _acquisitionDate = "acquisitionDate";
    @Column(name = "acquisition_date")
    private LocalDate acquisitionDate;

    public static final String _acquisitionCost = "acquisitionCost";
    @Column(name = "acquisition_cost", precision = 14, scale = 2)
    private BigDecimal acquisitionCost;

    public static final String _currency = "currency";
    @Column(name = "currency", nullable = false)
    private String currency = "GHS";

    public static final String _supplier = "supplier";
    @Column(name = "supplier")
    private String supplier;

    /**
     * An offline edit clashed with the server: open sync conflicts wait for review. Kept by the sync module through
     * {@code AssetService.flagForSyncReview}, with SQL only (never written by an update of the entity).
     */
    public static final String _syncReview = "syncReview";
    @Column(name = "sync_review", nullable = false, insertable = false, updatable = false)
    private boolean syncReview;

    public boolean isSyncReview() {
        return syncReview;
    }

    public static final String _acquisitionType = "acquisitionType";
    @Enumerated(EnumType.STRING)
    @Column(name = "acquisition_type")
    private AcquisitionType acquisitionType;

    public AcquisitionType getAcquisitionType() {
        return acquisitionType;
    }

    public void setAcquisitionType(AcquisitionType acquisitionType) {
        this.acquisitionType = acquisitionType;
    }

    /** When the asset went into service (the age band counts from it, else from the acquisition date). */
    @Column(name = "in_service_date")
    private LocalDate inServiceDate;

    /** Its own useful life in months; null to use its category's. */
    @Column(name = "useful_life_months")
    private Integer usefulLifeMonths;

    public static final String _invoiceNumber = "invoiceNumber";
    @Column(name = "invoice_number")
    private String invoiceNumber;

    public static final String _attributes = "attributes";
    @Column(name = "attributes", nullable = false, columnDefinition = "jsonb")
    @ColumnTransformer(write = "?::jsonb")
    private String attributes = "{}";

    public String getSectorCode() {
        return sectorCode;
    }

    public void setSectorCode(String sectorCode) {
        this.sectorCode = sectorCode;
    }

    public UUID getCategoryId() {
        return categoryId;
    }

    public void setCategoryId(UUID categoryId) {
        this.categoryId = categoryId;
    }

    public UUID getBranchId() {
        return branchId;
    }

    public void setBranchId(UUID branchId) {
        this.branchId = branchId;
    }

    public UUID getLocationId() {
        return locationId;
    }

    public void setLocationId(UUID locationId) {
        this.locationId = locationId;
    }

    public UUID getCustodianMembershipId() {
        return custodianMembershipId;
    }

    public void setCustodianMembershipId(UUID custodianMembershipId) {
        this.custodianMembershipId = custodianMembershipId;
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

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public Status getStatus() {
        return status;
    }

    public void setStatus(Status status) {
        this.status = status;
    }

    public Condition getAcquiredCondition() {
        return acquiredCondition;
    }

    public void setAcquiredCondition(Condition acquiredCondition) {
        this.acquiredCondition = acquiredCondition;
    }

    public Condition getCurrentCondition() {
        return currentCondition;
    }

    public void setCurrentCondition(Condition currentCondition) {
        this.currentCondition = currentCondition;
    }

    public LocalDate getAcquisitionDate() {
        return acquisitionDate;
    }

    public void setAcquisitionDate(LocalDate acquisitionDate) {
        this.acquisitionDate = acquisitionDate;
    }

    public BigDecimal getAcquisitionCost() {
        return acquisitionCost;
    }

    public void setAcquisitionCost(BigDecimal acquisitionCost) {
        this.acquisitionCost = acquisitionCost;
    }

    public String getCurrency() {
        return currency;
    }

    public void setCurrency(String currency) {
        this.currency = currency;
    }

    public String getSupplier() {
        return supplier;
    }

    public void setSupplier(String supplier) {
        this.supplier = supplier;
    }

    public String getInvoiceNumber() {
        return invoiceNumber;
    }

    public void setInvoiceNumber(String invoiceNumber) {
        this.invoiceNumber = invoiceNumber;
    }

    public LocalDate getInServiceDate() {
        return inServiceDate;
    }

    public void setInServiceDate(LocalDate inServiceDate) {
        this.inServiceDate = inServiceDate;
    }

    public Integer getUsefulLifeMonths() {
        return usefulLifeMonths;
    }

    public void setUsefulLifeMonths(Integer usefulLifeMonths) {
        this.usefulLifeMonths = usefulLifeMonths;
    }

    public String getAttributes() {
        return attributes;
    }

    public void setAttributes(String attributes) {
        this.attributes = attributes;
    }

    public String getTagCode() {
        return tagCode;
    }

    public void setTagCode(String tagCode) {
        this.tagCode = tagCode;
    }

    public static QueryBuilder<Asset> query(EntityManager em) {
        return new QueryBuilder<>(em, Asset.class);
    }
}
