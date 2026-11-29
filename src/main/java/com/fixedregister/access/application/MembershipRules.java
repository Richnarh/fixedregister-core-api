package com.fixedregister.access.application;

import com.fixedregister.access.api.AccessRecords.BranchRef;
import com.fixedregister.access.domain.Membership;
import com.fixedregister.access.domain.MembershipBranch;
import com.fixedregister.exception.ApiError;
import com.fixedregister.factory.CrudService;
import com.fixedregister.organisation.domain.Branch;
import com.fixedregister.reference.application.ReferenceService;
import com.fixedregister.reference.domain.Role;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

/**
 * The rules shared by invitations and member changes: which roles an actor may hand out, which branches a member
 * may be given, and writing a membership's extra branches.
 */
@Service
public class MembershipRules {
    private final CrudService cs;
    private final ReferenceService reference;
    private final AccessService access;

    public MembershipRules(CrudService cs, ReferenceService reference, AccessService access) {
        this.cs = cs;
        this.reference = reference;
        this.access = access;
    }

    /** The role must exist; Owner is never handed out here (only by ownership transfer). */
    public String checkAssignableRole(String roleCode) {
        String code = roleCode == null ? null : roleCode.trim().toUpperCase(Locale.ROOT);
        if (code == null || !reference.roleExists(code)) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Choose a valid role.", "ROLE_INVALID");
        }
        if (Role.OWNER.equals(code)) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Ownership is handed over with Transfer ownership.", "USE_OWNERSHIP_TRANSFER");
        }
        return code;
    }

    /**
     * The branches a member is given: the home branch is required, open and within the actor's reach; extra branches
     * (only for {@code SELECTED}) must be within reach too. An actor limited to some branches cannot grant {@code ALL}.
     * Returns the distinct extra branch ids, without the home branch.
     */
    @Transactional(propagation = Propagation.MANDATORY, readOnly = true, noRollbackFor = com.fixedregister.exception.ApiError.class)
    public List<UUID> checkBranches(UUID homeBranchId, Membership.BranchScope scope, Collection<UUID> extraIds) {
        if (homeBranchId == null) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Choose the member's home branch.", "BRANCH_REQUIRED");
        }
        Branch home = reachableBranch(homeBranchId);
        if (!home.isActive()) {
            throw new ApiError(HttpStatus.CONFLICT, "The home branch is closed. Choose an open branch.", "BRANCH_CLOSED");
        }
        if (scope == Membership.BranchScope.ALL) {
            if (!access.scope().all()) {
                throw new ApiError(HttpStatus.FORBIDDEN, "You can only give access to the branches you can reach.", "FORBIDDEN");
            }
            return List.of();
        }
        LinkedHashSet<UUID> extras = new LinkedHashSet<>(extraIds == null ? List.of() : extraIds);
        extras.remove(homeBranchId);
        for (UUID id : extras) reachableBranch(id);
        return List.copyOf(extras);
    }

    /** Replaces a membership's extra branches. */
    @Transactional(propagation = Propagation.MANDATORY, noRollbackFor = com.fixedregister.exception.ApiError.class)
    public void replaceBranches(Membership membership, List<UUID> branchIds) {
        MembershipBranch.query(cs.getEm())
                .where(MembershipBranch._membershipId, membership.getId())
                .delete();
        for (UUID branchId : branchIds) {
            MembershipBranch row = new MembershipBranch();
            row.setOrganisationId(membership.getOrganisationId());
            row.setMembershipId(membership.getId());
            row.setBranchId(branchId);
            cs.save(row);
        }
    }

    public List<UUID> extraBranchIds(UUID membershipId) {
        return MembershipBranch.query(cs.getEm())
                .where(MembershipBranch._membershipId, membershipId)
                .list().stream().map(MembershipBranch::getBranchId).toList();
    }

    /** Id, name and status of each branch, keeping the order given; unknown ids are left out. */
    public Map<UUID, BranchRef> branchRefs(Collection<UUID> ids) {
        if (ids.isEmpty()) return Map.of();
        Map<UUID, BranchRef> refs = new HashMap<>();
        Branch.query(cs.getEm()).whereIn(Branch._id, new HashSet<>(ids)).list()
                .forEach(b -> refs.put(b.getId(), new BranchRef(b.getId(), b.getName(), b.getStatus().name())));
        return refs;
    }

    private Branch reachableBranch(UUID id) {
        Branch branch = cs.findById(Branch.class, id)
                .orElseThrow(() -> new ApiError(HttpStatus.NOT_FOUND, "Branch not found with id: " + id, "NOT_FOUND"));
        access.requireReachable(branch);
        return branch;
    }

    /** Sector codes as stored: trimmed, in capitals, blanks dropped, each once, sorted. */
    public static List<String> sectorCodes(List<String> requested) {
        if (requested == null) return List.of();
        java.util.TreeSet<String> out = new java.util.TreeSet<>();
        for (String c : requested) {
            if (c == null) continue;
            String code = c.trim().toUpperCase(java.util.Locale.ROOT);
            if (!code.isEmpty()) out.add(code);
        }
        return List.copyOf(out);
    }
}
