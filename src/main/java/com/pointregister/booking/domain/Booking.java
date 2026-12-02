package com.pointregister.booking.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

/** A booking of assets for a customer or a member over a time window (V63). */
@Entity
@Table(name = "booking")
public class Booking extends OrganisationRecord {
    public enum Status { REQUESTED, CONFIRMED, CHECKED_OUT, RETURNED, CANCELLED }

    public static final String _number = "number";
    @Column(name = "number", nullable = false)
    private String number;

    public static final String _status = "status";
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private Status status = Status.REQUESTED;

    public static final String _branchId = "branchId";
    @Column(name = "branch_id", nullable = false)
    private UUID branchId;

    public static final String _thirdPartyId = "thirdPartyId";
    @Column(name = "third_party_id")
    private UUID thirdPartyId;

    public static final String _customerName = "customerName";
    @Column(name = "customer_name")
    private String customerName;

    public static final String _customerPhone = "customerPhone";
    @Column(name = "customer_phone")
    private String customerPhone;

    public static final String _memberId = "memberId";
    @Column(name = "member_id")
    private UUID memberId;

    public static final String _purpose = "purpose";
    @Column(name = "purpose")
    private String purpose;

    public static final String _startsAt = "startsAt";
    @Column(name = "starts_at", nullable = false)
    private OffsetDateTime startsAt;

    public static final String _endsAt = "endsAt";
    @Column(name = "ends_at", nullable = false)
    private OffsetDateTime endsAt;

    public static final String _currency = "currency";
    @Column(name = "currency", nullable = false)
    private String currency = "GHS";

    public static final String _rentalAmount = "rentalAmount";
    @Column(name = "rental_amount", nullable = false)
    private BigDecimal rentalAmount = BigDecimal.ZERO;

    public static final String _deposit = "deposit";
    @Column(name = "deposit", nullable = false)
    private BigDecimal deposit = BigDecimal.ZERO;

    public static final String _damageCharges = "damageCharges";
    @Column(name = "damage_charges", nullable = false)
    private BigDecimal damageCharges = BigDecimal.ZERO;

    public static final String _requestedByMembershipId = "requestedByMembershipId";
    @Column(name = "requested_by_membership_id")
    private UUID requestedByMembershipId;

    public static final String _confirmedAt = "confirmedAt";
    @Column(name = "confirmed_at")
    private OffsetDateTime confirmedAt;

    public static final String _checkedOutAt = "checkedOutAt";
    @Column(name = "checked_out_at")
    private OffsetDateTime checkedOutAt;

    public static final String _checkedOutByMembershipId = "checkedOutByMembershipId";
    @Column(name = "checked_out_by_membership_id")
    private UUID checkedOutByMembershipId;

    public static final String _returnedAt = "returnedAt";
    @Column(name = "returned_at")
    private OffsetDateTime returnedAt;

    public static final String _returnedByMembershipId = "returnedByMembershipId";
    @Column(name = "returned_by_membership_id")
    private UUID returnedByMembershipId;

    public static final String _cancelledAt = "cancelledAt";
    @Column(name = "cancelled_at")
    private OffsetDateTime cancelledAt;

    public static final String _note = "note";
    @Column(name = "note")
    private String note;

    public String getNumber() {
        return number;
    }

    public void setNumber(String number) {
        this.number = number;
    }

    public Status getStatus() {
        return status;
    }

    public void setStatus(Status status) {
        this.status = status;
    }

    public UUID getBranchId() {
        return branchId;
    }

    public void setBranchId(UUID branchId) {
        this.branchId = branchId;
    }

    public UUID getThirdPartyId() {
        return thirdPartyId;
    }

    public void setThirdPartyId(UUID thirdPartyId) {
        this.thirdPartyId = thirdPartyId;
    }

    public String getCustomerName() {
        return customerName;
    }

    public void setCustomerName(String customerName) {
        this.customerName = customerName;
    }

    public String getCustomerPhone() {
        return customerPhone;
    }

    public void setCustomerPhone(String customerPhone) {
        this.customerPhone = customerPhone;
    }

    public UUID getMemberId() {
        return memberId;
    }

    public void setMemberId(UUID memberId) {
        this.memberId = memberId;
    }

    public String getPurpose() {
        return purpose;
    }

    public void setPurpose(String purpose) {
        this.purpose = purpose;
    }

    public OffsetDateTime getStartsAt() {
        return startsAt;
    }

    public void setStartsAt(OffsetDateTime startsAt) {
        this.startsAt = startsAt;
    }

    public OffsetDateTime getEndsAt() {
        return endsAt;
    }

    public void setEndsAt(OffsetDateTime endsAt) {
        this.endsAt = endsAt;
    }

    public String getCurrency() {
        return currency;
    }

    public void setCurrency(String currency) {
        this.currency = currency;
    }

    public BigDecimal getRentalAmount() {
        return rentalAmount;
    }

    public void setRentalAmount(BigDecimal rentalAmount) {
        this.rentalAmount = rentalAmount;
    }

    public BigDecimal getDeposit() {
        return deposit;
    }

    public void setDeposit(BigDecimal deposit) {
        this.deposit = deposit;
    }

    public BigDecimal getDamageCharges() {
        return damageCharges;
    }

    public void setDamageCharges(BigDecimal damageCharges) {
        this.damageCharges = damageCharges;
    }

    public UUID getRequestedByMembershipId() {
        return requestedByMembershipId;
    }

    public void setRequestedByMembershipId(UUID requestedByMembershipId) {
        this.requestedByMembershipId = requestedByMembershipId;
    }

    public OffsetDateTime getConfirmedAt() {
        return confirmedAt;
    }

    public void setConfirmedAt(OffsetDateTime confirmedAt) {
        this.confirmedAt = confirmedAt;
    }

    public OffsetDateTime getCheckedOutAt() {
        return checkedOutAt;
    }

    public void setCheckedOutAt(OffsetDateTime checkedOutAt) {
        this.checkedOutAt = checkedOutAt;
    }

    public UUID getCheckedOutByMembershipId() {
        return checkedOutByMembershipId;
    }

    public void setCheckedOutByMembershipId(UUID checkedOutByMembershipId) {
        this.checkedOutByMembershipId = checkedOutByMembershipId;
    }

    public OffsetDateTime getReturnedAt() {
        return returnedAt;
    }

    public void setReturnedAt(OffsetDateTime returnedAt) {
        this.returnedAt = returnedAt;
    }

    public UUID getReturnedByMembershipId() {
        return returnedByMembershipId;
    }

    public void setReturnedByMembershipId(UUID returnedByMembershipId) {
        this.returnedByMembershipId = returnedByMembershipId;
    }

    public OffsetDateTime getCancelledAt() {
        return cancelledAt;
    }

    public void setCancelledAt(OffsetDateTime cancelledAt) {
        this.cancelledAt = cancelledAt;
    }

    public String getNote() {
        return note;
    }

    public void setNote(String note) {
        this.note = note;
    }

    public static QueryBuilder<Booking> query(EntityManager em) {
        return new QueryBuilder<>(em, Booking.class);
    }
}
