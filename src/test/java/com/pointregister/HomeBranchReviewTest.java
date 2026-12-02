package com.pointregister;

import com.pointregister.notification.Mailer;
import com.pointregister.support.ApiClient;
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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;

/**
 * Carry-over item 11: "if a user's home branch is ... moved out of their scope, an Admin must give them a new home
 * branch. The members screen flags anyone affected." A move that takes a SELECTED member's home branch out from under
 * their extra branches flags them until an Admin sets their branches again.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class HomeBranchReviewTest {
    private static final String PASSWORD = "correct horse battery";

    @DynamicPropertySource
    static void config(DynamicPropertyRegistry registry) {
        String url = TestDatabases.create("asset_homereview");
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
    String east;
    String eastDepot;
    String west;
    String depotWorker;
    String eastWorker;

    @BeforeAll
    void setUp() {
        api = new ApiClient(port);
        owner = api.post("/auth/signup", null, signup("Kintampo Stores", "owner@kintampo.test")).data().path("accessToken").asString();
        // inviting needs a verified email
        ArgumentCaptor<String> code = ArgumentCaptor.forClass(String.class);
        verify(mailer, atLeastOnce()).sendEmailVerification(eq("owner@kintampo.test"), any(), code.capture(), anyString());
        api.post("/auth/email/verify", owner, Map.of("code", code.getValue()));
        String head = api.get("/me", owner).data().path("homeBranch").path("id").asString();
        east = api.post("/branches", owner, branch("East", head)).data().path("id").asString();
        eastDepot = api.post("/branches", owner, branch("East Depot", east)).data().path("id").asString();
        west = api.post("/branches", owner, branch("West", head)).data().path("id").asString();
        // works at the depot and was given the whole East region
        depotWorker = join("depot@kintampo.test", eastDepot, List.of(east));
        // only their home branch: their scope is the home subtree itself, which moves with it
        eastWorker = join("east@kintampo.test", east, List.of());
    }

    @Test
    @Order(1)
    void nobodyIsFlaggedBeforeAMove() {
        assertThat(member(depotWorker).path("needsHomeBranch").asBoolean()).isFalse();
        assertThat(member(depotWorker).has("homeBranchIssue")).isFalse();
        assertThat(api.get("/members?needsHomeBranch=true", owner).data().path("pageResult").size()).isZero();
    }

    @Test
    @Order(2)
    void aMoveOutOfTheGivenRegionFlagsTheMember() {
        long version = api.get("/branches/" + eastDepot, owner).data().path("version").asLong();
        assertThat(api.post("/branches/" + eastDepot + "/move", owner, Map.of("newParentId", west, "version", version)).status())
                .isEqualTo(200);

        JsonNode moved = member(depotWorker);
        assertThat(moved.path("needsHomeBranch").asBoolean()).isTrue();
        assertThat(moved.path("homeBranchIssue").asString()).isEqualTo("MOVED_OUT_OF_SCOPE");
        assertThat(member(eastWorker).path("needsHomeBranch").asBoolean()).isFalse();

        List<String> flagged = api.get("/members?needsHomeBranch=true", owner).data().path("pageResult").valueStream()
                .map(m -> m.path("id").asString()).toList();
        assertThat(flagged).containsExactly(depotWorker);

        assertThat(api.get("/audit-log?action=HOME_BRANCH_OUT_OF_SCOPE", owner).data().path("pageResult").size()).isEqualTo(1);
        JsonNode move = api.get("/audit-log?action=BRANCH_MOVED", owner).data().path("pageResult").get(0);
        assertThat(move.path("changes").path("membersNeedingHomeBranch").asInt()).isEqualTo(1);

        // moving it back does not clear the flag by itself: an Admin settles it
        version = api.get("/branches/" + eastDepot, owner).data().path("version").asLong();
        api.post("/branches/" + eastDepot + "/move", owner, Map.of("newParentId", east, "version", version));
        assertThat(member(depotWorker).path("needsHomeBranch").asBoolean()).isTrue();
    }

    @Test
    @Order(3)
    void settingTheHomeBranchAgainClearsTheFlag() {
        long version = member(depotWorker).path("version").asLong();
        JsonNode updated = api.patch("/members/" + depotWorker, owner, Map.of("homeBranchId", eastDepot, "version", version)).data();
        assertThat(updated.path("needsHomeBranch").asBoolean()).isFalse();
        assertThat(updated.has("homeBranchIssue")).isFalse();
        assertThat(api.get("/members?needsHomeBranch=true", owner).data().path("pageResult").size()).isZero();
    }

    // ---- helpers

    private JsonNode member(String id) {
        return api.get("/members/" + id, owner).data();
    }

    private String join(String email, String home, List<String> extras) {
        Map<String, Object> invite = new HashMap<>();
        invite.put("email", email);
        invite.put("roleCode", "VIEWER");
        invite.put("homeBranchId", home);
        invite.put("branchIds", extras);
        assertThat(api.post("/invitations", owner, invite).status()).isEqualTo(201);
        ArgumentCaptor<String> token = ArgumentCaptor.forClass(String.class);
        verify(mailer, atLeastOnce()).sendInvitation(eq(email), anyString(), anyString(), anyString(), token.capture());
        String access = api.post("/invitations/accept", null, Map.of("token", token.getValue(), "password", PASSWORD))
                .data().path("accessToken").asString();
        return api.get("/me", access).data().path("membership").path("id").asString();
    }

    private static Map<String, Object> branch(String name, String parentId) {
        return Map.of("name", name, "type", "CLINIC", "parentId", parentId);
    }

    private static Map<String, Object> signup(String organisation, String email) {
        Map<String, Object> m = new HashMap<>();
        m.put("organisationName", organisation);
        m.put("regionCode", "TV");
        m.put("email", email);
        m.put("password", PASSWORD);
        return m;
    }
}
