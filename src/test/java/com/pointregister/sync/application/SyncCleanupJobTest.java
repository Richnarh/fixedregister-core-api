package com.pointregister.sync.application;

import com.pointregister.factory.CrudService;
import com.pointregister.factory.QueryBuilder;
import com.pointregister.factory.Row;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** The daily clean-up: old revoked sessions, then each organisation's old tombstones with it bound. Mockito only. */
class SyncCleanupJobTest {
    static final OffsetDateTime NOW = OffsetDateTime.of(2026, 12, 1, 3, 0, 0, 0, ZoneOffset.UTC);

    @Test
    void oldRowsGoOrganisationByOrganisation() {
        CrudService cs = mock(CrudService.class);
        EntityManager em = mock(EntityManager.class);
        when(cs.getEm()).thenReturn(em);
        when(em.createNativeQuery(anyString())).thenReturn(mock(Query.class, RETURNS_SELF));
        @SuppressWarnings("unchecked")
        QueryBuilder<Row> sessions = mock(QueryBuilder.class, RETURNS_SELF);
        @SuppressWarnings("unchecked")
        QueryBuilder<Row> orgs = mock(QueryBuilder.class, RETURNS_SELF);
        @SuppressWarnings("unchecked")
        QueryBuilder<Row> tombstones = mock(QueryBuilder.class, RETURNS_SELF);
        when(cs.sql(startsWith("DELETE FROM revoked_session"))).thenReturn(sessions);
        when(cs.sql(startsWith("SELECT sync_orgs_with_old_tombstones"))).thenReturn(orgs);
        when(cs.sql(startsWith("DELETE FROM sync_tombstone"))).thenReturn(tombstones);
        when(sessions.update()).thenReturn(2);
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        when(orgs.list(any())).thenReturn(List.of(a, b));
        when(tombstones.update()).thenReturn(3);

        int removed = new SyncCleanupJob(cs, mock(PlatformTransactionManager.class)).clean(NOW);

        assertThat(removed).isEqualTo(2 + 3 + 3);
        verify(sessions).param("before", NOW.minus(SyncRules.REVOKED_SESSION_RETENTION));
        verify(tombstones).param("org", a);
        verify(tombstones).param("org", b);
        verify(tombstones, times(2)).param("before", NOW.minus(SyncRules.TOMBSTONE_RETENTION));
    }
}
