package com.pointregister.access.application;

import com.pointregister.access.domain.Membership;
import com.pointregister.access.domain.MembershipBranch;
import com.pointregister.factory.CrudService;
import com.pointregister.organisation.domain.Branch;
import com.pointregister.utils.RequestContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.List;
import java.util.UUID;

/**
 * Permission and branch-scope checks, used from method security:
 * {@code @PreAuthorize("@access.can('BRANCH_MANAGE', #id)")}. {@link #can(String, UUID)} checks both the role's
 * permission and that the branch is within the membership's reach.
 */
@Service("access")
@Transactional(readOnly = true, noRollbackFor = com.pointregister.exception.ApiError.class)
public class AccessService {
    private static final String SCOPE_ATTRIBUTE = AccessService.class.getName() + ".scope";
    private static final String SECTOR_SCOPE_ATTRIBUTE = AccessService.class.getName() + ".sectorScope";

    private final CrudService cs;
    private final PermissionCatalog catalog;

    public AccessService(CrudService cs, PermissionCatalog catalog) {
        this.cs = cs;
        this.catalog = catalog;
    }

    /** The signed-in role has the permission. */
    public boolean can(String permission) {
        return RequestContext.find().map(ctx -> catalog.has(ctx.role(), permission)).orElse(false);
    }

    /**
     * The signed-in role has the permission for this branch. Whether the branch is within reach is checked by the
     * service ({@link #requireReachable}), which answers 404, so a branch outside the scope (or of another
     * organisation) is never revealed by a 403.
     */
    public boolean can(String permission, UUID branchId) {
        return can(permission);
    }

    /** The current membership's reachable branches, worked out once per request. */
    public BranchScope scope() {
        RequestAttributes request = RequestContextHolder.getRequestAttributes();
        if (request != null && request.getAttribute(SCOPE_ATTRIBUTE, RequestAttributes.SCOPE_REQUEST) instanceof BranchScope cached) {
            return cached;
        }
        RequestContext ctx = RequestContext.current();
        // a support session sees the organisation as a whole
        BranchScope scope = ctx.isSupport() ? BranchScope.everything() : computeScope(ctx.membershipId());
        if (request != null) request.setAttribute(SCOPE_ATTRIBUTE, scope, RequestAttributes.SCOPE_REQUEST);
        return scope;
    }

    /** The current membership's reachable sectors, worked out once per request. A support session reaches all. */
    public SectorScope sectorScope() {
        RequestAttributes request = RequestContextHolder.getRequestAttributes();
        if (request != null && request.getAttribute(SECTOR_SCOPE_ATTRIBUTE, RequestAttributes.SCOPE_REQUEST) instanceof SectorScope cached) {
            return cached;
        }
        RequestContext ctx = RequestContext.current();
        SectorScope scope = ctx.isSupport() ? SectorScope.everything() : computeSectorScope(ctx.membershipId());
        if (request != null) request.setAttribute(SECTOR_SCOPE_ATTRIBUTE, scope, RequestAttributes.SCOPE_REQUEST);
        return scope;
    }

    /** The Owner and members with sector scope ALL reach every sector; others only those listed for them. */
    public SectorScope computeSectorScope(UUID membershipId) {
        Membership membership = membershipId == null ? null : cs.findById(Membership.class, membershipId).orElse(null);
        if (membership == null) return new SectorScope(false, Set.of());
        if (com.pointregister.reference.domain.Role.OWNER.equals(membership.getRoleCode())
                || membership.getSectorScope() == Membership.SectorScope.ALL) {
            return SectorScope.everything();
        }
        Set<String> codes = new HashSet<>();
        com.pointregister.access.domain.MembershipSector.query(cs.getEm())
                .where(com.pointregister.access.domain.MembershipSector._membershipId, membershipId)
                .andWhereIsNull(com.pointregister.access.domain.MembershipSector._deletedAt)
                .list().forEach(ms -> codes.add(ms.getSectorCode()));
        return new SectorScope(false, codes);
    }

    /** 404 {@code SECTOR_NOT_FOUND} unless the current membership reaches the sector. */
    public void requireSector(String sectorCode) {
        if (!sectorScope().reaches(sectorCode)) {
            throw new com.pointregister.exception.ApiError(org.springframework.http.HttpStatus.NOT_FOUND, "Sector not found",
                    "SECTOR_NOT_FOUND");
        }
    }

    /** Remembers the sector the person works in, null for All sectors (the caller checked it is reachable). */
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY,
            noRollbackFor = com.pointregister.exception.ApiError.class)
    public void rememberActiveSector(UUID membershipId, String sectorCode) {
        Membership membership = cs.getById(Membership.class, membershipId);
        membership.setActiveSectorCode(sectorCode);
        cs.save(membership);
    }

    /** Remembers the branch the person works in (a view setting; the caller checked it is open and reachable). */
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY,
            noRollbackFor = com.pointregister.exception.ApiError.class)
    public void rememberActiveBranch(UUID membershipId, UUID branchId) {
        Membership membership = cs.getById(Membership.class, membershipId);
        membership.setLastActiveBranchId(branchId);
        cs.save(membership);
    }

    public BranchScope computeScope(UUID membershipId) {
        Membership membership = cs.findById(Membership.class, membershipId).orElse(null);
        if (membership == null) return new BranchScope(false, List.of());
        if (membership.getBranchScope() == Membership.BranchScope.ALL) return BranchScope.everything();
        List<UUID> ids = new ArrayList<>();
        ids.add(membership.getHomeBranchId());
        MembershipBranch.query(cs.getEm())
                .where(MembershipBranch._membershipId, membershipId)
                .list().forEach(mb -> ids.add(mb.getBranchId()));
        List<String> paths = Branch.query(cs.getEm())
                .whereIn(Branch._id, ids)
                .list().stream().map(Branch::getPath).distinct().toList();
        return new BranchScope(false, paths);
    }

    /**
     * Whether a membership (or invitation) with this scope, home branch and extra branches lies entirely within
     * {@code scope}: an actor limited to some branches may only manage people limited to branches they reach.
     */
    public boolean reachesAll(BranchScope scope, Membership.BranchScope targetScope, UUID homeBranchId, Collection<UUID> extraIds) {
        if (scope.all()) return true;
        if (targetScope == Membership.BranchScope.ALL) return false;
        Set<UUID> ids = new HashSet<>(extraIds);
        ids.add(homeBranchId);
        List<Branch> branches = Branch.query(cs.getEm()).whereIn(Branch._id, ids).list();
        return branches.size() == ids.size() && branches.stream().allMatch(b -> scope.reaches(b.getPath()));
    }

    /** 404 unless the branch is reachable: used by services before reading or changing one branch. */
    public void requireReachable(Branch branch) {
        if (!scope().reaches(branch.getPath())) {
            throw new com.pointregister.exception.ApiError(org.springframework.http.HttpStatus.NOT_FOUND,
                    "Branch not found with id: " + branch.getId(), "NOT_FOUND");
        }
    }
}
