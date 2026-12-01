package com.pointregister.maintenance.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;

import java.util.UUID;

/** A fault reported on an asset, in the app or on the public QR page, waiting for triage. */
@Entity
@Table(name = "fault_request")
public class FaultRequest extends OrganisationRecord {
    public enum Channel { APP, PUBLIC_QR }

    public enum Status { NEW, CONVERTED, MERGED, DISMISSED }

    public static final String _reference = "reference";
    @Column(name = "reference", nullable = false)
    private String reference;

    public static final String _assetId = "assetId";
    @Column(name = "asset_id", nullable = false)
    private UUID assetId;

    public static final String _branchId = "branchId";
    @Column(name = "branch_id", nullable = false)
    private UUID branchId;

    public static final String _channel = "channel";
    @Enumerated(EnumType.STRING)
    @Column(name = "channel", nullable = false)
    private Channel channel;

    public static final String _description = "description";
    @Column(name = "description", nullable = false)
    private String description;

    public static final String _usable = "usable";
    @Column(name = "usable", nullable = false)
    private boolean usable;

    public static final String _priority = "priority";
    @Enumerated(EnumType.STRING)
    @Column(name = "priority")
    private WorkOrder.Priority priority;

    public static final String _reporterName = "reporterName";
    @Column(name = "reporter_name")
    private String reporterName;

    public static final String _reporterPhone = "reporterPhone";
    @Column(name = "reporter_phone")
    private String reporterPhone;

    public static final String _reportedByMembershipId = "reportedByMembershipId";
    @Column(name = "reported_by_membership_id")
    private UUID reportedByMembershipId;

    public static final String _status = "status";
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private Status status = Status.NEW;

    public static final String _workOrderId = "workOrderId";
    @Column(name = "work_order_id")
    private UUID workOrderId;

    public static final String _dismissReason = "dismissReason";
    @Column(name = "dismiss_reason")
    private String dismissReason;

    public static final String _ipHash = "ipHash";
    @Column(name = "ip_hash")
    private String ipHash;

    public String getReference() {
        return reference;
    }

    public void setReference(String reference) {
        this.reference = reference;
    }

    public UUID getAssetId() {
        return assetId;
    }

    public void setAssetId(UUID assetId) {
        this.assetId = assetId;
    }

    public UUID getBranchId() {
        return branchId;
    }

    public void setBranchId(UUID branchId) {
        this.branchId = branchId;
    }

    public Channel getChannel() {
        return channel;
    }

    public void setChannel(Channel channel) {
        this.channel = channel;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public boolean isUsable() {
        return usable;
    }

    public void setUsable(boolean usable) {
        this.usable = usable;
    }

    public WorkOrder.Priority getPriority() {
        return priority;
    }

    public void setPriority(WorkOrder.Priority priority) {
        this.priority = priority;
    }

    public String getReporterName() {
        return reporterName;
    }

    public void setReporterName(String reporterName) {
        this.reporterName = reporterName;
    }

    public String getReporterPhone() {
        return reporterPhone;
    }

    public void setReporterPhone(String reporterPhone) {
        this.reporterPhone = reporterPhone;
    }

    public UUID getReportedByMembershipId() {
        return reportedByMembershipId;
    }

    public void setReportedByMembershipId(UUID reportedByMembershipId) {
        this.reportedByMembershipId = reportedByMembershipId;
    }

    public Status getStatus() {
        return status;
    }

    public void setStatus(Status status) {
        this.status = status;
    }

    public UUID getWorkOrderId() {
        return workOrderId;
    }

    public void setWorkOrderId(UUID workOrderId) {
        this.workOrderId = workOrderId;
    }

    public String getDismissReason() {
        return dismissReason;
    }

    public void setDismissReason(String dismissReason) {
        this.dismissReason = dismissReason;
    }

    public String getIpHash() {
        return ipHash;
    }

    public void setIpHash(String ipHash) {
        this.ipHash = ipHash;
    }

    public static QueryBuilder<FaultRequest> query(EntityManager em) {
        return new QueryBuilder<>(em, FaultRequest.class);
    }
}
