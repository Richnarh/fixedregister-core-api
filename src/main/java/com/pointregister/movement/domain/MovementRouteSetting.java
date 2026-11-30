package com.pointregister.movement.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;

import java.util.UUID;

/**
 * Expected days in transit: the organisation's default (no branches) or one route's (from and to branch; the same
 * branch for moves within it).
 */
@Entity
@Table(name = "movement_route_setting")
public class MovementRouteSetting extends OrganisationRecord {


    public static final String _fromBranchId = "fromBranchId";
    @Column(name = "from_branch_id", updatable = false)
    private UUID fromBranchId;

    public static final String _toBranchId = "toBranchId";
    @Column(name = "to_branch_id", updatable = false)
    private UUID toBranchId;

    public static final String _expectedDays = "expectedDays";
    @Column(name = "expected_days", nullable = false)
    private int expectedDays;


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

    public int getExpectedDays() {
        return expectedDays;
    }

    public void setExpectedDays(int expectedDays) {
        this.expectedDays = expectedDays;
    }

    public static QueryBuilder<MovementRouteSetting> query(EntityManager em) {
        return new QueryBuilder<>(em, MovementRouteSetting.class);
    }
}
