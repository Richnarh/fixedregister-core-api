package com.pointregister;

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

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;

/**
 * Members and invitations end to end: invite a branch-limited user who accepts and lands in their branch, an
 * existing user joining a second organisation, member changes and ownership transfer.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class MembersAndInvitationsTest {
    private static final String PASSWORD = "correct horse battery";

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        String url = TestDatabases.create("asset_members");
        registry.add("spring.datasource.url", () -> url);
        registry.add("spring.datasource.username", () -> TestDatabases.APP_USER);
        registry.add("spring.datasource.password", () -> TestDatabases.APP_PASSWORD);
        registry.add("spring.flyway.user", () -> TestDatabases.OWNER_USER);
        registry.add("spring.flyway.password", () -> TestDatabases.OWNER_PASSWORD);
        registry.add("auth.refresh-cookie.secure", () -> "false");
    }

    @LocalServerPort
    int port;

    @MockitoBean(reset = MockReset.NONE)
    Mailer mailer;

    ApiClient api;
    String owner;
    String head;
    String east;
    String eastDepot;
    String west;
    String viewer;
    String viewerMembership;
    String ownerB;
    String admin;

    @BeforeAll
    void client() {
        api = new ApiClient(port);
    }

    @Test
    @Order(1)
    void ownerBuildsATreeAndMustVerifyEmailBeforeInviting() {
        Response signup = api.post("/auth/signup", null, signup("Volta Clinics", "owner@volta.test"));
        owner = signup.data().path("accessToken").asString();
        head = signup.data().path("session").path("homeBranch").path("id").asString();
        east = api.post("/branches", owner, branch("East", head)).data().path("id").asString();
        eastDepot = api.post("/branches", owner, branch("East Depot", east)).data().path("id").asString();
        west = api.post("/branches", owner, branch("West", head)).data().path("id").asString();

        Response unverified = api.post("/invitations", owner, invite("viewer@volta.test", "VIEWER", east, List.of()));
        assertThat(unverified.status()).isEqualTo(403);
        assertThat(unverified.error()).isEqualTo("EMAIL_NOT_VERIFIED");

        ArgumentCaptor<String> code = ArgumentCaptor.forClass(String.class);
        verify(mailer, atLeastOnce()).sendEmailVerification(eq("owner@volta.test"), any(), code.capture(), anyString());
        assertThat(api.post("/auth/email/verify", owner, Map.of("code", code.getValue())).status()).isEqualTo(200);
    }

    @Test
    @Order(2)
    void invitationRules() {
        Map<String, Object> noHome = invite("x@volta.test", "VIEWER", null, List.of());
        assertThat(api.post("/invitations", owner, noHome).error()).isEqualTo("BRANCH_REQUIRED");
        assertThat(api.post("/invitations", owner, invite("x@volta.test", "OWNER", east, List.of())).error())
                .isEqualTo("USE_OWNERSHIP_TRANSFER");
        assertThat(api.post("/invitations", owner, invite("x@volta.test", "NOPE", east, List.of())).error())
                .isEqualTo("ROLE_INVALID");
        assertThat(api.post("/invitations", owner, invite("owner@volta.test", "ADMIN", east, List.of())).error())
                .isEqualTo("ALREADY_MEMBER");
    }

    @Test
    @Order(3)
    void aBranchLimitedViewerAcceptsAndSeesOnlyTheirSubtree() {
        Response sent = api.post("/invitations", owner, invite("Viewer@Volta.test", "VIEWER", east, List.of()));
        assertThat(sent.status()).isEqualTo(201);
        assertThat(sent.data().path("state").asString()).isEqualTo("PENDING");
        assertThat(sent.data().path("homeBranch").path("name").asString()).isEqualTo("East");
        String token = lastInvitationToken("viewer@volta.test");
        assertThat(token).startsWith(api.get("/organisation", owner).data().path("id").asString() + ".");

        Response preview = api.post("/invitations/preview", null, Map.of("token", token));
        assertThat(preview.status()).isEqualTo(200);
        assertThat(preview.data().path("organisationName").asString()).isEqualTo("Volta Clinics");
        assertThat(preview.data().path("existingAccount").asBoolean()).isFalse();

        // a forged organisation in the token finds nothing
        String forged = "00000000-0000-0000-0000-000000000000" + token.substring(token.indexOf('.'));
        assertThat(api.post("/invitations/preview", null, Map.of("token", forged)).error()).isEqualTo("INVITATION_INVALID");
        assertThat(api.post("/invitations/accept", null, Map.of("token", token)).error()).isEqualTo("CREDENTIALS_REQUIRED");

        Response accepted = api.post("/invitations/accept", null, Map.of("token", token, "password", PASSWORD, "fullName", "Vera Viewer"));
        assertThat(accepted.status()).isEqualTo(200);
        JsonNode session = accepted.data().path("session");
        assertThat(session.path("membership").path("role").asString()).isEqualTo("VIEWER");
        assertThat(session.path("activeBranch").path("id").asString()).isEqualTo(east);
        assertThat(session.path("user").path("emailVerified").asBoolean()).isTrue();
        assertThat(session.path("accessibleBranches")).hasSize(2);
        viewer = accepted.data().path("accessToken").asString();
        viewerMembership = session.path("membership").path("id").asString();

        assertThat(api.post("/invitations/accept", null, Map.of("token", token, "password", PASSWORD)).error())
                .isEqualTo("INVITATION_INVALID");

        Response tree = api.get("/branches?view=tree", viewer);
        assertThat(tree.data()).hasSize(1);
        assertThat(tree.data().get(0).path("name").asString()).isEqualTo("East");
        assertThat(api.get("/branches/" + west, viewer).status()).isEqualTo(404);
        assertThat(api.get("/branches/" + head, viewer).status()).isEqualTo(404);
        assertThat(api.get("/branches/" + eastDepot, viewer).status()).isEqualTo(200);
        // a Viewer has no member or invitation rights
        assertThat(api.get("/members", viewer).status()).isEqualTo(403);
        assertThat(api.post("/invitations", viewer, invite("z@volta.test", "VIEWER", east, List.of())).status()).isEqualTo(403);
    }

    @Test
    @Order(4)
    void revokedAndResentLinks() {
        api.post("/invitations", owner, invite("late@volta.test", "FINANCE", west, List.of()));
        String first = lastInvitationToken("late@volta.test");
        String id = api.get("/invitations", owner).data().path("pageResult").valueStream()
                .filter(i -> i.path("email").asString().equals("late@volta.test")).findFirst().orElseThrow().path("id").asString();

        assertThat(api.post("/invitations/" + id + "/resend", owner, null).status()).isEqualTo(200);
        String second = lastInvitationToken("late@volta.test");
        assertThat(second).isNotEqualTo(first);
        assertThat(api.post("/invitations/preview", null, Map.of("token", first)).error()).isEqualTo("INVITATION_INVALID");

        assertThat(api.send("DELETE", "/invitations/" + id, owner, null, null).status()).isEqualTo(200);
        assertThat(api.post("/invitations/preview", null, Map.of("token", second)).error()).isEqualTo("INVITATION_INVALID");
    }

    @Test
    @Order(5)
    void anExistingUserJoinsASecondOrganisationAndSwitches() {
        Response b = api.post("/auth/signup", null, signup("Lake Farms", "boss@lake.test"));
        ownerB = b.data().path("accessToken").asString();
        String headB = b.data().path("session").path("homeBranch").path("id").asString();
        ArgumentCaptor<String> code = ArgumentCaptor.forClass(String.class);
        verify(mailer, atLeastOnce()).sendEmailVerification(eq("boss@lake.test"), any(), code.capture(), anyString());
        api.post("/auth/email/verify", ownerB, Map.of("code", code.getValue()));

        Map<String, Object> all = invite("viewer@volta.test", "AUDITOR", headB, List.of());
        all.put("branchScope", "ALL");
        assertThat(api.post("/invitations", ownerB, all).status()).isEqualTo(201);
        String token = lastInvitationToken("viewer@volta.test");
        assertThat(api.post("/invitations/preview", null, Map.of("token", token)).data().path("existingAccount").asBoolean()).isTrue();
        assertThat(api.post("/invitations/accept", null, Map.of("token", token, "password", "not the password")).error())
                .isEqualTo("INVALID_CREDENTIALS");

        Response joined = api.post("/invitations/accept", null, Map.of("token", token, "password", PASSWORD));
        assertThat(joined.status()).isEqualTo(200);
        assertThat(joined.data().path("session").path("organisation").path("name").asString()).isEqualTo("Lake Farms");
        String inLake = joined.data().path("accessToken").asString();
        assertThat(api.get("/me/organisations", inLake).data()).hasSize(2);

        String volta = api.get("/organisation", owner).data().path("id").asString();
        Response switched = api.post("/auth/switch-organisation", inLake, Map.of("organisationId", volta));
        assertThat(switched.status()).isEqualTo(200);
        assertThat(switched.data().path("session").path("membership").path("role").asString()).isEqualTo("VIEWER");
        // the session is the new organisation's: its branches and home branch, not the old token's view
        assertThat(switched.data().path("session").path("accessibleBranches").size()).isPositive();
        assertThat(switched.data().path("session").path("homeBranch").path("id").asString()).isNotBlank();
        viewer = switched.data().path("accessToken").asString();
    }

    @Test
    @Order(6)
    void memberChanges() {
        Response list = api.get("/members", owner);
        assertThat(list.data().path("count").asLong()).isEqualTo(2);
        JsonNode viewerRow = list.data().path("pageResult").valueStream()
                .filter(m -> m.path("id").asString().equals(viewerMembership)).findFirst().orElseThrow();
        assertThat(viewerRow.path("branchScope").asString()).isEqualTo("SELECTED");
        long version = viewerRow.path("version").asLong();

        String ownerMembership = api.get("/me", owner).data().path("membership").path("id").asString();
        assertThat(api.patch("/members/" + ownerMembership, owner, Map.of("roleCode", "ADMIN", "version", 0)).error())
                .isIn("CANNOT_CHANGE_SELF", "VERSION_CONFLICT");

        // extra branch West: the viewer now reaches East and West
        Map<String, Object> scope = new HashMap<>();
        scope.put("branchIds", List.of(west));
        scope.put("version", version);
        Response widened = api.patch("/members/" + viewerMembership, owner, scope);
        assertThat(widened.status()).isEqualTo(200);
        assertThat(widened.data().path("branches").get(0).path("name").asString()).isEqualTo("West");
        assertThat(api.get("/branches/" + west, viewer).status()).isEqualTo(200);

        // a role change makes the old token stale: the app refreshes and gets the new role
        version = widened.data().path("version").asLong();
        assertThat(api.patch("/members/" + viewerMembership, owner, Map.of("roleCode", "FIELD_OFFICER", "version", version)).status()).isEqualTo(200);
        Response stale = api.get("/me", viewer);
        assertThat(stale.status()).isEqualTo(401);
        assertThat(stale.error()).isEqualTo("PERMISSIONS_CHANGED");

        // suspended: access ends at once
        String fresh = api.post("/auth/login", null, Map.of("email", "viewer@volta.test", "password", PASSWORD)).data().path("accessToken").asString();
        String freshInVolta = api.post("/auth/switch-organisation", fresh,
                Map.of("organisationId", api.get("/organisation", owner).data().path("id").asString())).data().path("accessToken").asString();
        version = api.get("/members/" + viewerMembership, owner).data().path("version").asLong();
        assertThat(api.patch("/members/" + viewerMembership, owner, Map.of("status", "SUSPENDED", "version", version)).status()).isEqualTo(200);
        Response suspended = api.get("/me", freshInVolta);
        assertThat(suspended.status()).isEqualTo(403);
        assertThat(suspended.error()).isEqualTo("ACCESS_REVOKED");

        version = api.get("/members/" + viewerMembership, owner).data().path("version").asLong();
        assertThat(api.patch("/members/" + viewerMembership, owner, Map.of("status", "ACTIVE", "version", version)).status()).isEqualTo(200);
        assertThat(api.send("DELETE", "/members/" + ownerMembership, owner, null, null).error()).isEqualTo("CANNOT_CHANGE_SELF");
    }

    @Test
    @Order(7)
    void ownershipTransferAndRemoval() {
        assertThat(api.post("/organisation/transfer-ownership", owner, Map.of("membershipId", viewerMembership)).status()).isEqualTo(200);
        // the old owner's token carries OWNER: stale now, so it refreshes into Admin
        assertThat(api.get("/me", owner).error()).isEqualTo("PERMISSIONS_CHANGED");
        admin = api.post("/auth/login", null, Map.of("email", "owner@volta.test", "password", PASSWORD)).data().path("accessToken").asString();
        assertThat(api.get("/me", admin).data().path("membership").path("role").asString()).isEqualTo("ADMIN");

        // an Admin cannot touch the Owner
        assertThat(api.send("DELETE", "/members/" + viewerMembership, admin, null, null).status()).isEqualTo(403);
        assertThat(api.post("/organisation/transfer-ownership", admin, Map.of("membershipId", viewerMembership)).status()).isEqualTo(403);
    }

    @Test
    @Order(8)
    void anotherOrganisationsMembersAreNotFound() {
        assertThat(api.get("/members/" + viewerMembership, ownerB).status()).isEqualTo(404);
        assertThat(api.patch("/members/" + viewerMembership, ownerB, Map.of("roleCode", "ADMIN", "version", 0)).status()).isEqualTo(404);
        assertThat(api.send("DELETE", "/members/" + viewerMembership, ownerB, null, null).status()).isEqualTo(404);
        assertThat(api.post("/invitations", ownerB, invite("q@lake.test", "VIEWER", east, List.of())).status()).isEqualTo(404);
    }

    @Test
    @Order(9)
    void anAdminLimitedToABranchManagesOnlyPeopleWithinIt() {
        Map<String, Object> scoped = invite("scoped@volta.test", "ADMIN", east, List.of());
        assertThat(api.post("/invitations", admin, scoped).status()).isEqualTo(201);
        String token = lastInvitationToken("scoped@volta.test");
        String scopedAdmin = api.post("/invitations/accept", null, Map.of("token", token, "password", PASSWORD))
                .data().path("accessToken").asString();
        String ownMembership = api.get("/me", scopedAdmin).data().path("membership").path("id").asString();

        // the Owner and the old Owner have access to every branch: out of this admin's reach
        List<String> visible = api.get("/members", scopedAdmin).data().path("pageResult").valueStream()
                .map(m -> m.path("id").asString()).toList();
        assertThat(visible).containsExactly(ownMembership);
        assertThat(api.get("/members/" + viewerMembership, scopedAdmin).status()).isEqualTo(404);
        assertThat(api.patch("/members/" + viewerMembership, scopedAdmin, Map.of("roleCode", "VIEWER", "version", 0)).status()).isEqualTo(404);

        // nor can it give more than it has, or see invitations beyond its branches
        Map<String, Object> wide = invite("wide@volta.test", "VIEWER", east, List.of());
        wide.put("branchScope", "ALL");
        assertThat(api.post("/invitations", scopedAdmin, wide).status()).isEqualTo(403);
        assertThat(api.post("/invitations", scopedAdmin, invite("w@volta.test", "VIEWER", west, List.of())).status()).isEqualTo(404);
        api.post("/invitations", admin, invite("westie@volta.test", "VIEWER", west, List.of()));
        assertThat(api.get("/invitations", scopedAdmin).data().path("pageResult").valueStream()
                .map(i -> i.path("email").asString())).doesNotContain("westie@volta.test");
    }

    private String lastInvitationToken(String email) {
        ArgumentCaptor<String> token = ArgumentCaptor.forClass(String.class);
        verify(mailer, atLeastOnce()).sendInvitation(eq(email), anyString(), anyString(), anyString(), token.capture());
        return token.getValue();
    }

    private static Map<String, Object> signup(String organisation, String email) {
        Map<String, Object> m = new HashMap<>();
        m.put("organisationName", organisation);
        m.put("regionCode", "TV");
        m.put("email", email);
        m.put("password", PASSWORD);
        m.put("fullName", "Owner");
        return m;
    }

    private static Map<String, Object> branch(String name, String parentId) {
        return Map.of("name", name, "type", "CLINIC", "parentId", parentId);
    }

    private static Map<String, Object> invite(String email, String role, String home, List<String> extras) {
        Map<String, Object> m = new HashMap<>();
        m.put("email", email);
        m.put("roleCode", role);
        if (home != null) m.put("homeBranchId", home);
        m.put("branchIds", extras);
        return m;
    }
}
