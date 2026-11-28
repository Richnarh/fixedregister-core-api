package com.fixedregister.access.application;

import com.fixedregister.access.domain.Membership;
import com.fixedregister.factory.CrudService;
import com.fixedregister.organisation.domain.Organisation;
import com.fixedregister.utils.RequestContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Checks on every authenticated request that the token's membership is still active, still has the token's role,
 * and that its organisation is not suspended. Runs after the JWT filter has set the context, so row-level security
 * already applies.
 */
@Service
public class MembershipGuard {
    public static final String ACCESS_REVOKED = "ACCESS_REVOKED";
    public static final String ORGANISATION_SUSPENDED = "ORGANISATION_SUSPENDED";
    public static final String PERMISSIONS_CHANGED = "PERMISSIONS_CHANGED";

    private final CrudService cs;

    public MembershipGuard(CrudService cs) {
        this.cs = cs;
    }

    /** Null when the request may go on, else the denial code. */
    @Transactional(readOnly = true)
    public String denialFor(RequestContext ctx) {
        Membership membership = cs.findById(Membership.class, ctx.membershipId()).orElse(null);
        if (membership == null || !membership.isActive() || !membership.getUserId().equals(ctx.userId())) {
            return ACCESS_REVOKED;
        }
        Organisation organisation = cs.findById(Organisation.class, ctx.organisationId()).orElse(null);
        if (organisation == null) return ACCESS_REVOKED;
        if (organisation.getStatus() == Organisation.Status.SUSPENDED) return ORGANISATION_SUSPENDED;
        if (!membership.getRoleCode().equals(ctx.role())) return PERMISSIONS_CHANGED;
        return null;
    }
}
