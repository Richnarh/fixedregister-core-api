package com.pointregister;

import com.pointregister.identity.application.Totp;
import com.pointregister.notification.Mailer;
import com.pointregister.support.ApiClient;
import com.pointregister.support.ApiClient.Response;
import com.pointregister.support.TestDatabases;
import org.junit.jupiter.api.*;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockReset;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import tools.jackson.databind.JsonNode;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;

/**
 * The platform console (acceptance criterion 7): platform staff sign in with mandatory 2FA, verify and suspend
 * organisations without reading their data, and work inside one only through a support grant it gave them.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PlatformConsoleTest {
    private static final String PASSWORD = "correct horse battery";
    private static final String ADMIN_EMAIL = "staff@platform.test";
    private static final String ADMIN_PASSWORD = "a long platform passphrase";
    private static String dbUrl;

    @DynamicPropertySource
    static void config(DynamicPropertyRegistry registry) {
        String url = TestDatabases.create("asset_platform_console");
        dbUrl = url;
        registry.add("spring.datasource.url", () -> url);
        registry.add("spring.datasource.username", () -> TestDatabases.APP_USER);
        registry.add("spring.datasource.password", () -> TestDatabases.APP_PASSWORD);
        registry.add("spring.flyway.user", () -> TestDatabases.OWNER_USER);
        registry.add("spring.flyway.password", () -> TestDatabases.OWNER_PASSWORD);
        registry.add("platform.datasource.url", () -> url);
        registry.add("platform.datasource.username", () -> TestDatabases.PLATFORM_USER);
        registry.add("platform.datasource.password", () -> TestDatabases.PLATFORM_PASSWORD);
        registry.add("platform.bootstrap.email", () -> ADMIN_EMAIL);
        registry.add("platform.bootstrap.password", () -> ADMIN_PASSWORD);
    }

    @LocalServerPort
    int port;

    @MockitoBean(reset = MockReset.NONE)
    Mailer mailer;

    ApiClient api;
    final HttpClient http = HttpClient.newHttpClient();
    String owner;
    String orgId;
    String platform;
    String adminSecret;
    String viewerMember;

    @BeforeAll
    void organisationWithAPendingVerification() throws Exception {
        api = new ApiClient(port);
        Response signup = api.post("/auth/signup", null, Map.of("organisationName", "Kente Supplies", "regionCode", "AS",
                "email", "owner@kente.test", "password", PASSWORD));
        owner = signup.data().path("accessToken").asString();
        orgId = signup.data().path("session").path("organisation").path("id").asString();
        byte[] pdf = "%PDF-1.7\n%%EOF".getBytes();
        JsonNode ticket = api.post("/organisation/verification/upload", owner, Map.of("contentType", "application/pdf", "size", pdf.length)).data();
        http.send(HttpRequest.newBuilder(URI.create(ticket.path("url").asString())).header("Content-Type", "application/pdf")
                .PUT(HttpRequest.BodyPublishers.ofByteArray(pdf)).build(), HttpResponse.BodyHandlers.ofString());
        api.post("/organisation/verification", owner, Map.of("documents", List.of(Map.of("key", ticket.path("key").asString(),
                "type", "REGISTRATION_CERTIFICATE"))));

        verifyEmail("owner@kente.test", owner);
        String head = signup.data().path("session").path("homeBranch").path("id").asString();
        api.post("/invitations", owner, Map.of("email", "viewer@kente.test", "roleCode", "VIEWER", "homeBranchId", head));
        ArgumentCaptor<String> link = ArgumentCaptor.forClass(String.class);
        verify(mailer, atLeastOnce()).sendInvitation(eq("viewer@kente.test"), anyString(), anyString(), anyString(), link.capture());
        viewerMember = api.post("/invitations/accept", null, Map.of("token", link.getValue(), "password", PASSWORD))
                .data().path("session").path("membership").path("id").asString();
    }

    @Test
    @Order(1)
    void platformSignInEnrolsTheAuthenticatorFirst() {
        assertThat(api.post("/platform/auth/login", null, Map.of("email", ADMIN_EMAIL, "password", "wrong password!")).error())
                .isEqualTo("INVALID_CREDENTIALS");
        Response first = api.post("/platform/auth/login", null, Map.of("email", ADMIN_EMAIL, "password", ADMIN_PASSWORD));
        assertThat(first.data().path("enrolmentRequired").asBoolean()).isTrue();
        adminSecret = first.data().path("secret").asString();
        assertThat(first.data().path("otpauthUri").asString()).startsWith("otpauth://totp/");
        assertThat(api.post("/platform/auth/mfa/verify", null, Map.of("stepToken", first.data().path("stepToken").asString(), "code", "000000"))
                .error()).isEqualTo("CODE_INVALID");
        Response done = api.post("/platform/auth/mfa/verify", null, Map.of("stepToken", first.data().path("stepToken").asString(),
                "code", Totp.code(adminSecret, Totp.step(Instant.now()) - 1)));
        platform = done.data().path("accessToken").asString();
        assertThat(platform).isNotBlank();

        // the second sign-in asks for a code only
        Response second = api.post("/platform/auth/login", null, Map.of("email", ADMIN_EMAIL, "password", ADMIN_PASSWORD));
        assertThat(second.data().path("enrolmentRequired").asBoolean()).isFalse();
        assertThat(second.data().has("secret")).isFalse();
    }

    @Test
    @Order(2)
    void tenantAndPlatformTokensNeverCross() {
        assertThat(api.get("/platform/organisations", owner).error()).isEqualTo("PLATFORM_UNAUTHENTICATED");
        assertThat(api.get("/platform/organisations", null).status()).isEqualTo(401);
        assertThat(api.get("/me", platform).status()).isEqualTo(401);
        assertThat(api.get("/branches", platform).status()).isEqualTo(401);
    }

    @Test
    @Order(3)
    void thePlatformRoleCannotReadTenantData() throws SQLException {
        try (Connection c = DriverManager.getConnection(dbUrl, TestDatabases.PLATFORM_USER, TestDatabases.PLATFORM_PASSWORD)) {
            for (String table : List.of("branch", "app_user", "audit_log", "invitation", "refresh_token", "mfa_factor")) {
                assertThatThrownBy(() -> c.createStatement().executeQuery("SELECT * FROM " + table + " LIMIT 1"))
                        .as(table).hasMessageContaining("permission denied");
            }
            assertThatThrownBy(() -> c.createStatement().executeQuery("SELECT settings FROM organisation LIMIT 1"))
                    .hasMessageContaining("permission denied");
        }
    }

    @Test
    @Order(4)
    void verificationIsReviewed() {
        JsonNode list = api.get("/platform/organisations?verification=PENDING", platform).data();
        JsonNode row = list.path("pageResult").valueStream().filter(o -> o.path("id").asString().equals(orgId)).findFirst().orElseThrow();
        assertThat(row.path("memberCount").asInt()).isEqualTo(2);
        assertThat(row.path("name").asString()).isEqualTo("Kente Supplies");

        List<JsonNode> documents = api.get("/platform/organisations/" + orgId + "/verification-documents", platform).data().valueStream().toList();
        assertThat(documents).hasSize(1);
        assertThat(documents.getFirst().path("url").asString()).isNotBlank();

        assertThat(api.post("/platform/organisations/" + orgId + "/reject", platform, Map.of()).error()).isEqualTo("NOTE_REQUIRED");
        assertThat(api.post("/platform/organisations/" + orgId + "/verify", platform, Map.of("note", "Registration checked")).data()
                .path("verificationStatus").asString()).isEqualTo("VERIFIED");
        assertThat(api.get("/organisation", owner).data().path("verificationStatus").asString()).isEqualTo("VERIFIED");
        assertThat(api.get("/organisation/verification", owner).data().path("documents").get(0).path("decision").asString()).isEqualTo("APPROVED");
        assertThat(api.post("/platform/organisations/" + orgId + "/verify", platform, Map.of()).error()).isEqualTo("NOT_PENDING");
    }

    @Test
    @Order(5)
    void supportWorksOnlyThroughAGrant() {
        assertThat(api.post("/platform/support-sessions", platform, Map.of("grantId", "00000000-0000-0000-0000-000000000009")).status())
                .isEqualTo(404);
        assertThat(api.post("/support-grants", owner, Map.of("durationHours", 100, "reason", "x")).error()).isEqualTo("DURATION_INVALID");
        String grant = api.post("/support-grants", owner, Map.of("durationHours", 2, "reason", "Help with the branch tree", "access", "READ"))
                .data().path("id").asString();
        assertThat(api.get("/support-grants/active", owner).data()).hasSize(1);
        assertThat(api.get("/platform/organisations/" + orgId + "/support-grants", platform).data().get(0).path("id").asString()).isEqualTo(grant);

        Response session = api.post("/platform/support-sessions", platform, Map.of("grantId", grant));
        assertThat(session.data().path("access").asString()).isEqualTo("READ");
        String support = session.data().path("accessToken").asString();

        // read, but not write; nothing about people or security
        assertThat(api.get("/branches?view=tree", support).status()).isEqualTo(200);
        assertThat(api.get("/members", support).status()).isEqualTo(200);
        String head = api.get("/me", owner).data().path("homeBranch").path("id").asString();
        assertThat(api.post("/branches", support, Map.of("name", "Sneaky", "type", "BRANCH", "parentId", head)).status()).isEqualTo(403);
        String ownerMember = api.get("/me", owner).data().path("membership").path("id").asString();
        assertThat(api.patch("/members/" + ownerMember, support, Map.of("homeBranchId", head, "version", 0)).error())
                .isEqualTo("FORBIDDEN");
        // a write that passes every permission check is refused by the database: the transaction is READ ONLY
        long version = api.get("/members/" + viewerMember, owner).data().path("version").asLong();
        assertThat(api.patch("/members/" + viewerMember, support, Map.of("homeBranchId", head, "version", version)).error())
                .isEqualTo("SUPPORT_READ_ONLY");
        assertThat(api.get("/members/" + viewerMember, owner).data().path("role").asString()).isEqualTo("VIEWER");
        assertThat(api.get("/me", support).error()).isEqualTo("NOT_IN_SUPPORT_SESSION");
        assertThat(api.post("/support-grants", support, Map.of("durationHours", 72, "reason", "more", "access", "WRITE")).error())
                .isEqualTo("NOT_IN_SUPPORT_SESSION");

        // every step is in the organisation's own log, as the platform admin
        List<JsonNode> log = api.get("/audit-log?size=200", owner).data().path("pageResult").valueStream().toList();
        assertThat(log).anyMatch(e -> e.path("action").asString().equals("SUPPORT_SESSION_STARTED"));
        assertThat(log).anyMatch(e -> e.path("action").asString().equals("SUPPORT_REQUEST") && e.path("actorType").asString().equals("PLATFORM_ADMIN"));

        // revoked: the session ends at once
        api.send("DELETE", "/support-grants/" + grant, owner, null, null);
        assertThat(api.get("/branches", support).error()).isEqualTo("SUPPORT_ENDED");
    }

    @Test
    @Order(6)
    void aWriteGrantAllowsChangesAttributedToThePlatformAdmin() {
        String grant = api.post("/support-grants", owner, Map.of("durationHours", 1, "reason", "Fix a branch name", "access", "WRITE"))
                .data().path("id").asString();
        String support = api.post("/platform/support-sessions", platform, Map.of("grantId", grant)).data().path("accessToken").asString();
        String head = api.get("/me", owner).data().path("homeBranch").path("id").asString();
        long version = api.get("/branches/" + head, owner).data().path("version").asLong();
        assertThat(api.patch("/branches/" + head, support, Map.of("name", "Kente Head Office", "version", version)).status()).isEqualTo(200);
        JsonNode change = api.get("/audit-log?action=BRANCH_UPDATE", owner).data().path("pageResult").get(0);
        assertThat(change.path("actorType").asString()).isEqualTo("PLATFORM_ADMIN");
        assertThat(api.get("/branches/" + head, owner).data().path("name").asString()).isEqualTo("Kente Head Office");

        // even with write access: no role changes, no removals, no verification, and no encoded way round the blocks
        long v = api.get("/members/" + viewerMember, owner).data().path("version").asLong();
        assertThat(api.patch("/members/" + viewerMember, support, Map.of("roleCode", "ADMIN", "version", v)).error())
                .isEqualTo("NOT_IN_SUPPORT_SESSION");
        assertThat(api.send("DELETE", "/members/" + viewerMember, support, null, null).error()).isEqualTo("NOT_IN_SUPPORT_SESSION");
        assertThat(api.post("/organisation/verification/upload", support, Map.of("contentType", "application/pdf", "size", 10)).error())
                .isEqualTo("NOT_IN_SUPPORT_SESSION");
        assertThat(api.get("/%6De", support).status()).isIn(401, 403);
        assertThat(api.get("/%73upport-grants/active", support).status()).isIn(401, 403);

        // suspension ends the session at once
        api.post("/platform/organisations/" + orgId + "/suspend", platform, Map.of("reason", "Checking"));
        assertThat(api.get("/branches", support).error()).isEqualTo("SUPPORT_ENDED");
        api.post("/platform/organisations/" + orgId + "/reactivate", platform, Map.of());
    }

    @Test
    @Order(7)
    void suspensionLocksTheOrganisationOutWithoutTouchingItsData() {
        assertThat(api.post("/platform/organisations/" + orgId + "/suspend", platform, Map.of()).error()).isEqualTo("REASON_REQUIRED");
        assertThat(api.post("/platform/organisations/" + orgId + "/suspend", platform, Map.of("reason", "Unpaid invoice")).data()
                .path("status").asString()).isEqualTo("SUSPENDED");
        assertThat(api.get("/me", owner).error()).isEqualTo("ORGANISATION_SUSPENDED");
        api.post("/platform/organisations/" + orgId + "/reactivate", platform, Map.of());
        assertThat(api.get("/me", owner).status()).isEqualTo(200);
        assertThat(api.get("/branches", owner).data().path("count").asLong()).isEqualTo(1);

        List<String> actions = api.get("/platform/audit-log?organisationId=" + orgId, platform).data().path("pageResult").valueStream()
                .map(e -> e.path("action").asString()).toList();
        assertThat(actions).contains("VERIFICATION_APPROVED", "ORGANISATION_SUSPENDED", "ORGANISATION_REACTIVATED", "SUPPORT_SESSION_STARTED");
    }

    private void verifyEmail(String email, String token) {
        ArgumentCaptor<String> code = ArgumentCaptor.forClass(String.class);
        verify(mailer, atLeastOnce()).sendEmailVerification(eq(email), any(), code.capture(), anyString());
        api.post("/auth/email/verify", token, Map.of("code", code.getValue()));
    }
}
