package com.pointregister.access.application;

import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/** The sectors a membership reaches: all of the organisation's, or the listed ones. */
public record SectorScope(boolean all, Set<String> codes) {
    public SectorScope {
        codes = codes == null ? Set.of() : Set.copyOf(codes);
    }

    public static SectorScope everything() {
        return new SectorScope(true, Set.of());
    }

    public boolean reaches(String sectorCode) {
        return all || (sectorCode != null && codes.contains(sectorCode));
    }

    /**
     * Whether a grant of these sectors stays within this scope: everything for a scope of every sector; otherwise only
     * a grant of listed sectors, all of them reached (never a grant of every sector).
     */
    public boolean reachesAll(boolean grantAll, Collection<String> grantCodes) {
        if (all) return true;
        if (grantAll) return false;
        for (String c : grantCodes) if (!codes.contains(c)) return false;
        return true;
    }

    /** Of these sector codes, the reachable ones, sorted. */
    public List<String> filter(Collection<String> sectorCodes) {
        TreeSet<String> out = new TreeSet<>();
        for (String c : sectorCodes) if (reaches(c)) out.add(c);
        return List.copyOf(out);
    }
}
