package com.pointregister.access.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Table;

import java.util.UUID;

/** A sector a member limited to some sectors (sector scope SELECTED) reaches. */
@Entity
@Table(name = "membership_sector")
public class MembershipSector extends OrganisationRecord {
    public static final String _membershipId = "membershipId";
    @Column(name = "membership_id", nullable = false)
    private UUID membershipId;

    public static final String _sectorCode = "sectorCode";
    @Column(name = "sector_code", nullable = false)
    private String sectorCode;

    public UUID getMembershipId() {
        return membershipId;
    }

    public void setMembershipId(UUID membershipId) {
        this.membershipId = membershipId;
    }

    public String getSectorCode() {
        return sectorCode;
    }

    public void setSectorCode(String sectorCode) {
        this.sectorCode = sectorCode;
    }

    public static QueryBuilder<MembershipSector> query(EntityManager em) {
        return new QueryBuilder<>(em, MembershipSector.class);
    }
}
