package com.pointregister.maintenance.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;
import org.hibernate.annotations.ColumnTransformer;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** A preventive, inspection or calibration plan for one asset, or for every asset of a category in a branch and those below it. */
@Entity
@Table(name = "maintenance_plan")
public class MaintenancePlan extends OrganisationRecord {
    public enum PlanType { PREVENTIVE, INSPECTION, CALIBRATION }

    public enum CalendarUnit { DAY, WEEK, MONTH, YEAR }

    /** FIRST: whichever of the calendar and the meter is reached first. */
    public enum Rule { FIRST, CALENDAR, METER }

    /** FIXED: due dates keep the calendar's rhythm; FLOATING: counted from the last completion. */
    public enum Basis { FIXED, FLOATING }

    public static final String _name = "name";
    @Column(name = "name", nullable = false)
    private String name;

    public static final String _planType = "planType";
    @Enumerated(EnumType.STRING)
    @Column(name = "plan_type", nullable = false)
    private PlanType planType = PlanType.PREVENTIVE;

    public static final String _sectorCode = "sectorCode";
    @Column(name = "sector_code", nullable = false)
    private String sectorCode;

    public static final String _assetId = "assetId";
    @Column(name = "asset_id")
    private UUID assetId;

    public static final String _categoryId = "categoryId";
    @Column(name = "category_id")
    private UUID categoryId;

    public static final String _branchId = "branchId";
    @Column(name = "branch_id", nullable = false)
    private UUID branchId;

    public static final String _calendarInterval = "calendarInterval";
    @Column(name = "calendar_interval")
    private Integer calendarInterval;

    public static final String _calendarUnit = "calendarUnit";
    @Enumerated(EnumType.STRING)
    @Column(name = "calendar_unit")
    private CalendarUnit calendarUnit;

    public static final String _meterFieldKey = "meterFieldKey";
    @Column(name = "meter_field_key")
    private String meterFieldKey;

    public static final String _meterInterval = "meterInterval";
    @Column(name = "meter_interval")
    private BigDecimal meterInterval;

    public static final String _rule = "rule";
    @Enumerated(EnumType.STRING)
    @Column(name = "rule", nullable = false)
    private Rule rule = Rule.FIRST;

    public static final String _basis = "basis";
    @Enumerated(EnumType.STRING)
    @Column(name = "basis", nullable = false)
    private Basis basis = Basis.FLOATING;

    public static final String _anchorDate = "anchorDate";
    @Column(name = "anchor_date")
    private LocalDate anchorDate;

    public static final String _leadDays = "leadDays";
    @Column(name = "lead_days", nullable = false)
    private int leadDays = 7;

    public static final String _leadMeter = "leadMeter";
    @Column(name = "lead_meter", nullable = false)
    private BigDecimal leadMeter = BigDecimal.ZERO;

    public static final String _priority = "priority";
    @Enumerated(EnumType.STRING)
    @Column(name = "priority", nullable = false)
    private WorkOrder.Priority priority = WorkOrder.Priority.NORMAL;

    public static final String _defaultAssigneeMembershipId = "defaultAssigneeMembershipId";
    @Column(name = "default_assignee_membership_id")
    private UUID defaultAssigneeMembershipId;

    public static final String _defaultVendorId = "defaultVendorId";
    @Column(name = "default_vendor_id")
    private UUID defaultVendorId;

    public static final String _expectedParts = "expectedParts";
    @ColumnTransformer(write = "?::jsonb")
    @Column(name = "expected_parts", columnDefinition = "jsonb", nullable = false)
    private String expectedParts = "[]";

    public static final String _blackout = "blackout";
    @ColumnTransformer(write = "?::jsonb")
    @Column(name = "blackout", columnDefinition = "jsonb", nullable = false)
    private String blackout = "[]";

    public static final String _description = "description";
    @Column(name = "description")
    private String description;

    public static final String _active = "active";
    @Column(name = "active", nullable = false)
    private boolean active = true;

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public PlanType getPlanType() {
        return planType;
    }

    public void setPlanType(PlanType planType) {
        this.planType = planType;
    }

    public String getSectorCode() {
        return sectorCode;
    }

    public void setSectorCode(String sectorCode) {
        this.sectorCode = sectorCode;
    }

    public UUID getAssetId() {
        return assetId;
    }

    public void setAssetId(UUID assetId) {
        this.assetId = assetId;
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

    public Integer getCalendarInterval() {
        return calendarInterval;
    }

    public void setCalendarInterval(Integer calendarInterval) {
        this.calendarInterval = calendarInterval;
    }

    public CalendarUnit getCalendarUnit() {
        return calendarUnit;
    }

    public void setCalendarUnit(CalendarUnit calendarUnit) {
        this.calendarUnit = calendarUnit;
    }

    public String getMeterFieldKey() {
        return meterFieldKey;
    }

    public void setMeterFieldKey(String meterFieldKey) {
        this.meterFieldKey = meterFieldKey;
    }

    public BigDecimal getMeterInterval() {
        return meterInterval;
    }

    public void setMeterInterval(BigDecimal meterInterval) {
        this.meterInterval = meterInterval;
    }

    public Rule getRule() {
        return rule;
    }

    public void setRule(Rule rule) {
        this.rule = rule;
    }

    public Basis getBasis() {
        return basis;
    }

    public void setBasis(Basis basis) {
        this.basis = basis;
    }

    public LocalDate getAnchorDate() {
        return anchorDate;
    }

    public void setAnchorDate(LocalDate anchorDate) {
        this.anchorDate = anchorDate;
    }

    public int getLeadDays() {
        return leadDays;
    }

    public void setLeadDays(int leadDays) {
        this.leadDays = leadDays;
    }

    public BigDecimal getLeadMeter() {
        return leadMeter;
    }

    public void setLeadMeter(BigDecimal leadMeter) {
        this.leadMeter = leadMeter;
    }

    public WorkOrder.Priority getPriority() {
        return priority;
    }

    public void setPriority(WorkOrder.Priority priority) {
        this.priority = priority;
    }

    public UUID getDefaultAssigneeMembershipId() {
        return defaultAssigneeMembershipId;
    }

    public void setDefaultAssigneeMembershipId(UUID defaultAssigneeMembershipId) {
        this.defaultAssigneeMembershipId = defaultAssigneeMembershipId;
    }

    public UUID getDefaultVendorId() {
        return defaultVendorId;
    }

    public void setDefaultVendorId(UUID defaultVendorId) {
        this.defaultVendorId = defaultVendorId;
    }

    public String getExpectedParts() {
        return expectedParts;
    }

    public void setExpectedParts(String expectedParts) {
        this.expectedParts = expectedParts;
    }

    public String getBlackout() {
        return blackout;
    }

    public void setBlackout(String blackout) {
        this.blackout = blackout;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }

    public static QueryBuilder<MaintenancePlan> query(EntityManager em) {
        return new QueryBuilder<>(em, MaintenancePlan.class);
    }
}
