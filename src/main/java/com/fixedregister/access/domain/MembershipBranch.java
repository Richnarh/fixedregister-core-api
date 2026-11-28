package com.fixedregister.access.domain;

import com.fixedregister.entities.OrganisationRecord;
import com.fixedregister.factory.QueryBuilder;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Table;

import java.util.UUID;

/** An extra branch a {@code SELECTED}-scope membership can reach; access covers the branch's whole subtree. */
@Entity
@Table(name = "membership_branch")
public class MembershipBranch extends OrganisationRecord {
    public static final String _membershipId = "membershipId";
    @Column(name = "membership_id", nullable = false)
    private UUID membershipId;

    public static final String _branchId = "branchId";
    @Column(name = "branch_id", nullable = false)
    private UUID branchId;

    public UUID getMembershipId() {
        return membershipId;
    }

    public void setMembershipId(UUID membershipId) {
        this.membershipId = membershipId;
    }

    public UUID getBranchId() {
        return branchId;
    }

    public void setBranchId(UUID branchId) {
        this.branchId = branchId;
    }

    public static QueryBuilder<MembershipBranch> query(EntityManager em) {
        return new QueryBuilder<>(em, MembershipBranch.class);
    }
}
