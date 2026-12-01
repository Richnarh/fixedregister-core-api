package com.pointregister.search.application;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** The global search's pure parts: LIKE escaping and the reach clauses. No Spring, no database. */
class GlobalSearchTest {

    @Test
    void wildcardsTypedAreLiteral() {
        assertThat(GlobalSearch.escape("50%_off\\x")).isEqualTo("50\\%\\_off\\\\x");
    }

    @Test
    void reachNarrowsOnlyWhenLimited() {
        GlobalSearch.Scope all = new GlobalSearch.Scope(null, null);
        assertThat(all.branchIn("a.branch_id")).isEmpty();
        assertThat(all.sectorIn("a.sector_code")).isEmpty();

        GlobalSearch.Scope limited = new GlobalSearch.Scope(List.of(), List.of("EDUCATION"));
        assertThat(limited.branchIn("a.branch_id")).isEqualTo(" AND a.branch_id IN (:branches)");
        var p = new HashMap<String, Object>();
        limited.into(p);
        // no branch in reach matches nothing, never everything
        assertThat(p.get("branches")).isEqualTo(List.of(new UUID(0, 0)));
        assertThat(p.get("sectors")).isEqualTo(List.of("EDUCATION"));
    }
}
