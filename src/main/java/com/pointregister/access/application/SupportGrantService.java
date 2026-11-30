package com.pointregister.access.application;

import com.pointregister.exception.ApiError;
import com.pointregister.factory.CrudService;
import com.pointregister.factory.Row;
import com.pointregister.utils.AppTime;
import com.pointregister.utils.CurrentUser;
import com.pointregister.utils.JavaUtils;
import com.pointregister.utils.RequestContext;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Time-limited support access the organisation grants the platform: 1 to 72 hours, a reason, read-only or read and
 * write, optionally to one named platform admin. Creating one needs a sign-in within the last 10 minutes; the
 * organisation can revoke it at any time. Data changes are logged by the entity listener.
 */
@Service
@Transactional(readOnly = true, noRollbackFor = ApiError.class)
public class SupportGrantService {
    private final CrudService cs;

    public SupportGrantService(CrudService cs) {
        this.cs = cs;
    }

    public record GrantRequest(int durationHours, String reason, String access, UUID platformAdminId) {
    }

    public record GrantView(UUID id, String reason, String access, UUID platformAdminId, OffsetDateTime startsAt,
                            OffsetDateTime expiresAt, OffsetDateTime revokedAt, boolean active, String grantedBy) {
    }

    @Transactional
    public GrantView create(GrantRequest request) {
        RequestContext ctx = RequestContext.requireRecentAuth();
        if (request.durationHours() < 1 || request.durationHours() > 72) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Support access lasts 1 to 72 hours.", "DURATION_INVALID");
        }
        String reason = JavaUtils.trimToNull(request.reason());
        if (reason == null || reason.length() > 500) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Say why support needs access (at most 500 characters).", "REASON_REQUIRED");
        }
        String access = request.access() == null ? "READ" : request.access().trim().toUpperCase(Locale.ROOT);
        if (!access.equals("READ") && !access.equals("WRITE")) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Access is READ or WRITE.", "ACCESS_INVALID");
        }
        OffsetDateTime now = AppTime.now();
        UUID id = JavaUtils.genId();
        cs.sql("""
                        INSERT INTO support_grant (id, organisation_id, granted_by, platform_admin_id, reason, access, starts_at, expires_at,
                                                   created_at, created_by)
                        VALUES (:id, :org, :by, CAST(:admin AS uuid), :reason, :access, :start, :end, :start, :byEmail)""")
                .param("id", id)
                .param("org", ctx.organisationId())
                .param("by", ctx.userId())
                .param("admin", request.platformAdminId() == null ? null : request.platformAdminId().toString())
                .param("reason", reason)
                .param("access", access)
                .param("start", now)
                .param("end", now.plusHours(request.durationHours()))
                .param("byEmail", com.pointregister.config.Auditor.current())
                .update();
        cs.sql("""
                        INSERT INTO audit_log (id, organisation_id, occurred_at, actor_type, actor_id, action, entity_type, entity_id, changes)
                        VALUES (:id, :org, :at, 'USER', :actor, 'SUPPORT_GRANT_CREATED', 'support_grant', :grant, CAST(:changes AS jsonb))""")
                .param("id", JavaUtils.genId())
                .param("org", ctx.organisationId())
                .param("at", now)
                .param("actor", ctx.userId())
                .param("grant", id)
                .param("changes", "{\"access\":\"" + access + "\",\"hours\":" + request.durationHours() + "}")
                .update();
        return get(id);
    }

    @Transactional
    public void revoke(UUID id) {
        get(id);
        int changed = cs.sql("UPDATE support_grant SET revoked_at = now(), updated_at = now(), version = version + 1 "
                        + "WHERE id = :id AND organisation_id = :org AND revoked_at IS NULL")
                .param("id", id)
                .param("org", CurrentUser.organisationId())
                .update();
        if (changed > 0) {
            cs.sql("""
                            INSERT INTO audit_log (id, organisation_id, occurred_at, actor_type, actor_id, action, entity_type, entity_id)
                            VALUES (:id, :org, now(), 'USER', :actor, 'SUPPORT_GRANT_REVOKED', 'support_grant', :grant)""")
                    .param("id", JavaUtils.genId())
                    .param("org", CurrentUser.organisationId())
                    .param("actor", CurrentUser.id())
                    .param("grant", id)
                    .update();
        }
    }

    public List<GrantView> list(boolean activeOnly) {
        return cs.sql(SELECT + (activeOnly ? " AND " + ACTIVE : "") + " ORDER BY g.created_at DESC")
                .param("org", CurrentUser.organisationId())
                .list(SupportGrantService::view);
    }

    public GrantView get(UUID id) {
        return cs.sql(SELECT + " AND g.id = :id")
                .param("org", CurrentUser.organisationId())
                .param("id", id)
                .first(SupportGrantService::view)
                .orElseThrow(() -> new ApiError(HttpStatus.NOT_FOUND, "Support grant not found with id: " + id, "NOT_FOUND"));
    }

    private static final String ACTIVE = "g.revoked_at IS NULL AND g.starts_at <= now() AND g.expires_at > now()";
    private static final String SELECT = """
            SELECT g.id, g.reason, g.access, g.platform_admin_id, g.starts_at, g.expires_at, g.revoked_at,
                   (""" + ACTIVE + """
            ) AS active, u.email::text AS granted_by
            FROM support_grant g LEFT JOIN app_user u ON u.id = g.granted_by
            WHERE g.organisation_id = :org""";

    private static GrantView view(Row r) {
        return new GrantView((UUID) r.get("id"), r.getString("reason"), r.getString("access"), (UUID) r.get("platform_admin_id"),
                r.getOffsetDateTime("starts_at"), r.getOffsetDateTime("expires_at"), r.getOffsetDateTime("revoked_at"),
                r.bool("active"), r.getString("granted_by"));
    }
}
