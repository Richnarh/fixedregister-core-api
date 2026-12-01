package com.pointregister.maintenance.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** Labour on a work order: hours at a rate, or a flat amount. */
@Entity
@Table(name = "work_order_labour")
public class WorkOrderLabour extends OrganisationRecord {
    public static final String _workOrderId = "workOrderId";
    @Column(name = "work_order_id", nullable = false)
    private UUID workOrderId;

    public static final String _membershipId = "membershipId";
    @Column(name = "membership_id")
    private UUID membershipId;

    public static final String _hours = "hours";
    @Column(name = "hours")
    private BigDecimal hours;

    public static final String _rate = "rate";
    @Column(name = "rate")
    private BigDecimal rate;

    public static final String _amount = "amount";
    @Column(name = "amount", nullable = false)
    private BigDecimal amount;

    public static final String _workDate = "workDate";
    @Column(name = "work_date", nullable = false)
    private LocalDate workDate;

    public static final String _note = "note";
    @Column(name = "note")
    private String note;

    public UUID getWorkOrderId() {
        return workOrderId;
    }

    public void setWorkOrderId(UUID workOrderId) {
        this.workOrderId = workOrderId;
    }

    public UUID getMembershipId() {
        return membershipId;
    }

    public void setMembershipId(UUID membershipId) {
        this.membershipId = membershipId;
    }

    public BigDecimal getHours() {
        return hours;
    }

    public void setHours(BigDecimal hours) {
        this.hours = hours;
    }

    public BigDecimal getRate() {
        return rate;
    }

    public void setRate(BigDecimal rate) {
        this.rate = rate;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public void setAmount(BigDecimal amount) {
        this.amount = amount;
    }

    public LocalDate getWorkDate() {
        return workDate;
    }

    public void setWorkDate(LocalDate workDate) {
        this.workDate = workDate;
    }

    public String getNote() {
        return note;
    }

    public void setNote(String note) {
        this.note = note;
    }

    public static QueryBuilder<WorkOrderLabour> query(EntityManager em) {
        return new QueryBuilder<>(em, WorkOrderLabour.class);
    }
}
