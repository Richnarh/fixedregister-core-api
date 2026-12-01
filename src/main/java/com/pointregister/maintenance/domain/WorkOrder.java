package com.pointregister.maintenance.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

/** A piece of maintenance work on one asset: preventive, corrective, inspection, calibration or emergency. */
@Entity
@Table(name = "work_order")
public class WorkOrder extends OrganisationRecord {
    public enum Type { PREVENTIVE, CORRECTIVE, INSPECTION, CALIBRATION, EMERGENCY }

    public enum Priority { CRITICAL, HIGH, NORMAL, LOW }

    public enum Status { OPEN, PENDING_APPROVAL, ASSIGNED, IN_PROGRESS, ON_HOLD, COMPLETED, CLOSED, CANCELLED, REJECTED }

    public static final String _number = "number";
    @Column(name = "number", nullable = false)
    private String number;

    public static final String _type = "type";
    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false)
    private Type type;

    public static final String _priority = "priority";
    @Enumerated(EnumType.STRING)
    @Column(name = "priority", nullable = false)
    private Priority priority = Priority.NORMAL;

    public static final String _status = "status";
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private Status status = Status.OPEN;

    public static final String _assetId = "assetId";
    @Column(name = "asset_id", nullable = false)
    private UUID assetId;

    public static final String _branchId = "branchId";
    @Column(name = "branch_id", nullable = false)
    private UUID branchId;

    public static final String _sectorCode = "sectorCode";
    @Column(name = "sector_code", nullable = false)
    private String sectorCode;

    public static final String _planId = "planId";
    @Column(name = "plan_id")
    private UUID planId;

    public static final String _faultRequestId = "faultRequestId";
    @Column(name = "fault_request_id")
    private UUID faultRequestId;

    public static final String _title = "title";
    @Column(name = "title", nullable = false)
    private String title;

    public static final String _description = "description";
    @Column(name = "description")
    private String description;

    public static final String _outOfService = "outOfService";
    @Column(name = "out_of_service", nullable = false)
    private boolean outOfService;

    public static final String _priorStatus = "priorStatus";
    @Column(name = "prior_status")
    private String priorStatus;

    public static final String _assigneeMembershipId = "assigneeMembershipId";
    @Column(name = "assignee_membership_id")
    private UUID assigneeMembershipId;

    public static final String _vendorId = "vendorId";
    @Column(name = "vendor_id")
    private UUID vendorId;

    public static final String _contractId = "contractId";
    @Column(name = "contract_id")
    private UUID contractId;

    public static final String _offsite = "offsite";
    @Column(name = "offsite", nullable = false)
    private boolean offsite;

    public static final String _movementId = "movementId";
    @Column(name = "movement_id")
    private UUID movementId;

    public static final String _estimatedCost = "estimatedCost";
    @Column(name = "estimated_cost")
    private BigDecimal estimatedCost;

    public static final String _approvedAmount = "approvedAmount";
    @Column(name = "approved_amount")
    private BigDecimal approvedAmount;

    public static final String _currency = "currency";
    @Column(name = "currency", nullable = false)
    private String currency = "GHS";

    public static final String _dueDate = "dueDate";
    @Column(name = "due_date")
    private LocalDate dueDate;

    public static final String _dueMeter = "dueMeter";
    @Column(name = "due_meter")
    private BigDecimal dueMeter;

    public static final String _assignedAt = "assignedAt";
    @Column(name = "assigned_at")
    private OffsetDateTime assignedAt;

    public static final String _responseDueAt = "responseDueAt";
    @Column(name = "response_due_at")
    private OffsetDateTime responseDueAt;

    public static final String _completionDueAt = "completionDueAt";
    @Column(name = "completion_due_at")
    private OffsetDateTime completionDueAt;

    public static final String _startedAt = "startedAt";
    @Column(name = "started_at")
    private OffsetDateTime startedAt;

    public static final String _completedAt = "completedAt";
    @Column(name = "completed_at")
    private OffsetDateTime completedAt;

    public static final String _closedAt = "closedAt";
    @Column(name = "closed_at")
    private OffsetDateTime closedAt;

    public static final String _conditionAfter = "conditionAfter";
    @Column(name = "condition_after")
    private String conditionAfter;

    public static final String _beyondRepair = "beyondRepair";
    @Column(name = "beyond_repair", nullable = false)
    private boolean beyondRepair;

    public static final String _isImprovement = "isImprovement";
    @Column(name = "is_improvement", nullable = false)
    private boolean isImprovement;

    public static final String _meterAtCompletion = "meterAtCompletion";
    @Column(name = "meter_at_completion")
    private BigDecimal meterAtCompletion;

    public static final String _completionNote = "completionNote";
    @Column(name = "completion_note")
    private String completionNote;

    public static final String _slaResponseMet = "slaResponseMet";
    @Column(name = "sla_response_met")
    private Boolean slaResponseMet;

    public static final String _slaResolutionMet = "slaResolutionMet";
    @Column(name = "sla_resolution_met")
    private Boolean slaResolutionMet;

    public static final String _holdReason = "holdReason";
    @Column(name = "hold_reason")
    private String holdReason;

    public static final String _cancelReason = "cancelReason";
    @Column(name = "cancel_reason")
    private String cancelReason;

    public static final String _createdByMembershipId = "createdByMembershipId";
    @Column(name = "created_by_membership_id")
    private UUID createdByMembershipId;

    public String getNumber() {
        return number;
    }

    public void setNumber(String number) {
        this.number = number;
    }

    public Type getType() {
        return type;
    }

    public void setType(Type type) {
        this.type = type;
    }

    public Priority getPriority() {
        return priority;
    }

    public void setPriority(Priority priority) {
        this.priority = priority;
    }

    public Status getStatus() {
        return status;
    }

    public void setStatus(Status status) {
        this.status = status;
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

    public String getSectorCode() {
        return sectorCode;
    }

    public void setSectorCode(String sectorCode) {
        this.sectorCode = sectorCode;
    }

    public UUID getPlanId() {
        return planId;
    }

    public void setPlanId(UUID planId) {
        this.planId = planId;
    }

    public UUID getFaultRequestId() {
        return faultRequestId;
    }

    public void setFaultRequestId(UUID faultRequestId) {
        this.faultRequestId = faultRequestId;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public boolean isOutOfService() {
        return outOfService;
    }

    public void setOutOfService(boolean outOfService) {
        this.outOfService = outOfService;
    }

    public String getPriorStatus() {
        return priorStatus;
    }

    public void setPriorStatus(String priorStatus) {
        this.priorStatus = priorStatus;
    }

    public UUID getAssigneeMembershipId() {
        return assigneeMembershipId;
    }

    public void setAssigneeMembershipId(UUID assigneeMembershipId) {
        this.assigneeMembershipId = assigneeMembershipId;
    }

    public UUID getVendorId() {
        return vendorId;
    }

    public void setVendorId(UUID vendorId) {
        this.vendorId = vendorId;
    }

    public UUID getContractId() {
        return contractId;
    }

    public void setContractId(UUID contractId) {
        this.contractId = contractId;
    }

    public boolean isOffsite() {
        return offsite;
    }

    public void setOffsite(boolean offsite) {
        this.offsite = offsite;
    }

    public UUID getMovementId() {
        return movementId;
    }

    public void setMovementId(UUID movementId) {
        this.movementId = movementId;
    }

    public BigDecimal getEstimatedCost() {
        return estimatedCost;
    }

    public void setEstimatedCost(BigDecimal estimatedCost) {
        this.estimatedCost = estimatedCost;
    }

    public BigDecimal getApprovedAmount() {
        return approvedAmount;
    }

    public void setApprovedAmount(BigDecimal approvedAmount) {
        this.approvedAmount = approvedAmount;
    }

    public String getCurrency() {
        return currency;
    }

    public void setCurrency(String currency) {
        this.currency = currency;
    }

    public LocalDate getDueDate() {
        return dueDate;
    }

    public void setDueDate(LocalDate dueDate) {
        this.dueDate = dueDate;
    }

    public BigDecimal getDueMeter() {
        return dueMeter;
    }

    public void setDueMeter(BigDecimal dueMeter) {
        this.dueMeter = dueMeter;
    }

    public OffsetDateTime getAssignedAt() {
        return assignedAt;
    }

    public void setAssignedAt(OffsetDateTime assignedAt) {
        this.assignedAt = assignedAt;
    }

    public OffsetDateTime getResponseDueAt() {
        return responseDueAt;
    }

    public void setResponseDueAt(OffsetDateTime responseDueAt) {
        this.responseDueAt = responseDueAt;
    }

    public OffsetDateTime getCompletionDueAt() {
        return completionDueAt;
    }

    public void setCompletionDueAt(OffsetDateTime completionDueAt) {
        this.completionDueAt = completionDueAt;
    }

    public OffsetDateTime getStartedAt() {
        return startedAt;
    }

    public void setStartedAt(OffsetDateTime startedAt) {
        this.startedAt = startedAt;
    }

    public OffsetDateTime getCompletedAt() {
        return completedAt;
    }

    public void setCompletedAt(OffsetDateTime completedAt) {
        this.completedAt = completedAt;
    }

    public OffsetDateTime getClosedAt() {
        return closedAt;
    }

    public void setClosedAt(OffsetDateTime closedAt) {
        this.closedAt = closedAt;
    }

    public String getConditionAfter() {
        return conditionAfter;
    }

    public void setConditionAfter(String conditionAfter) {
        this.conditionAfter = conditionAfter;
    }

    public boolean isBeyondRepair() {
        return beyondRepair;
    }

    public void setBeyondRepair(boolean beyondRepair) {
        this.beyondRepair = beyondRepair;
    }

    public boolean isIsImprovement() {
        return isImprovement;
    }

    public void setIsImprovement(boolean isImprovement) {
        this.isImprovement = isImprovement;
    }

    public BigDecimal getMeterAtCompletion() {
        return meterAtCompletion;
    }

    public void setMeterAtCompletion(BigDecimal meterAtCompletion) {
        this.meterAtCompletion = meterAtCompletion;
    }

    public String getCompletionNote() {
        return completionNote;
    }

    public void setCompletionNote(String completionNote) {
        this.completionNote = completionNote;
    }

    public Boolean getSlaResponseMet() {
        return slaResponseMet;
    }

    public void setSlaResponseMet(Boolean slaResponseMet) {
        this.slaResponseMet = slaResponseMet;
    }

    public Boolean getSlaResolutionMet() {
        return slaResolutionMet;
    }

    public void setSlaResolutionMet(Boolean slaResolutionMet) {
        this.slaResolutionMet = slaResolutionMet;
    }

    public String getHoldReason() {
        return holdReason;
    }

    public void setHoldReason(String holdReason) {
        this.holdReason = holdReason;
    }

    public String getCancelReason() {
        return cancelReason;
    }

    public void setCancelReason(String cancelReason) {
        this.cancelReason = cancelReason;
    }

    public UUID getCreatedByMembershipId() {
        return createdByMembershipId;
    }

    public void setCreatedByMembershipId(UUID createdByMembershipId) {
        this.createdByMembershipId = createdByMembershipId;
    }

    public static QueryBuilder<WorkOrder> query(EntityManager em) {
        return new QueryBuilder<>(em, WorkOrder.class);
    }
}
