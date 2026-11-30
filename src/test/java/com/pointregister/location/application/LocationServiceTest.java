package com.pointregister.location.application;

import com.pointregister.access.application.AccessService;
import com.pointregister.access.application.BranchScope;
import com.pointregister.audit.application.AuditService;
import com.pointregister.exception.ApiError;
import com.pointregister.factory.CrudService;
import com.pointregister.location.api.LocationDTO;
import com.pointregister.location.domain.Location;
import com.pointregister.organisation.application.BranchService;
import com.pointregister.organisation.application.OrgCounters;
import com.pointregister.organisation.domain.Branch;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

/** Reach and branch checks of locations, and create's input checks. Mockito only: no Spring, no database. */
class LocationServiceTest {
    // deep stubs: the native lock statement is a chain of builder calls
    CrudService cs = mock(CrudService.class, RETURNS_DEEP_STUBS);
    AccessService access = mock(AccessService.class);
    BranchService branches = mock(BranchService.class);
    LocationService service = new LocationService(cs, access, branches, mock(OrgCounters.class), mock(AuditService.class),
            List.of());

    UUID east = UUID.randomUUID();
    UUID west = UUID.randomUUID();
    Location room;

    @BeforeEach
    void data() {
        branch(east, "b1.b2");
        branch(west, "b1.b3");
        room = new Location();
        room.setId(UUID.randomUUID());
        room.setBranchId(east);
        room.setPath("l1.l2");
        room.setType(Location.Type.ROOM);
        when(cs.findById(Location.class, room.getId())).thenReturn(Optional.of(room));
    }

    private void branch(UUID id, String path) {
        Branch b = new Branch();
        b.setId(id);
        b.setPath(path);
        when(cs.findById(Branch.class, id)).thenReturn(Optional.of(b));
    }

    @Test
    void aReachableLocationIsDescribedForOtherModules() {
        when(access.scope()).thenReturn(BranchScope.everything());
        LocationService.LocationRef ref = service.requireReachable(room.getId());
        assertThat(ref.id()).isEqualTo(room.getId());
        assertThat(ref.branchId()).isEqualTo(east);
        assertThat(ref.type()).isEqualTo(Location.Type.ROOM);
        assertThat(ref.active()).isTrue();
        assertThat(service.requireUnderBranch(room.getId(), east).branchId()).isEqualTo(east);
    }

    @Test
    void outOfReachMissingOrOfAnotherOrganisationIs404() {
        // limited to West: East's room does not exist
        when(access.scope()).thenReturn(new BranchScope(false, List.of("b1.b3")));
        assertNotFound(room.getId());
        // unknown id (another organisation's rows are filtered out the same way)
        when(access.scope()).thenReturn(BranchScope.everything());
        assertNotFound(UUID.randomUUID());
        assertNotFound(null);
        // a branch that cannot be loaded
        when(cs.findById(Branch.class, east)).thenReturn(Optional.empty());
        assertNotFound(room.getId());
    }

    @Test
    void aLocationOfAnotherBranchIsRefusedForThisOne() {
        when(access.scope()).thenReturn(BranchScope.everything());
        assertThatThrownBy(() -> service.requireUnderBranch(room.getId(), west))
                .isInstanceOf(ApiError.class)
                .hasFieldOrPropertyWithValue("status", HttpStatus.BAD_REQUEST)
                .hasFieldOrPropertyWithValue("details", "LOCATION_BRANCH_MISMATCH");
    }

    @Test
    void createChecksItsInputFirst() {
        when(access.scope()).thenReturn(BranchScope.everything());
        assertCode(dto(null, null, Location.Type.SITE, "Main"), "BRANCH_REQUIRED");
        assertCode(dto(east, null, Location.Type.SITE, " "), "NAME_REQUIRED");
        assertCode(dto(east, null, null, "Main"), "TYPE_REQUIRED");
        // the parent is in East, the request says West
        assertCode(dto(west, room.getId(), Location.Type.ROOM, "Cupboard"), "LOCATION_BRANCH_MISMATCH");
        verifyNoInteractions(branches);
    }

    @Test
    void aRefusedEditChangesNothing() {
        // an ApiError does not roll back, so every check must come before the entity changes
        when(access.scope()).thenReturn(BranchScope.everything());
        Branch open = new Branch();
        open.setPath("b1.b2");
        when(branches.getReachable(east)).thenReturn(open);
        room.setName("Chemistry lab");
        LocationDTO both = new LocationDTO();
        both.setName("Renamed");
        both.setGpsLat(new java.math.BigDecimal("5.6"));
        both.setGpsLng(new java.math.BigDecimal("-0.1"));
        both.setClearGps(true);
        assertThatThrownBy(() -> service.update(room.getId(), both)).hasFieldOrPropertyWithValue("details", "GPS_INVALID");
        LocationDTO badAddress = new LocationDTO();
        badAddress.setName("Renamed");
        badAddress.setDigitalAddress("Accra Mall");
        assertThatThrownBy(() -> service.update(room.getId(), badAddress)).hasFieldOrPropertyWithValue("details", "DIGITAL_ADDRESS_INVALID");
        LocationDTO halfGps = new LocationDTO();
        halfGps.setName("Renamed");
        halfGps.setGpsLat(new java.math.BigDecimal("5.6"));
        assertThatThrownBy(() -> service.update(room.getId(), halfGps)).hasFieldOrPropertyWithValue("details", "GPS_INVALID");
        assertThat(room.getName()).isEqualTo("Chemistry lab");
        assertThat(room.getGpsLat()).isNull();
        assertThat(room.getDigitalAddress()).isNull();
        verify(cs, never()).save(any());
    }

    private static LocationDTO dto(UUID branchId, UUID parentId, Location.Type type, String name) {
        LocationDTO dto = new LocationDTO();
        dto.setBranchId(branchId);
        dto.setParentId(parentId);
        dto.setType(type);
        dto.setName(name);
        return dto;
    }

    private void assertCode(LocationDTO dto, String code) {
        assertThatThrownBy(() -> service.create(dto)).isInstanceOf(ApiError.class).hasFieldOrPropertyWithValue("details", code);
    }

    private void assertNotFound(UUID id) {
        assertThatThrownBy(() -> service.requireReachable(id))
                .isInstanceOf(ApiError.class)
                .hasFieldOrPropertyWithValue("status", HttpStatus.NOT_FOUND)
                .hasFieldOrPropertyWithValue("details", "LOCATION_NOT_FOUND");
    }
}
