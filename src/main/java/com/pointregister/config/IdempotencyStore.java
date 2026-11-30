package com.pointregister.config;

import com.pointregister.factory.CrudService;
import com.pointregister.utils.JavaUtils;
import com.pointregister.utils.RequestContext;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;

/**
 * The {@code idempotency_key} table (row-level security: the signed-in organisation's rows only). Each step runs in a
 * short transaction of its own, so the key is visible to a concurrent repeat while the first request still runs.
 * Expired keys (older than 24 hours) of the organisation are removed as it uses the table; no background job could,
 * since row-level security shows a job no organisation's rows.
 */
@Component
public class IdempotencyStore {
    public enum Kind { STARTED, REPLAY, MISMATCH, IN_PROGRESS }

    public record Outcome(Kind kind, int statusCode, String body) {
    }

    private final CrudService cs;
    private final TransactionTemplate tx;

    public IdempotencyStore(CrudService cs, PlatformTransactionManager tm) {
        this.cs = cs;
        this.tx = new TransactionTemplate(tm);
        this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public Outcome begin(String key, String requestHash) {
        RequestContext ctx = RequestContext.current();
        {
            return tx.execute(s -> {
                cs.sql("DELETE FROM idempotency_key WHERE organisation_id = :org AND created_at < now() - interval '24 hours'")
                        .param("org", ctx.organisationId())
                        .update();
                // a first request that died without an answer (a crash) does not hold its key for a day
                cs.sql("DELETE FROM idempotency_key WHERE organisation_id = :org AND user_id = :usr AND key = :key "
                                + "AND status_code IS NULL AND created_at < now() - interval '5 minutes'")
                        .param("org", ctx.organisationId())
                        .param("usr", ctx.userId())
                        .param("key", key)
                        .update();
                // ON CONFLICT: of two concurrent first requests one inserts; the other sees the row below
                int inserted = cs.sql("""
                                INSERT INTO idempotency_key (id, organisation_id, user_id, key, request_hash, created_at)
                                VALUES (:id, :org, :usr, :key, :hash, now())
                                ON CONFLICT (organisation_id, user_id, key) DO NOTHING""")
                        .param("id", JavaUtils.genId())
                        .param("org", ctx.organisationId())
                        .param("usr", ctx.userId())
                        .param("key", key)
                        .param("hash", requestHash)
                        .update();
                if (inserted == 1) return new Outcome(Kind.STARTED, 0, null);
                List<Object[]> rows = cs.getEm().createNativeQuery("""
                                SELECT request_hash, status_code, response_body::text FROM idempotency_key
                                WHERE organisation_id = :org AND user_id = :usr AND key = :key""")
                        .setParameter("org", ctx.organisationId())
                        .setParameter("usr", ctx.userId())
                        .setParameter("key", key)
                        .getResultList();
                if (rows.isEmpty()) return new Outcome(Kind.IN_PROGRESS, 0, null);
                Object[] row = rows.getFirst();
                if (!requestHash.equals(row[0])) return new Outcome(Kind.MISMATCH, 0, null);
                if (row[1] == null) return new Outcome(Kind.IN_PROGRESS, 0, null);
                return new Outcome(Kind.REPLAY, ((Number) row[1]).intValue(), (String) row[2]);
            });
        }
    }

    public void complete(String key, int statusCode, String responseBody) {
        RequestContext ctx = RequestContext.current();
        tx.executeWithoutResult(s -> cs.sql("""
                        UPDATE idempotency_key SET status_code = :status, response_body = CAST(:body AS jsonb)
                        WHERE organisation_id = :org AND user_id = :usr AND key = :key""")
                .param("status", statusCode)
                .param("body", responseBody)
                .param("org", ctx.organisationId())
                .param("usr", ctx.userId())
                .param("key", key)
                .update());
    }

    /** The request failed (5xx, or a response that cannot be replayed): the key may be used again. */
    public void abandon(String key) {
        RequestContext ctx = RequestContext.current();
        tx.executeWithoutResult(s -> cs.sql("""
                        DELETE FROM idempotency_key
                        WHERE organisation_id = :org AND user_id = :usr AND key = :key AND status_code IS NULL""")
                .param("org", ctx.organisationId())
                .param("usr", ctx.userId())
                .param("key", key)
                .update());
    }
}
