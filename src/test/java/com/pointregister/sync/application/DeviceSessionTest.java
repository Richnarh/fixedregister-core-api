package com.pointregister.sync.application;

import com.pointregister.access.application.AccessService;
import com.pointregister.asset.application.AssetService;
import com.pointregister.audit.application.AuditService;
import com.pointregister.config.DeviceFilter;
import com.pointregister.factory.CrudService;
import com.pointregister.identity.application.JwtService;
import com.pointregister.identity.application.TokenService;
import com.pointregister.sync.domain.Device;
import com.pointregister.utils.RequestContext;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** A device is bound to its sign-in session: revoking it ends that session. Mockito only. */
class DeviceSessionTest {
    UUID org = UUID.randomUUID();
    UUID membership = UUID.randomUUID();
    UUID session = UUID.randomUUID();

    @AfterEach
    void signOut() {
        SecurityContextHolder.clearContext();
    }

    void signIn(UUID sessionId) {
        var auth = new UsernamePasswordAuthenticationToken("u", null, List.of());
        auth.setDetails(new RequestContext(UUID.randomUUID(), org, membership, "OWNER", List.of("pwd"), Instant.now(), false,
                Instant.now(), null, sessionId));
        SecurityContextHolder.getContext().setAuthentication(auth);
    }

    // ---- the access token names its session

    @Test
    void anAccessTokenCarriesItsSession() {
        JwtService jwt = new JwtService("", "local", Duration.ofMinutes(15));
        String token = jwt.issue(UUID.randomUUID(), org, membership, "OWNER", List.of("pwd"), Instant.now(), false, session);
        assertThat(jwt.parse(token).sessionId()).isEqualTo(session);
        String without = jwt.issue(UUID.randomUUID(), org, membership, "OWNER", List.of("pwd"), Instant.now());
        assertThat(jwt.parse(without).sessionId()).isNull();
    }

    // ---- the device keeps its session and ends it when revoked

    CrudService cs = mock(CrudService.class);
    AccessService access = mock(AccessService.class);
    TokenService tokens = mock(TokenService.class);
    DeviceService devices = new DeviceService(cs, access, mock(AssetService.class), mock(AuditService.class), tokens);
    @SuppressWarnings("unchecked")
    com.pointregister.factory.QueryBuilder<com.pointregister.factory.Row> sql = mock(com.pointregister.factory.QueryBuilder.class, RETURNS_SELF);

    @org.junit.jupiter.api.BeforeEach
    void nativeSql() {
        when(cs.sql(anyString())).thenReturn(sql);
    }

    Device device(UUID sessionId) {
        Device d = new Device();
        d.setId(UUID.randomUUID());
        d.setOrganisationId(org);
        d.setMembershipId(membership);
        d.setName("Phone");
        d.setPlatform(Device.Platform.ANDROID);
        d.setAppVersion("1.0.0");
        d.setSessionId(sessionId);
        return d;
    }

    @Test
    void registeringKeepsTheSession() {
        signIn(session);
        when(access.memberNames(any())).thenReturn(java.util.Map.of());
        devices.register(new DeviceService.NewDevice("Phone", Device.Platform.ANDROID, "1.0.0"));
        verify(cs).save(argThat((Device d) -> session.equals(d.getSessionId())));
        // any other device on that session gives it up
        verify(cs).sql(startsWith("UPDATE device SET session_id = NULL"));
    }

    @Test
    void aDeviceSignedInAgainMovesToItsNewSession() {
        UUID old = UUID.randomUUID();
        Device d = device(old);
        signIn(session);
        when(tokens.familyActive(old)).thenReturn(false);
        devices.seen(d, "1.0.0");
        assertThat(d.getSessionId()).isEqualTo(session);
        // SQL only: no version bump, no audit row
        verify(cs, never()).save(any());
        verify(sql, atLeastOnce()).param("session", session);
    }

    @Test
    void aDeviceNeverLeavesALiveSession() {
        UUID live = UUID.randomUUID();
        Device d = device(live);
        signIn(session);
        when(tokens.familyActive(live)).thenReturn(true);
        devices.seen(d, "1.0.0");
        assertThat(d.getSessionId()).isEqualTo(live);
        verify(cs, never()).sql(any());
    }

    @Test
    void revokingADeviceEndsItsSession() {
        signIn(UUID.randomUUID());
        Device d = device(session);
        when(cs.findById(Device.class, d.getId())).thenReturn(Optional.of(d));
        when(access.memberNames(any())).thenReturn(java.util.Map.of());
        @SuppressWarnings("unchecked")
        com.pointregister.factory.QueryBuilder<com.pointregister.sync.domain.DeviceCodeBlock> blocks =
                mock(com.pointregister.factory.QueryBuilder.class, RETURNS_SELF);
        when(blocks.list()).thenReturn(List.of());
        jakarta.persistence.EntityManager em = mock(jakarta.persistence.EntityManager.class);
        when(cs.getEm()).thenReturn(em);
        try (var q = mockStatic(com.pointregister.sync.domain.DeviceCodeBlock.class)) {
            q.when(() -> com.pointregister.sync.domain.DeviceCodeBlock.query(em)).thenReturn(blocks);
            when(tokens.revokeFamily(session)).thenReturn(1);
            devices.revoke(d.getId());
        }
        assertThat(d.isRevoked()).isTrue();
        verify(tokens).revokeFamily(session);
        // recorded outside the tenant, so the session is refused in any organisation
        verify(cs).sql(contains("INSERT INTO revoked_session"));
    }

    @Test
    void aDeviceWithoutASessionIsStillRevoked() {
        signIn(UUID.randomUUID());
        Device d = device(null);
        when(cs.findById(Device.class, d.getId())).thenReturn(Optional.of(d));
        when(access.memberNames(any())).thenReturn(java.util.Map.of());
        @SuppressWarnings("unchecked")
        com.pointregister.factory.QueryBuilder<com.pointregister.sync.domain.DeviceCodeBlock> blocks =
                mock(com.pointregister.factory.QueryBuilder.class, RETURNS_SELF);
        when(blocks.list()).thenReturn(List.of());
        jakarta.persistence.EntityManager em = mock(jakarta.persistence.EntityManager.class);
        when(cs.getEm()).thenReturn(em);
        try (var q = mockStatic(com.pointregister.sync.domain.DeviceCodeBlock.class)) {
            q.when(() -> com.pointregister.sync.domain.DeviceCodeBlock.query(em)).thenReturn(blocks);
            devices.revoke(d.getId());
        }
        assertThat(d.isRevoked()).isTrue();
        verify(tokens, never()).revokeFamily(any());
    }

    // ---- the filter refuses the revoked session, named device or not

    @Test
    void aRevokedSessionIsRefusedWithoutTheDeviceHeader() throws Exception {
        signIn(session);
        DeviceService service = mock(DeviceService.class);
        when(service.sessionRevoked(session)).thenReturn(true);
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);
        new DeviceFilter(service, minimum("1.0.0")).doFilter(new MockHttpServletRequest("GET", "/assets"), response, chain);
        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getContentAsString()).contains("DEVICE_REVOKED");
        verifyNoInteractions(chain);
    }

    @Test
    void aLiveSessionGoesOn() throws Exception {
        signIn(session);
        DeviceService service = mock(DeviceService.class);
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);
        new DeviceFilter(service, minimum("1.0.0")).doFilter(new MockHttpServletRequest("GET", "/assets"), response, chain);
        verify(chain).doFilter(any(), any());
    }

    @Test
    void anOldAppMustUpgrade() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/auth/sign-in");
        request.addHeader("X-App-Version", "0.9.0");
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);
        new DeviceFilter(mock(DeviceService.class), minimum("1.0.0")).doFilter(request, response, chain);
        assertThat(response.getStatus()).isEqualTo(426);
        assertThat(response.getContentAsString()).contains("UPGRADE_REQUIRED");
        verifyNoInteractions(chain);
    }

    static AppVersionPolicy minimum(String version) {
        AppVersionPolicy p = mock(AppVersionPolicy.class);
        when(p.minimum()).thenReturn(version);
        return p;
    }

    // ---- the minimum version: the platform console's, else the server's

    @Test
    void theConsolesMinimumWinsAndIsKeptAMinute() {
        CrudService db = mock(CrudService.class);
        @SuppressWarnings("unchecked")
        com.pointregister.factory.QueryBuilder<com.pointregister.factory.Row> q = mock(com.pointregister.factory.QueryBuilder.class, RETURNS_SELF);
        when(db.sql(anyString())).thenReturn(q);
        when(q.scalar(String.class)).thenReturn("2.1.0");
        AppVersionPolicy policy = new AppVersionPolicy(db, mock(org.springframework.transaction.PlatformTransactionManager.class), "1.0.0");
        assertThat(policy.minimum()).isEqualTo("2.1.0");
        when(q.scalar(String.class)).thenReturn("3.0.0");
        // kept for a minute ...
        assertThat(policy.minimum()).isEqualTo("2.1.0");
        // ... unless the console just changed it
        policy.refresh();
        assertThat(policy.minimum()).isEqualTo("3.0.0");
    }

    @Test
    void withoutTheConsolesValueTheServerSettingApplies() {
        CrudService db = mock(CrudService.class);
        @SuppressWarnings("unchecked")
        com.pointregister.factory.QueryBuilder<com.pointregister.factory.Row> q = mock(com.pointregister.factory.QueryBuilder.class, RETURNS_SELF);
        when(db.sql(anyString())).thenReturn(q);
        when(q.scalar(String.class)).thenReturn(null);
        AppVersionPolicy policy = new AppVersionPolicy(db, mock(org.springframework.transaction.PlatformTransactionManager.class), "1.2.0");
        assertThat(policy.minimum()).isEqualTo("1.2.0");
        // the database out of reach: the last known value, else the server setting
        when(q.scalar(String.class)).thenThrow(new IllegalStateException("down"));
        policy.refresh();
        assertThat(policy.minimum()).isEqualTo("1.2.0");
    }
}
