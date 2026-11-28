package com.fixedregister.audit.application;

import com.fixedregister.factory.CrudService;
import com.fixedregister.utils.AppTime;
import com.fixedregister.utils.JavaUtils;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Writes the organisation's append-only audit log ({@code audit_log}: asset_app may only INSERT and SELECT).
 * Entries are written in the caller's transaction, so they commit or roll back with the change they describe.
 * <p>
 * Phase 1 writes security events and the main organisation, branch and membership changes from the services.
 * The generic Hibernate listener that records every entity change ({@code { field: [old, new] }}) comes in week 6.
 */
@Service
public class AuditService {
    public enum ActorType { USER, PLATFORM_ADMIN, SYSTEM }

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final CrudService cs;

    public AuditService(CrudService cs) {
        this.cs = cs;
    }

    /** Records an action by a user of the organisation. {@code changes} may be null. */
    @Transactional(propagation = Propagation.MANDATORY, noRollbackFor = com.fixedregister.exception.ApiError.class)
    public void record(UUID organisationId, UUID actorId, String action, String entityType, UUID entityId,
                       Map<String, ?> changes) {
        boolean support = com.fixedregister.utils.RequestContext.find().map(com.fixedregister.utils.RequestContext::isSupport).orElse(false);
        write(organisationId, actorId == null ? ActorType.SYSTEM : support ? ActorType.PLATFORM_ADMIN : ActorType.USER,
                actorId, action, entityType, entityId, changes);
    }

    @Transactional(propagation = Propagation.MANDATORY, noRollbackFor = com.fixedregister.exception.ApiError.class)
    public void write(UUID organisationId, ActorType actorType, UUID actorId, String action, String entityType,
                      UUID entityId, Map<String, ?> changes) {
        HttpServletRequest request = currentRequest();
        // native INSERT: audit rows are never read back through JPA, and asset_app cannot update them
        cs.sql("""
                        INSERT INTO audit_log (id, organisation_id, occurred_at, actor_type, actor_id, action, entity_type,
                                               entity_id, changes, ip, user_agent, request_id)
                        VALUES (:id, :org, :at, :actorType, CAST(:actorId AS uuid), :action, :entityType,
                                CAST(:entityId AS uuid), CAST(:changes AS jsonb), :ip, :ua, :requestId)""")
                .param("id", JavaUtils.genId())
                .param("org", organisationId)
                .param("at", AppTime.now())
                .param("actorType", actorType.name())
                .param("actorId", actorId == null ? null : actorId.toString())
                .param("action", action)
                .param("entityType", entityType)
                .param("entityId", entityId == null ? null : entityId.toString())
                .param("changes", changes == null ? null : JSON.writeValueAsString(changes))
                .param("ip", request == null ? null : request.getRemoteAddr())
                .param("ua", request == null ? null : truncate(request.getHeader("User-Agent")))
                .param("requestId", request == null ? null : (String) request.getAttribute("requestId"))
                .update();
    }

    /**
     * A security event about a person, in the audit log of every organisation they are an active member of (a failed
     * sign-in, a lock, a password reset). Binds each organisation in turn, then restores the binding it found.
     */
    @Transactional(propagation = Propagation.MANDATORY, noRollbackFor = com.fixedregister.exception.ApiError.class)
    public void recordForUser(UUID userId, String action, Map<String, ?> changes) {
        Object[] bound = (Object[]) cs.getEm().createNativeQuery(
                "SELECT current_setting('app.current_org', true), current_setting('app.current_user', true)").getSingleResult();
        try {
            com.fixedregister.config.TenantSession.bind(cs.getEm(), null, userId);
            List<UUID> organisations = cs.sql("SELECT organisation_id FROM membership WHERE user_id = :user AND status = 'ACTIVE'")
                    .param("user", userId)
                    .list(row -> (UUID) row.get(0));
            for (UUID org : organisations) {
                com.fixedregister.config.TenantSession.bind(cs.getEm(), org, userId);
                write(org, ActorType.USER, userId, action, "app_user", userId, changes);
            }
        } finally {
            // back to the organisation and person the transaction had, for any work after this
            com.fixedregister.config.TenantSession.bind(cs.getEm(), uuidOrNull(bound[0]), uuidOrNull(bound[1]));
        }
    }

    private static UUID uuidOrNull(Object value) {
        return value == null || value.toString().isBlank() ? null : UUID.fromString(value.toString());
    }

    private static String truncate(String s) {
        return s == null || s.length() <= 512 ? s : s.substring(0, 512);
    }

    private static HttpServletRequest currentRequest() {
        return RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs ? attrs.getRequest() : null;
    }
}
