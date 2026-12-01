package com.pointregister.maintenance.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;
import org.hibernate.annotations.ColumnTransformer;

import java.math.BigDecimal;
import java.util.UUID;

/** The organisation's maintenance settings (one row; defaults when there is none). */
@Entity
@Table(name = "maintenance_settings")
public class MaintenanceSettings extends OrganisationRecord {
    public static final String _priorityTargets = "priorityTargets";
    @ColumnTransformer(write = "?::jsonb")
    @Column(name = "priority_targets", columnDefinition = "jsonb", nullable = false)
    private String priorityTargets = "{}";

    public static final String _extraCostTolerance = "extraCostTolerance";
    @Column(name = "extra_cost_tolerance", nullable = false)
    private BigDecimal extraCostTolerance = new BigDecimal("20");

    public static final String _repairReplacePercent = "repairReplacePercent";
    @Column(name = "repair_replace_percent", nullable = false)
    private BigDecimal repairReplacePercent = new BigDecimal("50");

    public static final String _publicFaults = "publicFaults";
    @Column(name = "public_faults", nullable = false)
    private boolean publicFaults;

    public static final String _defaultLeadDays = "defaultLeadDays";
    @Column(name = "default_lead_days", nullable = false)
    private int defaultLeadDays = 7;

    public String getPriorityTargets() {
        return priorityTargets;
    }

    public void setPriorityTargets(String priorityTargets) {
        this.priorityTargets = priorityTargets;
    }

    public BigDecimal getExtraCostTolerance() {
        return extraCostTolerance;
    }

    public void setExtraCostTolerance(BigDecimal extraCostTolerance) {
        this.extraCostTolerance = extraCostTolerance;
    }

    public BigDecimal getRepairReplacePercent() {
        return repairReplacePercent;
    }

    public void setRepairReplacePercent(BigDecimal repairReplacePercent) {
        this.repairReplacePercent = repairReplacePercent;
    }

    public boolean isPublicFaults() {
        return publicFaults;
    }

    public void setPublicFaults(boolean publicFaults) {
        this.publicFaults = publicFaults;
    }

    public int getDefaultLeadDays() {
        return defaultLeadDays;
    }

    public void setDefaultLeadDays(int defaultLeadDays) {
        this.defaultLeadDays = defaultLeadDays;
    }

    public static QueryBuilder<MaintenanceSettings> query(EntityManager em) {
        return new QueryBuilder<>(em, MaintenanceSettings.class);
    }
}
