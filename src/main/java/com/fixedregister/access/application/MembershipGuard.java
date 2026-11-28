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
    /** The organisation now requires two-factor authentication of this person, who has none yet. */
    public static final String MFA_ENROLMENT_REQUIRED = "MFA_ENROLMENT_REQUIRED";
    /** The organisation requires two-factor authentication and this session did not pass it: sign in again. */
    public static final String MFA_REQUIRED = "MFA_REQUIRED";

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
        // a covered session that did not pass 2FA (policy turned on, a new role, or a session from before enrolment)
        // ends at its next request
        if (!ctx.enrolOnly() && organisation.getMfaPolicy().covers(membership.getRoleCode()) && !ctx.amr().contains("mfa")) {
            com.fixedregister.identity.domain.AppUser user = cs.findById(com.fixedregister.identity.domain.AppUser.class, ctx.userId()).orElse(null);
            return user != null && user.isMfaEnabled() ? MFA_REQUIRED : MFA_ENROLMENT_REQUIRED;
        }
        return null;
    }
}
