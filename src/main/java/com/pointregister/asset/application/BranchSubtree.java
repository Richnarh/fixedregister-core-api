package com.pointregister.asset.application;

import com.pointregister.exception.ApiError;
import com.pointregister.organisation.application.BranchService;
import com.pointregister.utils.CurrentUser;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.UUID;

/**
 * The active branch (and sector) on a list: that branch and those below it. The active branch is a view setting, not access: the
 * person's reach still applies on top, and a branch out of reach (or of another organisation) is 404
 * {@code BRANCH_NOT_FOUND}.
 */
@Component
class BranchSubtree {
    private final BranchService branches;
    private final com.pointregister.access.application.AccessService access;

    BranchSubtree(BranchService branches, com.pointregister.access.application.AccessService access) {
        this.branches = branches;
        this.access = access;
    }

    /**
     * The active sector: a sector code, upper-cased and within the person's sectors (404 {@code SECTOR_NOT_FOUND}
     * otherwise); null for none (every reachable sector).
     */
    String sector(String sector) {
        if (sector == null || sector.isBlank()) return null;
        String code = sector.strip().toUpperCase(java.util.Locale.ROOT);
        access.requireSector(code);
        return code;
    }

    /** {@code AND <column> = :activeSector} for an active sector (checked as {@link #sector}); nothing for none. */
    String sectorCondition(String sector, String column, Map<String, Object> params) {
        String code = sector(sector);
        if (code == null) return "";
        params.put("activeSector", code);
        return " AND " + column + " = :activeSector";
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
