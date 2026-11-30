package com.pointregister.asset.application;

import com.pointregister.access.application.AccessService;
import com.pointregister.access.application.SectorScope;
import com.pointregister.exception.ApiError;
import com.pointregister.factory.CrudService;
import com.pointregister.media.application.MediaService;
import com.pointregister.media.domain.Media;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

/** The checks EvidenceService makes before any database work. Mockito only: no Spring, no database. */
class EvidenceServiceTest {
    CrudService cs = mock(CrudService.class);
    AccessService access = mock(AccessService.class);
    EvidenceService service = new EvidenceService(cs, access, mock(AssetService.class), mock(MediaService.class),
            mock(com.pointregister.organisation.application.BranchService.class));

    @Test
    void aRuleIsCheckedBeforeAnythingIsReadOrWritten() {
        assertThat(code(() -> service.create(new EvidenceService.NewRule(null, null, "MEDIA_ATTACHED", null, 1, null))))
                .isEqualTo("EVENT_TYPE_INVALID");
        assertThat(code(() -> service.create(new EvidenceService.NewRule(null, null, "REGISTERED", null, 0, null))))
                .isEqualTo("MIN_COUNT_INVALID");
        assertThat(code(() -> service.create(new EvidenceService.NewRule(null, null, "REGISTERED", null, 1, "x".repeat(201)))))
                .isEqualTo("DESCRIPTION_TOO_LONG");
        assertThat(code(() -> service.create(new EvidenceService.NewRule(null, UUID.randomUUID(), "REGISTERED", Media.Kind.PHOTO, 1, null))))
                .isEqualTo("SECTOR_REQUIRED");
        verifyNoInteractions(cs);
    }

    @Test
    void aRuleForEverySectorNeedsSomeoneWhoReachesThemAll() {
        when(access.sectorScope()).thenReturn(new SectorScope(false, Set.of("EDUCATION")));
        ApiError e = error(() -> service.create(new EvidenceService.NewRule(null, null, "REGISTERED", Media.Kind.PHOTO, 1, null)));
        assertThat(e.getStatus()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(e.getDetails()).isEqualTo("SECTOR_OUT_OF_SCOPE");
        verifyNoInteractions(cs);
    }

    @Test
    void aSectorOutOfReachIs404WhetherOrNotItIsEnabled() {
        doThrow(new ApiError(HttpStatus.NOT_FOUND, "Sector not found", "SECTOR_NOT_FOUND")).when(access).requireSector("GENERAL_BUSINESS");
        assertThat(code(() -> service.create(new EvidenceService.NewRule("general_business", null, "REGISTERED", null, 1, null))))
                .isEqualTo("SECTOR_NOT_FOUND");
        // reach is checked before the sector is looked up, so nothing tells an enabled sector from an unknown one
        verifyNoInteractions(cs);
    }

    @Test
    void evidenceNeedsAnEventAndAFile() {
        assertThat(code(() -> service.attach(null, UUID.randomUUID()))).isEqualTo("EVENT_REQUIRED");
        assertThat(code(() -> service.attach(UUID.randomUUID(), null))).isEqualTo("MEDIA_REQUIRED");
        verifyNoInteractions(cs);
    }

    private static String code(Runnable r) {
        return error(r).getDetails();
    }

    private static ApiError error(Runnable r) {
        try {
            r.run();
        } catch (ApiError e) {
            return e;
        }
        throw new AssertionError("no ApiError");
    }
}
