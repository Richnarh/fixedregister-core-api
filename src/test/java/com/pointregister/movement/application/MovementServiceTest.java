package com.pointregister.movement.application;

import com.pointregister.access.application.AccessService;
import com.pointregister.approval.application.ApprovalService;
import com.pointregister.asset.domain.Asset;
import com.pointregister.exception.ApiError;
import com.pointregister.factory.CrudService;
import com.pointregister.location.application.LocationService;
import com.pointregister.movement.domain.Movement;
import com.pointregister.movement.domain.MovementRules;
import com.pointregister.organisation.application.BranchService;
import com.pointregister.organisation.application.OrgCounters;
import com.pointregister.organisation.domain.Branch;
import com.pointregister.utils.RequestContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** What a movement request is checked for before anything is written. Mockito only: no Spring, no database. */
class MovementServiceTest {
    CrudService cs = mock(CrudService.class);
    AccessService access = mock(AccessService.class);
    BranchService branches = mock(BranchService.class);
    LocationService locations = mock(LocationService.class);
    OrgCounters counters = mock(OrgCounters.class);
    ThirdPartyService thirdParties = mock(ThirdPartyService.class);
    AssetPort assets = mock(AssetPort.class);
    ApprovalService approvals = mock(ApprovalService.class);
    MovementService service = new MovementService(cs, access, branches, locations, counters, thirdParties, assets, approvals);
    UUID orgId = UUID.randomUUID();
    UUID accra = UUID.randomUUID();
    UUID tema = UUID.randomUUID();

    @BeforeEach
    void signIn() {
        var auth = new UsernamePasswordAuthenticationToken("user", null, List.of());
        auth.setDetails(new RequestContext(UUID.randomUUID(), orgId, UUID.randomUUID(), "ASSET_MANAGER", List.of("pwd"), Instant.now(),
                false, Instant.now(), null));
        SecurityContextHolder.getContext().setAuthentication(auth);
        Branch b = new Branch();
        b.setId(accra);
        b.setStatus(Branch.Status.ACTIVE);
        when(branches.getReachable(accra)).thenReturn(b);
    }

    @AfterEach
    void signOut() {
        SecurityContextHolder.clearContext();
    }

    private AssetPort.AssetInfo asset(UUID branch, Asset.Status status) {
        return new AssetPort.AssetInfo(UUID.randomUUID(), "DESK-1", "Desk", "EDUCATION", UUID.randomUUID(), "Furniture", branch,
                null, null, status, Asset.Condition.GOOD, new BigDecimal("100"), "GHS");
    }

    private void found(AssetPort.AssetInfo... infos) {
        Map<UUID, AssetPort.AssetInfo> map = new LinkedHashMap<>();
        for (AssetPort.AssetInfo i : infos) map.put(i.id(), i);
        when(assets.requireReachable(any())).thenReturn(map);
    }

    private MovementService.NewMovement request(Movement.Type type, List<UUID> ids) {
        return new MovementService.NewMovement(type, null, tema, null, null, null, null, null, null, null, null, null, null, ids);
    }

    private static void assertCode(org.assertj.core.api.ThrowableAssert.ThrowingCallable call, String code) {
        assertThatThrownBy(call).isInstanceOf(ApiError.class).hasFieldOrPropertyWithValue("details", code);
    }

    @Test
    void aRequestNamesItsKindAndItsAssets() {
        assertCode(() -> service.create(request(null, List.of(UUID.randomUUID()))), "TYPE_REQUIRED");
        assertCode(() -> service.create(request(Movement.Type.BRANCH_TO_BRANCH, List.of())), "ASSETS_REQUIRED");
        assertCode(() -> service.create(request(Movement.Type.BRANCH_TO_BRANCH, null)), "ASSETS_REQUIRED");
        List<UUID> many = new ArrayList<>();
        for (int i = 0; i <= MovementRules.MAX_ITEMS; i++) many.add(UUID.randomUUID());
        assertCode(() -> service.create(request(Movement.Type.BRANCH_TO_BRANCH, many)), "TOO_MANY_ASSETS");
        verifyNoInteractions(assets);
    }

    @Test
    void oneMovementLeavesOneBranch() {
        AssetPort.AssetInfo a = asset(accra, Asset.Status.IN_USE);
        AssetPort.AssetInfo b = asset(tema, Asset.Status.IN_USE);
        found(a, b);
        assertCode(() -> service.create(request(Movement.Type.BRANCH_TO_BRANCH, List.of(a.id(), b.id()))), "ASSETS_IN_SEVERAL_BRANCHES");
        found(a);
        assertCode(() -> service.create(new MovementService.NewMovement(Movement.Type.BRANCH_TO_BRANCH, tema, tema, null, null, null,
                null, null, null, null, null, null, null, List.of(a.id()))), "ASSET_NOT_IN_BRANCH");
        verify(cs, never()).save(any());
    }

    @Test
    void anAssetAwayMissingOrDisposedOfIsNotMoved() {
        for (Asset.Status s : List.of(Asset.Status.IN_TRANSIT, Asset.Status.WITH_THIRD_PARTY, Asset.Status.MISSING, Asset.Status.DISPOSED)) {
            AssetPort.AssetInfo a = asset(accra, s);
            found(a);
            assertCode(() -> service.create(request(Movement.Type.BRANCH_TO_BRANCH, List.of(a.id()))), "ASSET_NOT_MOVABLE");
        }
        verify(cs, never()).save(any());
    }

    @Test
    void aClosedBranchSendsNothing() {
        Branch closed = new Branch();
        closed.setId(accra);
        closed.setStatus(Branch.Status.CLOSED);
        when(branches.getReachable(accra)).thenReturn(closed);
        AssetPort.AssetInfo a = asset(accra, Asset.Status.IN_USE);
        found(a);
        assertCode(() -> service.create(request(Movement.Type.BRANCH_TO_BRANCH, List.of(a.id()))), "BRANCH_CLOSED");
    }

    @Test
    void anAssetLeavesForDisposalOnlyOnceItsCustodianHasGivenItBack() {
        AssetPort.AssetInfo held = new AssetPort.AssetInfo(UUID.randomUUID(), "LAP-1", "Laptop", "EDUCATION", UUID.randomUUID(),
                "IT", accra, null, UUID.randomUUID(), Asset.Status.IN_USE, Asset.Condition.POOR, new BigDecimal("900"), "GHS");
        found(held);
        assertCode(() -> service.create(new MovementService.NewMovement(Movement.Type.DISPOSAL, null, null, null, null, null, null,
                null, null, null, null, null, null, List.of(held.id()))), "ASSET_IN_CUSTODY");
        verify(cs, never()).save(any());
    }

    @Test
    void placesFromAPhoneComeInPairsWithinRange() {
        MovementService.checkPlace(null, null);
        MovementService.checkPlace(5.6037, -0.187);
        assertCode(() -> MovementService.checkPlace(5.6, null), "GPS_INVALID");
        assertCode(() -> MovementService.checkPlace(91.0, 0.0), "GPS_INVALID");
        assertCode(() -> MovementService.checkPlace(0.0, 181.0), "GPS_INVALID");
        assertCode(() -> MovementService.checkPlace(Double.NaN, 0.0), "GPS_INVALID");
    }
}
