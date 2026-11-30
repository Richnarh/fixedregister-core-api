package com.pointregister.access.application;

import java.util.List;

/**
 * The branches a membership can reach: everything ({@code all}), or the subtrees under {@code paths} (the home
 * branch's path plus those of the selected branches).
 */
public record BranchScope(boolean all, List<String> paths) {

    public static BranchScope everything() {
        return new BranchScope(true, List.of());
    }

    /** Whether a branch with this ltree path lies in one of the reachable subtrees. */
    public boolean reaches(String branchPath) {
        if (all) return true;
        if (branchPath == null) return false;
        for (String p : paths) {
            if (branchPath.equals(p) || branchPath.startsWith(p + ".")) return true;
        }
        return false;
    }

    /** The paths as a PostgreSQL array literal, for {@code path <@ ANY(CAST(:paths AS ltree[]))}. */
    public String sqlArray() {
        return "{" + String.join(",", paths) + "}";
    }
}
