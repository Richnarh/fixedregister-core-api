package com.fixedregister.config;

import com.fixedregister.utils.RequestContext;
import jakarta.persistence.EntityManagerFactory;
import org.springframework.orm.jpa.EntityManagerHolder;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Starts every JPA transaction with the request's tenant context set on its connection, so row-level security
 * returns and accepts only the active organisation's rows (see {@link TenantSession}).
 * <p>
 * A transaction without a signed-in request binds nothing: the policies then match no tenant rows, which is the
 * safe failure. Queries outside a transaction have no context either, so all reads are
 * {@code @Transactional(readOnly = true)}.
 */
public class TenantTransactionManager extends JpaTransactionManager {

    public TenantTransactionManager(EntityManagerFactory emf) {
        super(emf);
    }

    @Override
    protected void doBegin(Object transaction, TransactionDefinition definition) {
        super.doBegin(transaction, definition);
        if (SystemContext.active()) return;
        RequestContext.find().ifPresent(ctx -> {
            EntityManagerHolder holder = (EntityManagerHolder) TransactionSynchronizationManager.getResource(obtainEntityManagerFactory());
            if (holder != null) {
                TenantSession.bind(holder.getEntityManager(), ctx.organisationId(), ctx.userId());
            }
        });
    }
}
