package com.pointregister.movement.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Assets taken away from their usual place: to another location of the branch, another branch, a third party and
 * back, or out for disposal. {@link MovementRules} says which status follows which; the items are
 * {@link MovementItem}s and the timeline {@link MovementStep}s.
 */
@Entity
@Table(name = "movement")
public class Movement extends OrganisationRecord {
    /** ORG_TRANSFER: the hand-over of a transfer to another organisation (opened and settled by the transfer). */
    public enum Type { WITHIN_BRANCH, BRANCH_TO_BRANCH, THIRD_PARTY, DISPOSAL, ORG_TRANSFER }

    public enum Status { REQUESTED, APPROVED, IN_TRANSIT, WITH_THIRD_PARTY, RECEIVED, COMPLETED, CANCELLED }

    public enum Purpose { REPAIR, HIRE, LOAN, CALIBRATION, CONTRACT_WORK, SALE, SCRAP, OTHER }


    public static final String _number = "number";
    @Column(name = "number", nullable = false, updatable = false)
    private String number;

    public static final String _type = "type";
    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, updatable = false)
    private Type type;

    public static final String _status = "status";
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private Status status;

    public static final String _fromBranchId = "fromBranchId";
    @Column(name = "from_branch_id", nullable = false, updatable = false)
    private UUID fromBranchId;

    public static final String _toBranchId = "toBranchId";
    @Column(name = "to_branch_id", updatable = false)
    private UUID toBranchId;

    public static final String _toLocationId = "toLocationId";
    @Column(name = "to_location_id")
    private UUID toLocationId;

    public static final String _thirdPartyId = "thirdPartyId";
    @Column(name = "third_party_id", updatable = false)
    private UUID thirdPartyId;

    public static final String _purpose = "purpose";
    @Enumerated(EnumType.STRING)
    @Column(name = "purpose")
    private Purpose purpose;

    public static final String _reference = "reference";
    @Column(name = "reference")
    private String reference;

    public static final String _notes = "notes";
    @Column(name = "notes")
    private String notes;

    /** Arrival for a move, return for a third party. */
    public static final String _expectedOn = "expectedOn";
    @Column(name = "expected_on")
    private LocalDate expectedOn;

    public static final String _agreedCharges = "agreedCharges";
    @Column(name = "agreed_charges", precision = 14, scale = 2)
    private BigDecimal agreedCharges;

    public static final String _currency = "currency";
    @Column(name = "currency", nullable = false)
    private String currency = "GHS";

    public static final String _carrier = "carrier";
    @Column(name = "carrier")
    private String carrier;

    public static final String _vehicleRegistration = "vehicleRegistration";
    @Column(name = "vehicle_registration")
    private String vehicleRegistration;

    public static final String _waybillNumber = "waybillNumber";
    @Column(name = "waybill_number")
    private String waybillNumber;

    public static final String _totalValue = "totalValue";
    @Column(name = "total_value", nullable = false, precision = 16, scale = 2)
    private BigDecimal totalValue = BigDecimal.ZERO;

    public static final String _requestedByMembershipId = "requestedByMembershipId";
    @Column(name = "requested_by_membership_id", updatable = false)
    private UUID requestedByMembershipId;

    public static final String _requestedAt = "requestedAt";
    @Column(name = "requested_at", nullable = false, updatable = false)
    private OffsetDateTime requestedAt;

    public static final String _approvedAt = "approvedAt";
    @Column(name = "approved_at")
    private OffsetDateTime approvedAt;

    public static final String _dispatchedAt = "dispatchedAt";
    @Column(name = "dispatched_at")
    private OffsetDateTime dispatchedAt;

    public static final String _receivedAt = "receivedAt";
    @Column(name = "received_at")
    private OffsetDateTime receivedAt;

    public static final String _completedAt = "completedAt";
    @Column(name = "completed_at")
    private OffsetDateTime completedAt;

    public static final String _cancelledAt = "cancelledAt";
    @Column(name = "cancelled_at")
    private OffsetDateTime cancelledAt;

    public static final String _cancelReason = "cancelReason";
    @Column(name = "cancel_reason")
    private String cancelReason;

    public static final String _recalledAt = "recalledAt";
    @Column(name = "recalled_at")
    private OffsetDateTime recalledAt;

    public static final String _overdueAlertedOn = "overdueAlertedOn";
    @Column(name = "overdue_alerted_on")
    private LocalDate overdueAlertedOn;

    /** ORG_TRANSFER: the transfer it hands over. */
    public static final String _orgTransferId = "orgTransferId";
    @Column(name = "org_transfer_id", updatable = false)
    private UUID orgTransferId;

    /** ORG_TRANSFER: the receiving organisation's name, as the transfer has it. */
    public static final String _toOrganisationName = "toOrganisationName";
    @Column(name = "to_organisation_name", updatable = false)
    private String toOrganisationName;

    /** Not completed or cancelled. */
    public boolean isOpen() {
        return status != Status.COMPLETED && status != Status.CANCELLED;
    }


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

    public Status getStatus() {
        return status;
    }

    public void setStatus(Status status) {
        this.status = status;
    }

    public UUID getFromBranchId() {
        return fromBranchId;
    }

    public void setFromBranchId(UUID fromBranchId) {
        this.fromBranchId = fromBranchId;
    }

    public UUID getToBranchId() {
        return toBranchId;
    }

    public void setToBranchId(UUID toBranchId) {
        this.toBranchId = toBranchId;
    }

    public UUID getToLocationId() {
        return toLocationId;
    }

    public void setToLocationId(UUID toLocationId) {
        this.toLocationId = toLocationId;
    }

    public UUID getThirdPartyId() {
        return thirdPartyId;
    }

    public void setThirdPartyId(UUID thirdPartyId) {
        this.thirdPartyId = thirdPartyId;
    }

    public Purpose getPurpose() {
        return purpose;
    }

    public void setPurpose(Purpose purpose) {
        this.purpose = purpose;
    }

    public String getReference() {
        return reference;
    }

    public void setReference(String reference) {
        this.reference = reference;
    }

    public String getNotes() {
        return notes;
    }

    public void setNotes(String notes) {
        this.notes = notes;
    }

    public LocalDate getExpectedOn() {
        return expectedOn;
    }

    public void setExpectedOn(LocalDate expectedOn) {
        this.expectedOn = expectedOn;
    }

    public BigDecimal getAgreedCharges() {
        return agreedCharges;
    }

    public void setAgreedCharges(BigDecimal agreedCharges) {
        this.agreedCharges = agreedCharges;
    }

    public String getCurrency() {
        return currency;
    }

    public void setCurrency(String currency) {
        this.currency = currency;
    }

    public String getCarrier() {
        return carrier;
    }

    public void setCarrier(String carrier) {
        this.carrier = carrier;
    }

    public String getVehicleRegistration() {
        return vehicleRegistration;
    }

    public void setVehicleRegistration(String vehicleRegistration) {
        this.vehicleRegistration = vehicleRegistration;
    }

    public String getWaybillNumber() {
        return waybillNumber;
    }

    public void setWaybillNumber(String waybillNumber) {
        this.waybillNumber = waybillNumber;
    }

    public BigDecimal getTotalValue() {
        return totalValue;
    }

    public void setTotalValue(BigDecimal totalValue) {
        this.totalValue = totalValue;
    }

    public UUID getRequestedByMembershipId() {
        return requestedByMembershipId;
    }

    public void setRequestedByMembershipId(UUID requestedByMembershipId) {
        this.requestedByMembershipId = requestedByMembershipId;
    }

    public OffsetDateTime getRequestedAt() {
        return requestedAt;
    }

    public void setRequestedAt(OffsetDateTime requestedAt) {
        this.requestedAt = requestedAt;
    }

    public OffsetDateTime getApprovedAt() {
        return approvedAt;
    }

    public void setApprovedAt(OffsetDateTime approvedAt) {
        this.approvedAt = approvedAt;
    }

    public OffsetDateTime getDispatchedAt() {
        return dispatchedAt;
    }

    public void setDispatchedAt(OffsetDateTime dispatchedAt) {
        this.dispatchedAt = dispatchedAt;
    }

    public OffsetDateTime getReceivedAt() {
        return receivedAt;
    }

    public void setReceivedAt(OffsetDateTime receivedAt) {
        this.receivedAt = receivedAt;
    }

    public OffsetDateTime getCompletedAt() {
        return completedAt;
    }

    public void setCompletedAt(OffsetDateTime completedAt) {
        this.completedAt = completedAt;
    }

    public OffsetDateTime getCancelledAt() {
        return cancelledAt;
    }

    public void setCancelledAt(OffsetDateTime cancelledAt) {
        this.cancelledAt = cancelledAt;
    }

    public String getCancelReason() {
        return cancelReason;
    }

    public void setCancelReason(String cancelReason) {
        this.cancelReason = cancelReason;
    }

    public OffsetDateTime getRecalledAt() {
        return recalledAt;
    }

    public void setRecalledAt(OffsetDateTime recalledAt) {
        this.recalledAt = recalledAt;
    }

    public LocalDate getOverdueAlertedOn() {
        return overdueAlertedOn;
    }

    public void setOverdueAlertedOn(LocalDate overdueAlertedOn) {
        this.overdueAlertedOn = overdueAlertedOn;
    }

    public UUID getOrgTransferId() {
        return orgTransferId;
    }

    public void setOrgTransferId(UUID orgTransferId) {
        this.orgTransferId = orgTransferId;
    }

    public String getToOrganisationName() {
        return toOrganisationName;
    }

    public void setToOrganisationName(String toOrganisationName) {
        this.toOrganisationName = toOrganisationName;
    }

    public static QueryBuilder<Movement> query(EntityManager em) {
        return new QueryBuilder<>(em, Movement.class);
    }
}
