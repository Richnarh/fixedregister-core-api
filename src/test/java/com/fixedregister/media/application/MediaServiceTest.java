package com.fixedregister.media.application;

import com.fixedregister.access.application.AccessService;
import com.fixedregister.exception.ApiError;
import com.fixedregister.factory.CrudService;
import com.fixedregister.media.domain.Media;
import com.fixedregister.storage.Uploads;
import com.fixedregister.utils.RequestContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

/** Who sees a file, attaching and locking, and the checks on a confirmed upload. Mockito only: no Spring, no database. */
class MediaServiceTest {
    CrudService cs = mock(CrudService.class);
    Uploads uploads = mock(Uploads.class);
    AccessService access = mock(AccessService.class);
    /** The asset register's side: assets in reach are the ones in this set. */
    Set<UUID> reachableAssets = new java.util.HashSet<>();
    MediaTargets assets = new MediaTargets() {
        @Override
        public Set<String> types() {
            return Set.of("asset", "asset_event");
        }

        @Override
        public boolean canSee(String targetType, UUID targetId) {
            return reachableAssets.contains(targetId);
        }
    };
    org.springframework.transaction.PlatformTransactionManager transactions = mock(org.springframework.transaction.PlatformTransactionManager.class);
    MediaService service = new MediaService(cs, uploads, access, List.of(assets), transactions);

    UUID org = UUID.randomUUID();
    UUID me = UUID.randomUUID();
    UUID colleague = UUID.randomUUID();

    @BeforeEach
    void signIn() {
        signInAs(me);
    }

    @AfterEach
    void signOut() {
        SecurityContextHolder.clearContext();
    }

    private void signInAs(UUID user) {
        var auth = new UsernamePasswordAuthenticationToken(user.toString(), null, List.of());
        auth.setDetails(new RequestContext(user, org, UUID.randomUUID(), "ASSET_MANAGER", List.of("pwd"), Instant.now(), false,
                Instant.now(), null));
        SecurityContextHolder.getContext().setAuthentication(auth);
    }

    private Media file(UUID uploadedBy) {
        Media m = new Media();
        m.setId(UUID.randomUUID());
        m.setOrganisationId(org);
        m.setKind(Media.Kind.PHOTO);
        m.setContentType("image/png");
        m.setSizeBytes(10);
        m.setSha256("a".repeat(64));
        m.setStorageKey("org/" + org + "/media/" + UUID.randomUUID() + ".png");
        m.setUploadedBy(uploadedBy);
        when(cs.findById(Media.class, m.getId())).thenReturn(Optional.of(m));
        return m;
    }

    private static void assertCode(org.assertj.core.api.ThrowableAssert.ThrowingCallable call, String code) {
        assertThatThrownBy(call).isInstanceOf(ApiError.class).hasFieldOrPropertyWithValue("details", code);
    }

    @Test
    void anUnattachedFileIsSeenOnlyByItsUploader() {
        Media mine = file(me);
        Media theirs = file(colleague);
        assertThat(service.get(mine.getId()).id()).isEqualTo(mine.getId());
        assertCode(() -> service.get(theirs.getId()), "MEDIA_NOT_FOUND");
        assertCode(() -> service.get(UUID.randomUUID()), "MEDIA_NOT_FOUND");
        // and a removed one is gone for everyone
        mine.setDeletedAt(java.time.OffsetDateTime.now());
        assertCode(() -> service.get(mine.getId()), "MEDIA_NOT_FOUND");
    }

    @Test
    void anAttachedFileIsSeenByWhoeverSeesItsRecord() {
        UUID asset = UUID.randomUUID();
        Media photo = file(colleague);
        photo.setTargetType("asset");
        photo.setTargetId(asset);
        photo.setAttachedAt(java.time.OffsetDateTime.now());
        assertCode(() -> service.get(photo.getId()), "MEDIA_NOT_FOUND");
        reachableAssets.add(asset);
        assertThat(service.get(photo.getId()).targetId()).isEqualTo(asset);
        // a target type no module owns is never visible
        photo.setTargetType("asset_event");
        MediaService noOwners = new MediaService(cs, uploads, access, List.of(), transactions);
        assertCode(() -> noOwners.get(photo.getId()), "MEDIA_NOT_FOUND");
        // a module answers only for the types it owns
        MediaTargets assetsOnly = new MediaTargets() {
            @Override
            public Set<String> types() {
                return Set.of("asset");
            }

            @Override
            public boolean canSee(String targetType, UUID targetId) {
                return true;
            }
        };
        assertCode(() -> new MediaService(cs, uploads, access, List.of(assetsOnly), transactions).get(photo.getId()), "MEDIA_NOT_FOUND");
    }

    @Test
    void attachingTakesOnlyYourOwnFileAndKeepsItWhereItIs() {
        UUID asset = UUID.randomUUID();
        Media mine = file(me);
        MediaService.MediaView attached = service.attach(mine.getId(), "asset", asset, false);
        assertThat(attached.targetId()).isEqualTo(asset);
        assertThat(attached.attachedAt()).isNotNull();
        assertThat(attached.locked()).isFalse();
        // again on the same record: nothing changes; on another: refused
        assertThat(service.attach(mine.getId(), "asset", asset, false).targetId()).isEqualTo(asset);
        // on a record the caller cannot see: it does not exist for them; on one they can see: already attached
        assertCode(() -> service.attach(mine.getId(), "asset", UUID.randomUUID(), false), "MEDIA_NOT_FOUND");
        reachableAssets.add(asset);
        assertCode(() -> service.attach(mine.getId(), "asset", UUID.randomUUID(), false), "MEDIA_ATTACHED");
        // someone else's upload, an unknown id
        Media theirs = file(colleague);
        assertCode(() -> service.attach(theirs.getId(), "asset", asset, false), "MEDIA_NOT_FOUND");
        assertCode(() -> service.attach(UUID.randomUUID(), "asset", asset, false), "MEDIA_NOT_FOUND");
        assertThatThrownBy(() -> service.attach(mine.getId(), "branch", asset, false)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void evidenceIsLockedAndThenNeverChanged() {
        UUID event = UUID.randomUUID();
        reachableAssets.add(event);
        when(access.can("ASSET_EDIT")).thenReturn(true);
        Media evidence = file(me);
        MediaService.MediaView locked = service.attach(evidence.getId(), "asset_event", event, true);
        assertThat(locked.locked()).isTrue();
        assertThat(locked.lockedAt()).isNotNull();
        assertCode(() -> service.updateCaption(evidence.getId(), "Changed", 0L), "MEDIA_LOCKED");
        assertCode(() -> service.delete(evidence.getId(), 0L), "MEDIA_LOCKED");
        assertThat(evidence.getDeletedAt()).isNull();
        verify(uploads, never()).delete(anyString());
    }

    @Test
    void changingAFileOnARecordNeedsAssetEdit() {
        UUID asset = UUID.randomUUID();
        reachableAssets.add(asset);
        Media photo = file(colleague);
        photo.setTargetType("asset");
        photo.setTargetId(asset);
        photo.setAttachedAt(java.time.OffsetDateTime.now());
        when(access.can("ASSET_EDIT")).thenReturn(false);
        // the permission is checked before anything else is revealed
        assertCode(() -> service.updateCaption(photo.getId(), "Front view", 99L), "FORBIDDEN");
        when(access.can("ASSET_EDIT")).thenReturn(true);
        assertCode(() -> service.updateCaption(photo.getId(), "Front view", null), "VERSION_REQUIRED");
        assertCode(() -> service.updateCaption(photo.getId(), "x", photo.getVersion() + 1), "VERSION_CONFLICT");
        assertThat(service.updateCaption(photo.getId(), "  Front view ", photo.getVersion()).caption()).isEqualTo("Front view");
    }

    @Test
    void aConfirmedFileMustMatchTheClientsChecksum() {
        String key = "org/" + org + "/media/incoming/f.png";
        Uploads.Confirmed stored = new Uploads.Confirmed("org/" + org + "/media/f.png", 10, "image/png", "b".repeat(64));
        when(uploads.confirmFile(eq(org), eq("media"), eq(key), anyLong(), anySet())).thenReturn(stored);

        assertCode(() -> service.confirm(Media.Kind.PHOTO, key, "f.png", null, "c".repeat(64)), "CHECKSUM_MISMATCH");
        verify(uploads).delete(stored.key());
        verify(cs, never()).save(any());

        assertCode(() -> service.confirm(Media.Kind.PHOTO, key, "f.png", null, "not-hex"), "CHECKSUM_INVALID");
        assertCode(() -> service.confirm(null, key, "f.png", null, null), "KIND_REQUIRED");

        MediaService.MediaView saved = service.confirm(Media.Kind.PHOTO, key, "C:\\Users\\me\\Desk 4.png", " Front ", "B".repeat(64));
        assertThat(saved.sha256()).isEqualTo("b".repeat(64));
        assertThat(saved.fileName()).isEqualTo("Desk 4.png");
        assertThat(saved.caption()).isEqualTo("Front");
        assertThat(saved.uploadedBy()).isEqualTo(me);
        assertThat(saved.targetId()).isNull();
    }

    @Test
    void aFileWhoseRowCannotBeWrittenIsRemovedAgain() {
        String key = "org/" + org + "/media/incoming/g.png";
        Uploads.Confirmed stored = new Uploads.Confirmed("org/" + org + "/media/g.png", 10, "image/png", "d".repeat(64));
        when(uploads.confirmFile(eq(org), eq("media"), eq(key), anyLong(), anySet())).thenReturn(stored);
        doThrow(new IllegalStateException("database down")).when(cs).flush();
        assertThatThrownBy(() -> service.confirm(Media.Kind.PHOTO, key, null, null, null)).hasMessage("database down");
        verify(uploads).delete(stored.key());
    }
}
