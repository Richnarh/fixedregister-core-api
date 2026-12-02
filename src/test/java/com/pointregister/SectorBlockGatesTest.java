package com.pointregister;

import com.pointregister.access.application.AccessService;
import com.pointregister.asset.application.AssetLedger;
import com.pointregister.biological.application.BiologicalService;
import com.pointregister.booking.application.BookingService;
import com.pointregister.catalogue.application.SectorFeatures;
import com.pointregister.exception.ApiError;
import com.pointregister.factory.CrudService;
import com.pointregister.geo.application.GeoService;
import com.pointregister.inspection.application.InspectionService;
import com.pointregister.maintenance.application.FaultRequestService;
import com.pointregister.media.application.MediaService;
import com.pointregister.organisation.application.BranchService;
import com.pointregister.organisation.application.OrgCounters;
import com.pointregister.site.application.SiteService;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

/** Each Phase 9 block refuses its entry points when the organisation's sectors do not switch it on. */
class SectorBlockGatesTest {
    private final SectorFeatures off = mock(SectorFeatures.class);

    SectorBlockGatesTest() {
        when(off.enabled(anyString())).thenReturn(false);
    }

    @Test
    void everyBlockAnswersFeatureNotEnabled() {
        CrudService cs = mock(CrudService.class);
        AccessService access = mock(AccessService.class);
        BranchService branches = mock(BranchService.class);
        AssetLedger ledger = mock(AssetLedger.class);
        GeoService geo = new GeoService(cs, access, branches, ledger, off);
        InspectionService inspections = new InspectionService(cs, access, branches, ledger, geo, mock(MediaService.class),
                mock(FaultRequestService.class), mock(OrgCounters.class), off);
        BookingService bookings = new BookingService(cs, access, branches, ledger, mock(OrgCounters.class), inspections, off);
        SiteService sites = new SiteService(cs, access, branches, ledger, geo, inspections, off);
        BiologicalService bio = new BiologicalService(cs, access, branches, List.of(), off);
        UUID id = UUID.randomUUID();

        refused(() -> geo.map(null, null, null, null));
        refused(() -> geo.create(null));
        refused(() -> inspections.start(null));
        refused(() -> inspections.templates(null, null));
        refused(() -> bookings.create(null));
        refused(() -> bookings.utilisation(null, null, null, null));
        refused(() -> sites.createSite(null));
        refused(() -> sites.place(id, null));
        refused(() -> bio.createGroup(null));
        refused(() -> bio.value(id, null));
        verifyNoInteractions(cs);
    }

    private static void refused(Runnable r) {
        assertThatThrownBy(r::run).isInstanceOf(ApiError.class).extracting(e -> ((ApiError) e).getDetails()).isEqualTo("FEATURE_NOT_ENABLED");
    }
}
