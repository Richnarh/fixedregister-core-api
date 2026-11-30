package com.pointregister.access.application;

import com.pointregister.access.domain.Membership;
import com.pointregister.factory.CrudService;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

/** The branch switcher's choice: one branch, or All branches (a view setting kept on the membership). */
class ActiveBranchTest {
    CrudService cs = mock(CrudService.class);
    AccessService access = new AccessService(cs, mock(PermissionCatalog.class));
    UUID memberId = UUID.randomUUID();
    Membership member = new Membership();

    @Test
    void allBranchesIsRememberedAndAChosenBranchClearsIt() {
        when(cs.getById(Membership.class, memberId)).thenReturn(member);
        UUID tema = UUID.randomUUID();
        access.rememberActiveBranch(memberId, tema);
        assertThat(member.isActiveAllBranches()).isFalse();
        assertThat(member.getLastActiveBranchId()).isEqualTo(tema);

        // All branches keeps the last branch, so switching back lands where the person was
        access.rememberActiveBranch(memberId, null);
        assertThat(member.isActiveAllBranches()).isTrue();
        assertThat(member.getLastActiveBranchId()).isEqualTo(tema);

        UUID accra = UUID.randomUUID();
        access.rememberActiveBranch(memberId, accra);
        assertThat(member.isActiveAllBranches()).isFalse();
        assertThat(member.getLastActiveBranchId()).isEqualTo(accra);
        verify(cs, times(3)).save(member);
    }
}
