package com.pointregister.factory;

import com.pointregister.movement.domain.ThirdParty;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/** The JPQL the builder writes for a trimmed, case-insensitive match (it once left out the "="). */
class QueryBuilderTrimTest {

    @Test
    @SuppressWarnings("unchecked")
    void trimIgnoreCaseComparesTheTrimmedLowerCasedField() {
        EntityManager em = mock(EntityManager.class);
        TypedQuery<ThirdParty> query = mock(TypedQuery.class);
        when(em.createQuery(anyString(), eq(ThirdParty.class))).thenReturn(query);
        when(query.setParameter(anyString(), any())).thenReturn(query);
        when(query.getResultList()).thenReturn(List.of());

        new QueryBuilder<>(em, ThirdParty.class).whereIsNull(ThirdParty._deletedAt)
                .andWhereTrimIgnoreCase(ThirdParty._name, "  Kofi Repairs ").list();

        ArgumentCaptor<String> jpql = ArgumentCaptor.forClass(String.class);
        verify(em).createQuery(jpql.capture(), eq(ThirdParty.class));
        assertThat(jpql.getValue()).containsPattern("LOWER\\(TRIM\\(\\w+\\.name\\)\\) = :param\\d+");
        verify(query).setParameter(anyString(), eq("kofi repairs"));
    }
}
