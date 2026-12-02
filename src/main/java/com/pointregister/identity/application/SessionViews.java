package com.pointregister.identity.application;

import com.pointregister.access.application.AccessService;
import com.pointregister.access.application.BranchScope;
import com.pointregister.access.application.PermissionCatalog;
import com.pointregister.access.domain.Membership;
import com.pointregister.factory.CrudService;
import com.pointregister.identity.api.AuthRecords.*;
import com.pointregister.identity.domain.AppUser;
import com.pointregister.organisation.api.BranchDTO;
import com.pointregister.organisation.domain.Branch;
import com.pointregister.organisation.domain.Organisation;
import com.pointregister.utils.JavaUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Comparator;
import java.util.Map;
import java.util.HashMap;
import java.util.UUID;

/**
 * Builds the session view returned by sign-in and {@code GET /me}: who the person is, the active organisation and
 * membership, and where they land: their active branch is the last branch they used if they can still reach it
 * (and it is open), otherwise their home branch.
 */
@Service
public class SessionViews {
    private final CrudService cs;
    private final AccessService access;
    private final PermissionCatalog permissions;

    private final WorkEmailService workEmails;

    public SessionViews(CrudService cs, AccessService access, PermissionCatalog permissions, WorkEmailService workEmails) {
        this.workEmails = workEmails;
        this.cs = cs;
        this.access = access;
        this.permissions = permissions;
    }

    /** Needs a transaction bound to the membership's organisation. */
    @Transactional(propagation = Propagation.MANDATORY, readOnly = true, noRollbackFor = com.pointregister.exception.ApiError.class)
    public SessionView build(AppUser user, Membership membership) {
        Organisation organisation = cs.getById(Organisation.class, membership.getOrganisationId());
        BranchScope scope = access.computeScope(membership.getId());
        List<Branch> reachable = reachableBranches(membership.getOrganisationId(), scope);

        Branch home = cs.findById(Branch.class, membership.getHomeBranchId()).orElse(null);
        Branch active = null;
        if (membership.getLastActiveBranchId() != null) {
            active = reachable.stream().filter(b -> b.getId().equals(membership.getLastActiveBranchId())).findFirst().orElse(null);
        }
        if (active == null) active = home;
        // All branches: no single branch is the view
        boolean all = membership.isActiveAllBranches();
        if (all) active = null;

        // the sector switcher: the enabled sectors this membership reaches, and the one chosen (if still reachable)
        com.pointregister.access.application.SectorScope sectors = access.computeSectorScope(membership.getId());
        Map<String, com.pointregister.catalogue.domain.Sector> catalogue = new HashMap<>();
        com.pointregister.catalogue.domain.Sector.query(cs.getEm()).list().forEach(s -> catalogue.put(s.getCode(), s));
        // the membership's own organisation, named: sign-in, refresh and switching run outside the tenant filter, and
        // row-level security must not be the only guard (a connection that bypasses it would list every organisation's)
        List<SectorRef> accessibleSectors = com.pointregister.catalogue.domain.OrganisationSector.query(cs.getEm())
                .where(com.pointregister.catalogue.domain.OrganisationSector._organisationId, membership.getOrganisationId())
                .andWhereIsNull(com.pointregister.catalogue.domain.OrganisationSector._deletedAt)
                .list().stream()
                .map(com.pointregister.catalogue.domain.OrganisationSector::getSectorCode)
                .distinct()
                .filter(sectors::reaches)
                .sorted(Comparator.comparingInt((String c) -> catalogue.containsKey(c) ? catalogue.get(c).getSortOrder() : 0)
                        .thenComparing(Comparator.naturalOrder()))
                .map(c -> new SectorRef(c, catalogue.containsKey(c) ? catalogue.get(c).getName() : c))
                .toList();
        String activeSector = membership.getActiveSectorCode() != null
                && accessibleSectors.stream().anyMatch(s -> s.code().equals(membership.getActiveSectorCode()))
                ? membership.getActiveSectorCode() : null;

        return new SessionView(
                new UserView(user.getId(), user.getEmail(), user.getFullName(), user.isEmailVerified(),
                        user.getPhoneE164(), user.getPhoneVerifiedAt() != null, user.isMfaEnabled(),
                        user.getNotificationEmailVerifiedAt() == null ? null : user.getNotificationEmail(),
                        workEmails.needsWorkEmail(user)),
                new OrganisationView(organisation.getId(), organisation.getCode(), organisation.getName(),
                        organisation.getStatus().name(), organisation.getVerificationStatus().name()),
                new MembershipView(membership.getId(), membership.getRoleCode(), membership.getBranchScope().name(),
                        List.copyOf(permissions.permissionsOf(membership.getRoleCode())),
                        sectors.all() ? "ALL" : "SELECTED"),
                dto(home), dto(active),
                reachable.stream().map(SessionViews::dto).toList(),
                activeSector, accessibleSectors, all);
    }

    /** The open branches the scope reaches, by path (so the tree order is kept). */
    private List<Branch> reachableBranches(UUID organisationId, BranchScope scope) {
        if (scope.all()) {
            return Branch.query(cs.getEm())
                    .where(Branch._organisationId, organisationId)
                    .andWhere(Branch._status, Branch.Status.ACTIVE)
                    .orderByAsc(Branch._path)
                    .list();
        }
        if (scope.paths().isEmpty()) return List.of();
        return Branch.query(cs.getEm())
                .nativeQuery("""
                        SELECT * FROM branch
                        WHERE organisation_id = :org AND status = 'ACTIVE' AND path <@ ANY(CAST(:paths AS ltree[]))
                        ORDER BY path""")
                .param("org", organisationId)
                .param("paths", scope.sqlArray())
                .list();
    }

    private static BranchDTO dto(Branch branch) {
        return branch == null ? null : JavaUtils.copyNonNull(branch, new BranchDTO());
    }
}
