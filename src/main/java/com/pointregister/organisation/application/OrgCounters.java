package com.pointregister.organisation.application;

import com.pointregister.factory.CrudService;
import com.pointregister.utils.JavaUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/** Per-organisation counters ({@code org_counter}): branch labels now, asset codes in Phase 2. */
@Service
public class OrgCounters {
    public static final String BRANCH_LABEL = "branch_label";

    private final CrudService cs;

    public OrgCounters(CrudService cs) {
        this.cs = cs;
    }

    /** The counter's next value (1 for a new counter). Concurrent callers get distinct values. */
    @Transactional(propagation = Propagation.MANDATORY, noRollbackFor = com.pointregister.exception.ApiError.class)
    public long next(UUID organisationId, String name) {
        // ON CONFLICT upsert: one statement, row-locked, so two branches created at once never share a label
        Long value = cs.sql("""
                        INSERT INTO org_counter (id, organisation_id, name, value, created_at)
                        VALUES (:id, :org, :name, 1, now())
                        ON CONFLICT (organisation_id, name)
                        DO UPDATE SET value = org_counter.value + 1, updated_at = now(), version = org_counter.version + 1
                        RETURNING value""")
                .param("id", JavaUtils.genId())
                .param("org", organisationId)
                .param("name", name)
                .scalar(Long.class);
        if (value == null) throw new IllegalStateException("Counter " + name + " did not return a value");
        return value;
    }

    /**
     * Takes {@code count} consecutive values at once and returns the first (1 for a new counter); the caller owns
     * first .. first + count - 1. Same locking as {@link #next}.
     */
    @Transactional(propagation = Propagation.MANDATORY, noRollbackFor = com.pointregister.exception.ApiError.class)
    public long nextBlock(UUID organisationId, String name, int count) {
        if (count < 1) throw new IllegalArgumentException("count must be at least 1");
        Long last = cs.sql("""
                        INSERT INTO org_counter (id, organisation_id, name, value, created_at)
                        VALUES (:id, :org, :name, :n, now())
                        ON CONFLICT (organisation_id, name)
                        DO UPDATE SET value = org_counter.value + :n, updated_at = now(), version = org_counter.version + 1
                        RETURNING value""")
                .param("id", JavaUtils.genId())
                .param("org", organisationId)
                .param("name", name)
                .param("n", (long) count)
                .scalar(Long.class);
        if (last == null) throw new IllegalStateException("Counter " + name + " did not return a value");
        return last - count + 1;
    }
}
