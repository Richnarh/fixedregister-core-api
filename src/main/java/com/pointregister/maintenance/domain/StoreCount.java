package com.pointregister.maintenance.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;

import java.time.OffsetDateTime;
import java.util.UUID;

/** A count of a store's spare parts: the stock-take screen in parts mode (V56). */
@Entity
@Table(name = "store_count")
public class StoreCount extends OrganisationRecord {
    public enum Status { DRAFT, COUNTING, RECONCILING, CLOSED, CANCELLED }

    public static final String _number = "number";
    @Column(name = "number", nullable = false)
    private String number;

    public static final String _name = "name";
    @Column(name = "name", nullable = false)
    private String name;

    public static final String _storeId = "storeId";
    @Column(name = "store_id", nullable = false)
    private UUID storeId;

    public static final String _status = "status";
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private Status status = Status.DRAFT;

    public static final String _note = "note";
    @Column(name = "note")
    private String note;

    public static final String _startedAt = "startedAt";
    @Column(name = "started_at")
    private OffsetDateTime startedAt;

    public static final String _startedByMembershipId = "startedByMembershipId";
    @Column(name = "started_by_membership_id")
    private UUID startedByMembershipId;

    public static final String _countedAt = "countedAt";
    @Column(name = "counted_at")
    private OffsetDateTime countedAt;

    public static final String _closedAt = "closedAt";
    @Column(name = "closed_at")
    private OffsetDateTime closedAt;

    public static final String _closedByMembershipId = "closedByMembershipId";
    @Column(name = "closed_by_membership_id")
    private UUID closedByMembershipId;

    public String getNumber() {
        return number;
    }

    public void setNumber(String number) {
        this.number = number;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public UUID getStoreId() {
        return storeId;
    }

    public void setStoreId(UUID storeId) {
        this.storeId = storeId;
    }

    public Status getStatus() {
        return status;
    }

    public void setStatus(Status status) {
        this.status = status;
    }

    public String getNote() {
        return note;
    }

    public void setNote(String note) {
        this.note = note;
    }

    public OffsetDateTime getStartedAt() {
        return startedAt;
    }

    public void setStartedAt(OffsetDateTime startedAt) {
        this.startedAt = startedAt;
    }

    public UUID getStartedByMembershipId() {
        return startedByMembershipId;
    }

    public void setStartedByMembershipId(UUID startedByMembershipId) {
        this.startedByMembershipId = startedByMembershipId;
    }

    public OffsetDateTime getCountedAt() {
        return countedAt;
    }

    public void setCountedAt(OffsetDateTime countedAt) {
        this.countedAt = countedAt;
    }

    public OffsetDateTime getClosedAt() {
        return closedAt;
    }

    public void setClosedAt(OffsetDateTime closedAt) {
        this.closedAt = closedAt;
    }

    public UUID getClosedByMembershipId() {
        return closedByMembershipId;
    }

    public void setClosedByMembershipId(UUID closedByMembershipId) {
        this.closedByMembershipId = closedByMembershipId;
    }

    public static QueryBuilder<StoreCount> query(EntityManager em) {
        return new QueryBuilder<>(em, StoreCount.class);
    }
}
