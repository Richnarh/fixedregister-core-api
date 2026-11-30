package com.pointregister.view.application;

import com.pointregister.access.application.AccessService;
import com.pointregister.asset.application.AssetFilter;
import com.pointregister.asset.application.AssetSearch;
import com.pointregister.exception.ApiError;
import com.pointregister.factory.CrudService;
import com.pointregister.utils.RequestContext;
import com.pointregister.view.domain.SavedView;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.*;

/** Who sees, changes and removes a saved view. Mockito only: no Spring, no database. */
class SavedViewServiceTest {
    CrudService cs = mock(CrudService.class);
    AccessService access = mock(AccessService.class);
    AssetSearch search = mock(AssetSearch.class);
    SavedViewService service = new SavedViewService(cs, access, search);
    UUID orgId = UUID.randomUUID();
    UUID me = UUID.randomUUID();
    UUID colleague = UUID.randomUUID();

    @BeforeEach
    void signIn() {
        var auth = new UsernamePasswordAuthenticationToken("user", null, List.of());
        auth.setDetails(new RequestContext(UUID.randomUUID(), orgId, me, "ASSET_MANAGER", List.of("pwd"), Instant.now(), false,
                Instant.now(), null));
        SecurityContextHolder.getContext().setAuthentication(auth);
    }

    @AfterEach
    void signOut() {
        SecurityContextHolder.clearContext();
    }

    private SavedView view(UUID owner, boolean shared) {
        SavedView v = new SavedView();
        v.setId(UUID.randomUUID());
        v.setOrganisationId(orgId);
        v.setOwnerMembershipId(owner);
        v.setName("Desks");
        v.setShared(shared);
        v.setFilters("{\"q\":\"desk\",\"statuses\":[\"IN_USE\"]}");
        v.setColumns("[\"code\",\"name\"]");
        when(cs.findById(SavedView.class, v.getId())).thenReturn(Optional.of(v));
        return v;
    }

    private static void assertCode(org.assertj.core.api.ThrowableAssert.ThrowingCallable call, String code) {
        assertThatThrownBy(call).isInstanceOf(ApiError.class).hasFieldOrPropertyWithValue("details", code);
    }

    @Test
    void aPrivateViewIsItsOwnersAlone() {
        SavedView mine = view(me, false);
        SavedView theirs = view(colleague, false);
        SavedView shared = view(colleague, true);
        assertThat(service.get(mine.getId()).mine()).isTrue();
        assertThat(service.get(mine.getId()).filter().q()).isEqualTo("desk");
        assertThat(service.get(mine.getId()).columns()).containsExactly("code", "name");
        assertCode(() -> service.get(theirs.getId()), "VIEW_NOT_FOUND");
        assertThat(service.get(shared.getId()).mine()).isFalse();
        // removed views are gone
        mine.setDeletedAt(java.time.OffsetDateTime.now());
        assertCode(() -> service.get(mine.getId()), "VIEW_NOT_FOUND");
    }

    @Test
    void onlyTheOwnerChangesAView() {
        SavedView shared = view(colleague, true);
        assertCode(() -> service.update(shared.getId(), new SavedViewService.ViewInput("Mine now", null, null, null, null, null, 0L)), "FORBIDDEN");
        SavedView mine = view(me, false);
        assertCode(() -> service.update(mine.getId(), new SavedViewService.ViewInput("New", null, null, null, null, null, null)), "VERSION_REQUIRED");
        SavedViewService.ViewDetail updated = service.update(mine.getId(), new SavedViewService.ViewInput(null, true, null, List.of("code"), null, null, 0L));
        assertThat(updated.shared()).isTrue();
        assertThat(updated.columns()).containsExactly("code");
        assertThat(updated.name()).isEqualTo("Desks");
    }

    @Test
    void aSharedViewLeftBehindCanBeRemovedByAnAdmin() {
        SavedView shared = view(colleague, true);
        when(access.can("SECTOR_MANAGE")).thenReturn(false);
        assertCode(() -> service.delete(shared.getId(), 0L), "FORBIDDEN");
        when(access.can("SECTOR_MANAGE")).thenReturn(true);
        service.delete(shared.getId(), 0L);
        assertThat(shared.getDeletedAt()).isNotNull();
    }

    @Test
    void aSupportSessionReadsSharedViewsButKeepsNone() {
        SavedView shared = view(colleague, true);
        var auth = new UsernamePasswordAuthenticationToken("support", null, List.of());
        auth.setDetails(new RequestContext(null, orgId, null, "SUPPORT", List.of("pwd"), Instant.now(), false, Instant.now(), null));
        SecurityContextHolder.getContext().setAuthentication(auth);
        assertThat(service.get(shared.getId()).mine()).isFalse();
        assertCode(() -> service.create(new SavedViewService.ViewInput("Mine", false, null, null, null, null, null)), "NOT_IN_SUPPORT_SESSION");
        assertCode(() -> service.delete(shared.getId(), 0L), "NOT_IN_SUPPORT_SESSION");
        verify(cs, never()).save(any());
    }

    @Test
    void aViewWhoseFilterCannotBeReadIsNotRunAsMatchEverything() {
        SavedView broken = view(me, false);
        broken.setFilters("{\"statuses\":[\"LOST_IN_SPACE\"]}");
        assertCode(() -> service.run(broken.getId(), org.springframework.data.domain.PageRequest.of(0, 25)), "VIEW_FILTER_UNREADABLE");
        verifyNoInteractions(search);
        // a readable one runs with the runner's own reach, empty rather than 404 for what they cannot see
        SavedView fine = view(me, false);
        service.run(fine.getId(), org.springframework.data.domain.PageRequest.of(0, 25));
        verify(search).searchWithin(any(), any(), any(), anyBoolean());
    }

    @Test
    void aStoredFilterIsCheckedBeforeItIsSaved() {
        AssetFilter bad = AssetFilter.none();
        doThrow(new ApiError(org.springframework.http.HttpStatus.BAD_REQUEST, "bad", "FIELD_UNKNOWN")).when(search).check(bad, "price");
        assertCode(() -> service.create(new SavedViewService.ViewInput(" ", false, null, null, null, null, null)), "NAME_REQUIRED");
        assertCode(() -> service.create(new SavedViewService.ViewInput("Mine", false, null, List.of("salary"), null, null, null)), "COLUMN_UNKNOWN");
        assertCode(() -> service.create(new SavedViewService.ViewInput("Mine", false, bad, null, "price", null, null)), "FIELD_UNKNOWN");
        verify(cs, never()).save(any());
    }
}
