package com.pointregister.asset.application;

import com.pointregister.access.application.AccessService;
import com.pointregister.access.application.BranchScope;
import com.pointregister.asset.domain.Asset;
import com.pointregister.factory.CrudService;
import com.pointregister.organisation.domain.Branch;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/** Who may see a file on an asset or one of its events: whoever reaches the asset's branch. Mockito only. */
class AssetMediaTargetsTest {
    CrudService cs = mock(CrudService.class, RETURNS_DEEP_STUBS);
    AccessService access = mock(AccessService.class);
    AssetMediaTargets targets = new AssetMediaTargets(cs, access);

    UUID east = UUID.randomUUID();
    Asset desk;

    @BeforeEach
    void data() {
        Branch b = new Branch();
        b.setId(east);
        b.setPath("b1.b2");
        when(cs.findById(Branch.class, east)).thenReturn(Optional.of(b));
        desk = new Asset();
        desk.setId(UUID.randomUUID());
        desk.setBranchId(east);
        desk.setSectorCode("EDUCATION");
        when(cs.findById(Asset.class, desk.getId())).thenReturn(Optional.of(desk));
        when(access.sectorScope()).thenReturn(com.pointregister.access.application.SectorScope.everything());
    }

    @Test
    void aFileOnAnAssetOfASectorOutOfReachIsNotSeen() {
        when(access.scope()).thenReturn(BranchScope.everything());
        when(access.sectorScope()).thenReturn(new com.pointregister.access.application.SectorScope(false, java.util.Set.of("GENERAL_BUSINESS")));
        assertThat(targets.canSee("asset", desk.getId())).isFalse();
        when(access.sectorScope()).thenReturn(new com.pointregister.access.application.SectorScope(false, java.util.Set.of("EDUCATION")));
        assertThat(targets.canSee("asset", desk.getId())).isTrue();
    }

    @Test
    void theAssetModuleOwnsAssetsAndTheirEvents() {
        assertThat(targets.types()).containsExactlyInAnyOrder("asset", "asset_event");
    }

    @Test
    void aFileOnAnAssetIsSeenByWhoeverReachesItsBranch() {
        when(access.scope()).thenReturn(new BranchScope(false, List.of("b1.b2")));
        assertThat(targets.canSee("asset", desk.getId())).isTrue();
        when(access.scope()).thenReturn(new BranchScope(false, List.of("b1.b3")));
        assertThat(targets.canSee("asset", desk.getId())).isFalse();
        when(access.scope()).thenReturn(BranchScope.everything());
        // unknown (or another organisation's, filtered out), removed, or of no known type
        assertThat(targets.canSee("asset", UUID.randomUUID())).isFalse();
        assertThat(targets.canSee("asset", null)).isFalse();
        assertThat(targets.canSee("branch", desk.getId())).isFalse();
        assertThat(targets.canSee(null, desk.getId())).isFalse();
        desk.setDeletedAt(OffsetDateTime.now());
        assertThat(targets.canSee("asset", desk.getId())).isFalse();
    }

    @Test
    void aFileOnAnEventFollowsTheEventsAsset() {
        when(access.scope()).thenReturn(BranchScope.everything());
        when(cs.sql(anyString()).param(anyString(), any()).scalar(UUID.class)).thenReturn(desk.getId());
        assertThat(targets.canSee("asset_event", UUID.randomUUID())).isTrue();
        when(cs.sql(anyString()).param(anyString(), any()).scalar(UUID.class)).thenReturn(null);
        assertThat(targets.canSee("asset_event", UUID.randomUUID())).isFalse();
    }
}
