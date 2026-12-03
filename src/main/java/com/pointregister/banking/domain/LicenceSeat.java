package com.pointregister.banking.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

/** A seat of a software licence given to a device or a person, from when to when. */
@Entity
@Table(name = "licence_seat")
public class LicenceSeat extends OrganisationRecord {
    public static final String _licenceId = "licenceId";
    @Column(name = "licence_id", nullable = false)
    private UUID licenceId;

    public static final String _assetId = "assetId";
    @Column(name = "asset_id")
    private UUID assetId;

    public static final String _membershipId = "membershipId";
    @Column(name = "membership_id")
    private UUID membershipId;

    public static final String _assignedAt = "assignedAt";
    @Column(name = "assigned_at", nullable = false)
    private OffsetDateTime assignedAt;

    public static final String _releasedAt = "releasedAt";
    @Column(name = "released_at")
    private OffsetDateTime releasedAt;

    public static final String _note = "note";
    @Column(name = "note")
    private String note;

    public UUID getLicenceId() {
        return licenceId;
    }

    public void setLicenceId(UUID licenceId) {
        this.licenceId = licenceId;
    }

    public UUID getAssetId() {
        return assetId;
    }

    public void setAssetId(UUID assetId) {
        this.assetId = assetId;
    }

    public UUID getMembershipId() {
        return membershipId;
    }

    public void setMembershipId(UUID membershipId) {
        this.membershipId = membershipId;
    }

    public OffsetDateTime getAssignedAt() {
        return assignedAt;
    }

    public void setAssignedAt(OffsetDateTime assignedAt) {
        this.assignedAt = assignedAt;
    }

    public OffsetDateTime getReleasedAt() {
        return releasedAt;
    }

    public void setReleasedAt(OffsetDateTime releasedAt) {
        this.releasedAt = releasedAt;
    }

    public String getNote() {
        return note;
    }

    public void setNote(String note) {
        this.note = note;
    }

    public static QueryBuilder<LicenceSeat> query(EntityManager em) {
        return new QueryBuilder<>(em, LicenceSeat.class);
    }
}
