package com.pointregister.biological.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** A count of a group, against the quantity it held (V65). */
@Entity
@Table(name = "bio_count")
public class BioCount extends OrganisationRecord {
    public static final String _groupId = "groupId";
    @Column(name = "group_id", nullable = false)
    private UUID groupId;

    public static final String _countedOn = "countedOn";
    @Column(name = "counted_on", nullable = false)
    private LocalDate countedOn;

    public static final String _expected = "expected";
    @Column(name = "expected", nullable = false)
    private BigDecimal expected;

    public static final String _counted = "counted";
    @Column(name = "counted", nullable = false)
    private BigDecimal counted;

    public static final String _movementId = "movementId";
    @Column(name = "movement_id")
    private UUID movementId;

    public static final String _note = "note";
    @Column(name = "note")
    private String note;

    public static final String _byMembershipId = "byMembershipId";
    @Column(name = "by_membership_id")
    private UUID byMembershipId;

    public UUID getGroupId() {
        return groupId;
    }

    public void setGroupId(UUID groupId) {
        this.groupId = groupId;
    }

    public LocalDate getCountedOn() {
        return countedOn;
    }

    public void setCountedOn(LocalDate countedOn) {
        this.countedOn = countedOn;
    }

    public BigDecimal getExpected() {
        return expected;
    }

    public void setExpected(BigDecimal expected) {
        this.expected = expected;
    }

    public BigDecimal getCounted() {
        return counted;
    }

    public void setCounted(BigDecimal counted) {
        this.counted = counted;
    }

    public UUID getMovementId() {
        return movementId;
    }

    public void setMovementId(UUID movementId) {
        this.movementId = movementId;
    }

    public String getNote() {
        return note;
    }

    public void setNote(String note) {
        this.note = note;
    }

    public UUID getByMembershipId() {
        return byMembershipId;
    }

    public void setByMembershipId(UUID byMembershipId) {
        this.byMembershipId = byMembershipId;
    }

    public static QueryBuilder<BioCount> query(EntityManager em) {
        return new QueryBuilder<>(em, BioCount.class);
    }
}
