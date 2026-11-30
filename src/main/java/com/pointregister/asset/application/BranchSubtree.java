package com.pointregister.asset.application;

import com.pointregister.exception.ApiError;
import com.pointregister.organisation.application.BranchService;
import com.pointregister.utils.CurrentUser;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.UUID;

/**
 * The active branch on a list: that branch and those below it. The active branch is a view setting, not access: the
 * person's reach still applies on top, and a branch out of reach (or of another organisation) is 404
 * {@code BRANCH_NOT_FOUND}.
 */
@Component
class BranchSubtree {
    private final BranchService branches;

    BranchSubtree(BranchService branches) {
        this.branches = branches;
    }

    /**
     * {@code AND <column> IN (the branch and those below it)}, its parameters put into {@code params}; nothing for no
     * branch.
     */
    String condition(UUID branchId, String column, Map<String, Object> params) {
        if (branchId == null) return "";
        params.put("subtreeOrg", CurrentUser.organisationId());
        params.put("subtreePath", path(branchId));
        return " AND " + column + " IN (SELECT sb.id FROM branch sb WHERE sb.organisation_id = :subtreeOrg"
                + " AND sb.path <@ CAST(:subtreePath AS ltree))";
    }

    /** The branch's tree path, if it is within reach; 404 {@code BRANCH_NOT_FOUND} otherwise. */
    String path(UUID branchId) {
        try {
            return branches.getReachable(branchId).getPath();
        } catch (ApiError e) {
            throw new ApiError(HttpStatus.NOT_FOUND, "Branch not found", "BRANCH_NOT_FOUND");
        }
    }
}
