package com.pointregister.sync.application;

import com.pointregister.access.application.AccessService;
import com.pointregister.asset.application.AssetService;
import com.pointregister.asset.application.ConditionService;
import com.pointregister.asset.application.EvidenceService;
import com.pointregister.exception.ApiError;
import com.pointregister.factory.CrudService;
import com.pointregister.factory.QueryBuilder;
import com.pointregister.factory.Row;
import com.pointregister.movement.application.MovementService;
import com.pointregister.stocktake.application.StocktakeService;
import com.pointregister.sync.domain.Device;
import com.pointregister.utils.RequestContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.PlatformTransactionManager;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** The push loop: one result per action, in order, whatever happens to the others. Mockito only. */
class SyncPushServiceTest {
    static final JsonMapper JSON = JsonMapper.builder().build();

    CrudService cs = mock(CrudService.class);
    @SuppressWarnings("unchecked")
    QueryBuilder<Row> sql = mock(QueryBuilder.class, RETURNS_SELF);
    AccessService access = mock(AccessService.class);
    DeviceService devices = mock(DeviceService.class);
    AssetService assets = mock(AssetService.class);
    SyncPushService service = new SyncPushService(cs, access, devices, assets, mock(EvidenceService.class),
            mock(ConditionService.class), mock(StocktakeService.class), mock(MovementService.class), mock(PlatformTransactionManager.class));
    UUID deviceId = UUID.randomUUID();
    Device device = new Device();

    @BeforeEach
    void signIn() {
        var auth = new UsernamePasswordAuthenticationToken("u", null, List.of());
        auth.setDetails(new RequestContext(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "FIELD_OFFICER", List.of("pwd"),
                Instant.now(), false, Instant.now(), null));
        SecurityContextHolder.getContext().setAuthentication(auth);
        device.setId(deviceId);
        when(devices.own(deviceId)).thenReturn(device);
        when(cs.sql(anyString())).thenReturn(sql);
        // every key is new: the claim inserts its row
        when(sql.update()).thenReturn(1);
    }

    @AfterEach
    void signOut() {
        SecurityContextHolder.clearContext();
    }

    SyncPushService.Action action(String type, String key, UUID entity, String data) {
        return new SyncPushService.Action(type, key, entity, null, data == null ? null : JSON.readTree(data), OffsetDateTime.now(), null);
    }

    @Test
    void anEmptyOrOversizedPushIsRefused() {
        assertThatThrownBy(() -> service.push(deviceId, new SyncPushService.Push(List.of()), "1.0.0"))
                .isInstanceOfSatisfying(ApiError.class, e -> assertThat(e.getDetails()).isEqualTo("ACTIONS_REQUIRED"));
        List<SyncPushService.Action> many = Collections.nCopies(201, action("ASSET_CREATE", "key-00000001", UUID.randomUUID(), "{}"));
        assertThatThrownBy(() -> service.push(deviceId, new SyncPushService.Push(many), "1.0.0"))
                .isInstanceOfSatisfying(ApiError.class, e -> assertThat(e.getDetails()).isEqualTo("TOO_MANY_ACTIONS"));
    }

    @Test
    void eachActionGetsItsOwnResultInOrder() {
        when(access.can(anyString())).thenReturn(false);
        var result = service.push(deviceId, new SyncPushService.Push(List.of(
                action("ASSET_CREATE", "short", UUID.randomUUID(), "{}"),
                action("TELEPORT", "key-00000002", UUID.randomUUID(), "{}"),
                action("TRANSFER_DISPATCH_SCAN", "key-00000003", UUID.randomUUID(), "{}"),
                action("ASSET_CREATE", "key-00000004", UUID.randomUUID(), "{}"))), "1.0.0");
        assertThat(result.results()).extracting(SyncPushService.ActionResult::errorCode)
                .containsExactly("IDEMPOTENCY_KEY_INVALID", "ACTION_TYPE_INVALID", "TRANSFERS_NOT_AVAILABLE", "FORBIDDEN");
        assertThat(result.results()).extracting(SyncPushService.ActionResult::result).containsOnly("rejected");
        assertThat(result.counts()).containsEntry("rejected", 4L);
        verify(devices, atLeastOnce()).seen(device, "1.0.0");
    }

    @Test
    void anActionAlreadyAppliedIsADuplicate() {
        when(sql.update()).thenReturn(0);
        when(sql.first(any())).thenReturn(Optional.of(new Object[]{"APPLIED", 3L}));
        var result = service.push(deviceId, new SyncPushService.Push(List.of(
                action("ASSET_CREATE", "key-00000005", UUID.randomUUID(), "{}"))), "1.0.0");
        SyncPushService.ActionResult r = result.results().getFirst();
        assertThat(r.result()).isEqualTo("duplicate");
        assertThat(r.version()).isEqualTo(3L);
        verifyNoInteractions(assets);
    }

    @Test
    void aDeviceTimeTooFarAheadIsRejected() {
        var a = new SyncPushService.Action("ASSET_CREATE", "key-00000006", UUID.randomUUID(), null, JSON.readTree("{}"),
                OffsetDateTime.now().plusDays(2), null);
        var r = service.push(deviceId, new SyncPushService.Push(List.of(a)), "1.0.0").results().getFirst();
        assertThat(r.errorCode()).isEqualTo("OCCURRED_AT_IN_FUTURE");
    }

    @Test
    void anAssetAlreadyRegisteredUnderAnotherKeyIsADuplicate() {
        when(access.can("ASSET_CREATE")).thenReturn(true);
        UUID id = UUID.randomUUID();
        when(assets.values(id)).thenReturn(new AssetService.Values(Map.of(), 2));
        var r = service.push(deviceId, new SyncPushService.Push(List.of(action("ASSET_CREATE", "key-00000007", id, "{}"))), "1.0.0")
                .results().getFirst();
        assertThat(r.result()).isEqualTo("duplicate");
        verify(assets, never()).create(any(UUID.class), any());
    }

    @Test
    void aTypedCodeInUseIsHeldForReview() {
        when(access.can("ASSET_CREATE")).thenReturn(true);
        UUID id = UUID.randomUUID();
        when(assets.values(id)).thenThrow(new ApiError(org.springframework.http.HttpStatus.NOT_FOUND, "Asset not found", "ASSET_NOT_FOUND"));
        when(assets.create(eq(id), any())).thenThrow(new ApiError(org.springframework.http.HttpStatus.CONFLICT, "Taken.", "ASSET_CODE_TAKEN"));
        var r = service.push(deviceId, new SyncPushService.Push(List.of(action("ASSET_CREATE", "key-00000008", id,
                "{\"name\": \"Desk\", \"code\": \"DESK-1\"}"))), "1.0.0").results().getFirst();
        assertThat(r.result()).isEqualTo("rejected");
        assertThat(r.errorCode()).isEqualTo("CODE_IN_USE");
        // the rejection is recorded with held = true
        verify(sql).param("held", true);
    }

    @Test
    void unknownFieldsInTheDataAreRefused() {
        when(access.can("ASSET_CREATE")).thenReturn(true);
        UUID id = UUID.randomUUID();
        when(assets.values(id)).thenThrow(new ApiError(org.springframework.http.HttpStatus.NOT_FOUND, "Asset not found", "ASSET_NOT_FOUND"));
        var r = service.push(deviceId, new SyncPushService.Push(List.of(action("ASSET_CREATE", "key-00000009", id,
                "{\"nme\": \"Desk\"}"))), "1.0.0").results().getFirst();
        assertThat(r.errorCode()).isEqualTo("DATA_INVALID");
    }

    @Test
    void anEditOfAFieldChangedOnTheServerKeepsTheServersValueAndFlagsTheAsset() {
        when(access.can("ASSET_EDIT")).thenReturn(true);
        UUID id = UUID.randomUUID();
        when(assets.values(id)).thenReturn(new AssetService.Values(Map.of("name", "Desk (server)", "description", "old"), 6));
        when(assets.changedSince(id, 4, deviceId)).thenReturn(Set.of("name"));
        when(assets.update(eq(id), any())).thenReturn(mock(AssetService.AssetView.class));
        var a = new SyncPushService.Action("ASSET_UPDATE", "key-00000010", id, 4L,
                JSON.readTree("{\"name\": \"Desk (device)\", \"description\": \"new\"}"), OffsetDateTime.now(), null);
        var r = service.push(deviceId, new SyncPushService.Push(List.of(a)), "1.0.0").results().getFirst();
        assertThat(r.result()).isEqualTo("conflict");
        assertThat(r.conflictIds()).hasSize(1);
        // the field not changed on the server is applied; the clashing one is kept for review
        verify(assets).update(eq(id), argThat(c -> "new".equals(c.description()) && c.name() == null));
        verify(cs).save(argThat((Object o) -> o instanceof com.pointregister.sync.domain.SyncConflict sc && sc.getField().equals("name")));
        verify(assets).flagForSyncReview(eq(id), any());
    }

    @Test
    void theReceiverNeverSeesTheSendersAsset() {
        String receiverPart = SyncFeed.TRANSFER_ITEM_DATA.substring(SyncFeed.TRANSFER_ITEM_DATA.indexOf("ELSE"));
        assertThat(receiverPart).doesNotContain("source_asset_id");
        assertThat(SyncFeed.TRANSFER_DATA.substring(SyncFeed.TRANSFER_DATA.indexOf("ELSE"))).doesNotContain("sender_branch_id")
                .doesNotContain("movement_id");
        assertThat(SyncFeed.TABLES).extracting(SyncFeed.Table::entity).contains("org_transfer", "org_transfer_item");
    }

    @Test
    void numbersAreTheSameByValue() {
        assertThat(SyncPushService.same(JSON.readTree("12.50"), JSON.readTree("12.5"))).isTrue();
        assertThat(SyncPushService.same(JSON.readTree("\"a\""), JSON.readTree("\"a\""))).isTrue();
        assertThat(SyncPushService.same(JSON.readTree("null"), null)).isTrue();
        assertThat(SyncPushService.same(JSON.readTree("\"a\""), JSON.readTree("null"))).isFalse();
    }

    @Test
    void rowColumnsAreNamedAsTheApiNamesThem() {
        assertThat(SyncChangesService.camel("acquisition_cost")).isEqualTo("acquisitionCost");
        assertThat(SyncChangesService.camel("id")).isEqualTo("id");
        assertThat(SyncChangesService.data("{\"branch_id\": 1, \"name\": \"x\"}").propertyNames()).containsExactly("branchId", "name");
    }
}
