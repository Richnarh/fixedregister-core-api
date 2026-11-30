package com.pointregister.audit.application;

import com.pointregister.audit.AuditIgnore;
import com.pointregister.entities.OrganisationRecord;
import com.pointregister.organisation.domain.Organisation;
import com.pointregister.utils.AppTime;
import com.pointregister.utils.JavaUtils;
import com.pointregister.utils.RequestContext;
import jakarta.annotation.PostConstruct;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.Table;
import jakarta.servlet.http.HttpServletRequest;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.hibernate.event.service.spi.EventListenerRegistry;
import org.hibernate.event.spi.*;
import org.hibernate.persister.entity.EntityPersister;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import tools.jackson.databind.json.JsonMapper;

import java.lang.reflect.Field;
import java.sql.PreparedStatement;
import java.sql.Timestamp;
import java.sql.Types;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Records every insert, update and delete of organisation data in the audit log, in the same transaction and on the
 * same connection (so row-level security applies and the entry commits or rolls back with the change).
 * <p>
 * Changes are stored as {@code { field: [old, new] }}; fields marked {@link AuditIgnore} appear as {@code "changed"}
 * without values, and bookkeeping columns (timestamps, created/updated by, version) are left out. Only tenant data is
 * covered here ({@link OrganisationRecord}s and {@link Organisation}); changes to people, tokens and second factors
 * are written as explicit security events. Bulk native SQL (such as moving a branch subtree) bypasses Hibernate and
 * writes its own entry.
 */
@Component
public class EntityAuditListener implements PostInsertEventListener, PostUpdateEventListener, PostDeleteEventListener {
    /** Bookkeeping, and view settings that are not changes to the organisation's data (the branch someone works in). */
    private static final Set<String> SKIPPED = Set.of("createdAt", "createdBy", "updatedAt", "updatedBy", "version",
            "lastActiveBranchId", "activeSectorCode", "activeAllBranches");
    private static final String IGNORED = "changed";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final EntityManagerFactory emf;
    private final Map<Class<?>, Set<String>> ignoredFields = new ConcurrentHashMap<>();

    public EntityAuditListener(EntityManagerFactory emf) {
        this.emf = emf;
    }

    @PostConstruct
    void register() {
        EventListenerRegistry registry = emf.unwrap(SessionFactoryImplementor.class)
                .getServiceRegistry().getService(EventListenerRegistry.class);
        registry.appendListeners(EventType.POST_INSERT, this);
        registry.appendListeners(EventType.POST_UPDATE, this);
        registry.appendListeners(EventType.POST_DELETE, this);
    }

    @Override
    public void onPostInsert(PostInsertEvent event) {
        Object entity = event.getEntity();
        UUID org = organisationOf(entity);
        if (org == null) return;
        Map<String, Object> changes = new LinkedHashMap<>();
        String[] names = event.getPersister().getPropertyNames();
        Object[] state = event.getState();
        for (int i = 0; i < names.length; i++) {
            if (skip(entity.getClass(), names[i]) || state[i] == null) continue;
            changes.put(names[i], Arrays.asList(null, value(entity.getClass(), names[i], state[i])));
        }
        write(event.getSession(), org, "CREATE", entity, event.getId(), changes);
    }

    @Override
    public void onPostUpdate(PostUpdateEvent event) {
        Object entity = event.getEntity();
        UUID org = organisationOf(entity);
        if (org == null) return;
        Map<String, Object> changes = new LinkedHashMap<>();
        String[] names = event.getPersister().getPropertyNames();
        Object[] before = event.getOldState();
        Object[] after = event.getState();
        int[] dirty = event.getDirtyProperties();
        if (dirty == null) {
            dirty = new int[names.length];
            for (int i = 0; i < names.length; i++) dirty[i] = i;
        }
        for (int i : dirty) {
            Object old = before == null ? null : before[i];
            if (skip(entity.getClass(), names[i]) || Objects.equals(old, after[i])) continue;
            changes.put(names[i], Arrays.asList(value(entity.getClass(), names[i], old), value(entity.getClass(), names[i], after[i])));
        }
        if (changes.isEmpty()) return;
        write(event.getSession(), org, "UPDATE", entity, event.getId(), changes);
    }

    @Override
    public void onPostDelete(PostDeleteEvent event) {
        Object entity = event.getEntity();
        UUID org = organisationOf(entity);
        if (org == null) return;
        Map<String, Object> changes = new LinkedHashMap<>();
        String[] names = event.getPersister().getPropertyNames();
        Object[] state = event.getDeletedState();
        for (int i = 0; state != null && i < names.length; i++) {
            if (skip(entity.getClass(), names[i]) || state[i] == null) continue;
            changes.put(names[i], Arrays.asList(value(entity.getClass(), names[i], state[i]), null));
        }
        write(event.getSession(), org, "DELETE", entity, event.getId(), changes);
    }

    @Override
    public boolean requiresPostCommitHandling(EntityPersister persister) {
        return false;
    }

    // ---- helpers

    private static UUID organisationOf(Object entity) {
        if (entity instanceof OrganisationRecord record) return record.getOrganisationId();
        if (entity instanceof Organisation organisation) return organisation.getId();
        return null;
    }

    private void write(org.hibernate.engine.spi.SharedSessionContractImplementor session, UUID organisationId, String operation, Object entity, Object id,
                       Map<String, Object> changes) {
        HttpServletRequest request = RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs
                ? attrs.getRequest() : null;
        UUID actor = RequestContext.find().map(RequestContext::userId).orElse(null);
        String entityType = entityType(entity.getClass());
        String changesJson = JSON.writeValueAsString(changes);
        // plain JDBC on the session's connection: a JPA query here would flush again from inside the flush
        session.doWork(connection -> {
            try (PreparedStatement ps = connection.prepareStatement("""
                    INSERT INTO audit_log (id, organisation_id, occurred_at, actor_type, actor_id, action, entity_type,
                                           entity_id, changes, ip, user_agent, request_id)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, CAST(? AS jsonb), ?, ?, ?)""")) {
                ps.setObject(1, JavaUtils.genId());
                ps.setObject(2, organisationId);
                ps.setTimestamp(3, Timestamp.from(AppTime.now().toInstant()));
                boolean support = RequestContext.find().map(RequestContext::isSupport).orElse(false);
                ps.setString(4, actor == null ? "SYSTEM" : support ? "PLATFORM_ADMIN" : "USER");
                if (actor == null) ps.setNull(5, Types.OTHER); else ps.setObject(5, actor);
                ps.setString(6, entityType.toUpperCase(Locale.ROOT) + "_" + operation);
                ps.setString(7, entityType);
                if (id instanceof UUID uuid) ps.setObject(8, uuid); else ps.setNull(8, Types.OTHER);
                ps.setString(9, changesJson);
                ps.setString(10, request == null ? null : request.getRemoteAddr());
                String ua = request == null ? null : request.getHeader("User-Agent");
                ps.setString(11, ua == null || ua.length() <= 512 ? ua : ua.substring(0, 512));
                ps.setString(12, request == null ? null : (String) request.getAttribute("requestId"));
                ps.executeUpdate();
            }
        });
    }

    private static String entityType(Class<?> type) {
        Table table = type.getAnnotation(Table.class);
        return table != null && !table.name().isBlank() ? table.name() : type.getSimpleName().toLowerCase(Locale.ROOT);
    }

    private boolean skip(Class<?> type, String property) {
        return SKIPPED.contains(property);
    }

    /** The value as recorded: {@code "changed"} for {@link AuditIgnore} fields, strings for UUIDs, enums and times. */
    private Object value(Class<?> type, String property, Object value) {
        if (value == null) return null;
        if (ignored(type).contains(property)) return IGNORED;
        if (value instanceof UUID[] ids) return Arrays.stream(ids).map(UUID::toString).toList();
        if (value instanceof Number || value instanceof Boolean || value instanceof String) return value;
        return value.toString();
    }

    private Set<String> ignored(Class<?> type) {
        return ignoredFields.computeIfAbsent(type, t -> {
            Set<String> names = new HashSet<>();
            for (Field f : JavaUtils.getAllFields(t)) if (f.isAnnotationPresent(AuditIgnore.class)) names.add(f.getName());
            return names;
        });
    }
}
