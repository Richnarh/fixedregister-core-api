package com.pointregister.factory;

import com.pointregister.config.OrganisationTenancy;
import com.pointregister.entities.OrganisationRecord;
import com.pointregister.exception.ApiError;
import com.pointregister.utils.RequestContext;
import jakarta.annotation.PostConstruct;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityNotFoundException;
import jakarta.persistence.PersistenceContext;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;

/**
 * Save, find, delete and count on JPA entities: the default way to reach the database (see CLAUDE.md).
 * <p>
 * Reads run in read-only transactions, so the tenant context is always set for row-level security.
 */
@Service
@Transactional(readOnly = true, noRollbackFor = com.pointregister.exception.ApiError.class)
public class CrudService {
    @PersistenceContext
    private EntityManager em;

    @PostConstruct
    public void init() {
        setEm(em);
    }

    /**
     * Runs a read outside the signed-in organisation's Hibernate filter (@TenantId), in a short read-only session of
     * its own. Row-level security still applies: only rows the transaction's tenant context allows come back.
     * Entities it returns are detached.
     */
    public <R> R readAsSystem(Function<EntityManager, R> work) {
        org.hibernate.SessionFactory factory = em.getEntityManagerFactory().unwrap(org.hibernate.SessionFactory.class);
        try (org.hibernate.Session session = factory.withOptions()
                .tenantIdentifier((Object) OrganisationTenancy.SYSTEM).openSession()) {
            session.setDefaultReadOnly(true);
            return work.apply(session);
        }
    }

    @Transactional
    public <T> T save(T entity) {
        if (entity == null) {
            throw new IllegalArgumentException("Entity cannot be null");
        }

        Object id = em.getEntityManagerFactory()
                .getPersistenceUnitUtil()
                .getIdentifier(entity);

        if (id == null || !em.contains(entity) && isNew(entity)) {
            em.persist(entity);
            return entity;
        } else {
            return em.merge(entity);
        }
    }

    /** An entity with an id assigned up front but never saved (version 0 and no created_at). */
    private static boolean isNew(Object entity) {
        return entity instanceof com.pointregister.entities.BaseModel model
                && model.getVersion() == 0 && model.getCreatedAt() == null;
    }

    @Transactional
    public <T> List<T> saveAll(Collection<T> entities) {
        if (entities == null || entities.isEmpty()) {
            return List.of();
        }
        return entities.stream()
                .map(this::save)
                .toList();
    }

    /**
     * Finds an entity by id. On a signed-in request a record ({@link OrganisationRecord}) of another organisation is
     * treated as not found, so other organisations' ids always answer 404, never 403. Not in the system context,
     * whose work binds the organisation it acts on itself.
     */
    public <T, ID> Optional<T> findById(Class<T> entityClass, ID id) {
        if (id == null) return Optional.empty();
        T entity = em.find(entityClass, id);
        // the system context (switching organisation) acts on the organisation it bound itself, not the token's:
        // row-level security still limits it to that one
        if (entity instanceof OrganisationRecord record && !com.pointregister.config.SystemContext.active()) {
            Optional<UUID> org = RequestContext.find().map(RequestContext::organisationId);
            // a record saved in this transaction gets its organisation (the tenant id) only when it is flushed
            if (org.isPresent() && record.getOrganisationId() != null && !org.get().equals(record.getOrganisationId())) {
                return Optional.empty();
            }
        }
        return Optional.ofNullable(entity);
    }

    public <T, ID> T getById(Class<T> entityClass, ID id) {
        return findById(entityClass, id)
                .orElseThrow(() -> new ApiError(HttpStatus.NOT_FOUND,
                        entityClass.getSimpleName() + " not found with id: " + id, "NOT_FOUND"));
    }

    public <T> List<T> findAll(Class<T> entityClass) {
        String jpql = "SELECT e FROM " + entityClass.getSimpleName() + " e";
        return em.createQuery(jpql, entityClass).getResultList();
    }

    @Transactional
    public <T, ID> void deleteById(Class<T> entityClass, ID id) {
        T entity = getById(entityClass, id);
        em.remove(em.contains(entity) ? entity : em.merge(entity));
    }

    @Transactional
    public <T> void delete(T entity) {
        if (entity == null) return;
        if (!em.contains(entity)) {
            entity = em.merge(entity);
        }
        em.remove(entity);
    }

    @Transactional
    public <T> void deleteAll(Collection<T> entities) {
        if (entities == null || entities.isEmpty()) return;
        entities.forEach(this::delete);
    }

    public <T> List<T> findBy(QueryBuilder<T> builder) {
        return builder.list();
    }

    public <T> Optional<T> findOneBy(QueryBuilder<T> builder) {
        return Optional.ofNullable(builder.execute());
    }

    public <T> T getOneBy(QueryBuilder<T> builder) {
        return findOneBy(builder)
                .orElseThrow(() -> new EntityNotFoundException("No entity found matching the query"));
    }

    public <T> long countBy(QueryBuilder<T> builder) {
        return builder.count();
    }

    @Transactional
    public <T> int deleteBy(QueryBuilder<T> builder) {
        return builder.delete();
    }

    public <T> void refresh(T entity) {
        if (entity != null) {
            em.refresh(entity);
        }
    }

    public <T> void detach(T entity) {
        if (entity != null) {
            em.detach(entity);
        }
    }

    @Transactional
    public void flush() {
        em.flush();
    }

    @Transactional
    public void flushAndClear() {
        em.flush();
        em.clear();
    }

    @Transactional
    public <T> int batchSave(Collection<T> entities, int batchSize) {
        if (entities == null || entities.isEmpty()) return 0;

        int count = 0;
        for (T entity : entities) {
            save(entity);
            count++;
            if (count % batchSize == 0) {
                em.flush();
                em.clear();
            }
        }
        em.flush();
        em.clear();
        return count;
    }

    /**
     * A native SQL query read as {@link Row}s; bind with {@code .param}/{@code .paramIn}, then {@code .list(mapper)},
     * {@code .first(mapper)}, {@code .scalar(type)}, {@code .count()} or {@code .update()}. Native SQL bypasses
     * {@code @TenantId} (row-level security still applies): filter tenant tables by {@code organisation_id} yourself.
     */
    public QueryBuilder<Row> sql(String sql) {
        return QueryBuilder.sql(em, sql);
    }

    public EntityManager getEm() {
        return em;
    }

    public void setEm(EntityManager em) {
        this.em = em;
    }
}
