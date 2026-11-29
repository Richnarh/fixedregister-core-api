package com.fixedregister.asset.application;

import com.fixedregister.access.application.AccessService;
import com.fixedregister.access.application.MemberService;
import com.fixedregister.catalogue.application.CategoryService;
import com.fixedregister.exception.ApiError;
import com.fixedregister.factory.CrudService;
import com.fixedregister.location.application.LocationService;
import com.fixedregister.media.application.MediaService;
import com.fixedregister.organisation.application.BranchService;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

/** The label module's entry points, before any database work. Mockito only. */
class AssetServiceTest {
    CrudService cs = mock(CrudService.class);
    AccessService access = mock(AccessService.class);
    AssetService service = new AssetService(cs, access, mock(BranchService.class), mock(LocationService.class),
            mock(MemberService.class), mock(CategoryService.class), mock(AssetCodeService.class), mock(MediaService.class));

    @Test
    void labelsForNothingAreNothing() {
        assertThat(service.labelInfo(List.of())).isEmpty();
        assertThat(service.labelInfo(null)).isEmpty();
        assertThat(service.scan(" ")).isEmpty();
        assertThat(service.scan(null)).isEmpty();
        assertThat(service.views(List.of())).isEmpty();
        assertThat(service.views(null)).isEmpty();
        verifyNoInteractions(cs, access);
    }

    @Test
    void tooManyLabelsAreRefusedBeforeAnyLookup() {
        List<UUID> ids = new ArrayList<>();
        for (int i = 0; i <= AssetService.LABEL_MAX; i++) ids.add(UUID.randomUUID());
        assertThatThrownBy(() -> service.labelInfo(ids)).isInstanceOf(ApiError.class)
                .satisfies(e -> assertThat(((ApiError) e).getDetails()).isEqualTo("TOO_MANY_ASSETS"));
        verifyNoInteractions(cs, access);
    }
}
