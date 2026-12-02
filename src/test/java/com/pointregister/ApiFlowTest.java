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
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import tools.jackson.databind.JsonNode;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.verify;

/**
 * The Phase 1 API end to end against a real PostgreSQL, with the app connected as asset_app (row-level security
 * on): sign-up of two organisations, sign-in and refresh rotation, the branch tree, and cross-tenant isolation.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ApiFlowTest {
    private static final String PASSWORD = "correct horse battery";

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        String url = TestDatabases.create("asset_api_flow");
        dbUrl = url;
        registry.add("spring.datasource.url", () -> url);
        registry.add("spring.datasource.username", () -> TestDatabases.APP_USER);
        registry.add("spring.datasource.password", () -> TestDatabases.APP_PASSWORD);
        registry.add("spring.flyway.user", () -> TestDatabases.OWNER_USER);
        registry.add("spring.flyway.password", () -> TestDatabases.OWNER_PASSWORD);
        registry.add("auth.refresh-cookie.secure", () -> "false");
    }

    @LocalServerPort
    int port;

    static String dbUrl;

    // kept across the ordered test methods, so a later test can read the code sent at sign-up
    @MockitoBean(reset = org.springframework.test.context.bean.override.mockito.MockReset.NONE)
    Mailer mailer;

    ApiClient api;
    String tokenA;
    String refreshA;
    String tokenB;
    String headA;
    String headB;
    String childA;
    String grandchildA;

    @BeforeAll
    void client() {
        api = new ApiClient(port);
    }

    @Test
    @Order(1)
    void signUpCreatesOrganisationHeadOfficeAndOwner() {
        Response r = api.post("/auth/signup", null, signup("Kofi Ventures", "owner-a@example.test"));
        assertThat(r.status()).isEqualTo(201);
        JsonNode session = r.data().path("session");
        assertThat(session.path("organisation").path("code").asString()).matches("ORG-[0-9A-HJKMNP-TV-Z]{6}");
        assertThat(session.path("membership").path("role").asString()).isEqualTo("OWNER");
        assertThat(session.path("homeBranch").path("type").asString()).isEqualTo("HEAD_OFFICE");
        assertThat(session.path("homeBranch").path("name").asString()).isEqualTo("Kofi Ventures");
        assertThat(session.path("activeBranch").path("id").asString()).isEqualTo(session.path("homeBranch").path("id").asString());
        assertThat(session.path("user").path("emailVerified").asBoolean()).isFalse();
        assertThat(r.refreshCookie()).isPresent();
        tokenA = r.data().path("accessToken").asString();
        refreshA = r.refreshCookie().orElseThrow();
        headA = session.path("homeBranch").path("id").asString();

        Response b = api.post("/auth/signup", null, signup("Ama Holdings", "owner-b@example.test"));
        assertThat(b.status()).isEqualTo(201);
        tokenB = b.data().path("accessToken").asString();
        headB = b.data().path("session").path("homeBranch").path("id").asString();
    }

    @Test
    @Order(2)
    void signUpRules() {
        assertThat(api.post("/auth/signup", null, signup("Again", "OWNER-A@example.test")).error()).isEqualTo("EMAIL_TAKEN");
        Map<String, Object> weak = signup("Weak", "weak@example.test");
        weak.put("password", "short");
        assertThat(api.post("/auth/signup", null, weak).error()).isEqualTo("PASSWORD_TOO_SHORT");
        weak.put("password", "password123");
        assertThat(api.post("/auth/signup", null, weak).error()).isEqualTo("PASSWORD_TOO_COMMON");
        Map<String, Object> region = signup("Nowhere", "region@example.test");
        region.put("regionCode", "XX");
        assertThat(api.post("/auth/signup", null, region).error()).isEqualTo("REGION_INVALID");
    }

    @Test
    @Order(3)
    void buildAThreeLevelTree() {
        Response child = api.post("/branches", tokenA, branch("Kumasi", "BRANCH", headA));
        assertThat(child.status()).isEqualTo(201);
        assertThat(child.data().path("depth").asInt()).isEqualTo(2);
        childA = child.data().path("id").asString();

        Response grandchild = api.post("/branches", tokenA, branch("Kumasi Depot", "DEPOT", childA));
        assertThat(grandchild.status()).isEqualTo(201);
        assertThat(grandchild.data().path("depth").asInt()).isEqualTo(3);
        assertThat(grandchild.data().path("path").asString()).isEqualTo("b1.b2.b3");
        grandchildA = grandchild.data().path("id").asString();

        Response tree = api.get("/branches?view=tree", tokenA);
        assertThat(tree.status()).isEqualTo(200);
        assertThat(tree.data()).hasSize(1);
        assertThat(tree.data().get(0).path("children").get(0).path("children").get(0).path("name").asString()).isEqualTo("Kumasi Depot");

        Response page = api.get("/branches?page=0&size=2&sort=name,asc", tokenA);
        assertThat(page.data().path("count").asLong()).isEqualTo(3);
        assertThat(page.data().path("pageResult")).hasSize(2);
        assertThat(page.data().path("totalPages").asInt()).isEqualTo(2);

        Response crumbs = api.get("/branches/" + grandchildA + "/ancestors", tokenA);
        assertThat(crumbs.data()).hasSize(3);
    }

    @Test
    @Order(4)
    void moveRules() {
        long rootVersion = api.get("/branches/" + headA, tokenA).data().path("version").asLong();
        Response cycle = api.post("/branches/" + headA + "/move", tokenA, Map.of("newParentId", grandchildA, "version", rootVersion));
        assertThat(cycle.status()).isEqualTo(400);
        assertThat(cycle.error()).isEqualTo("BRANCH_CYCLE");

        // the depot moves up under the head office, keeping its label
        long depotVersion = api.get("/branches/" + grandchildA, tokenA).data().path("version").asLong();
        Response moved = api.post("/branches/" + grandchildA + "/move", tokenA, Map.of("newParentId", headA, "version", depotVersion));
        assertThat(moved.status()).isEqualTo(200);
        assertThat(moved.data().path("path").asString()).isEqualTo("b1.b3");
        assertThat(moved.data().path("depth").asInt()).isEqualTo(2);

        Response stale = api.post("/branches/" + grandchildA + "/move", tokenA, Map.of("newParentId", childA, "version", depotVersion));
        assertThat(stale.status()).isEqualTo(409);
        assertThat(stale.error()).isEqualTo("VERSION_CONFLICT");
    }

    @Test
    @Order(5)
    void editAndVersionConflict() {
        long version = api.get("/branches/" + childA, tokenA).data().path("version").asLong();
        Response ok = api.patch("/branches/" + childA, tokenA, Map.of("name", "Kumasi Central", "code", "KSI", "version", version));
        assertThat(ok.status()).isEqualTo(200);
        assertThat(ok.data().path("name").asString()).isEqualTo("Kumasi Central");

        Response stale = api.patch("/branches/" + childA, tokenA, Map.of("name", "Old", "version", version));
        assertThat(stale.status()).isEqualTo(409);
        assertThat(stale.error()).isEqualTo("VERSION_CONFLICT");

        Response duplicate = api.post("/branches", tokenA, Map.of("name", "Other", "type", "BRANCH", "parentId", headA, "code", "ksi"));
        assertThat(duplicate.error()).isEqualTo("BRANCH_CODE_TAKEN");
    }

    @Test
    @Order(6)
    void anotherOrganisationsRecordsAreNotFound() {
        assertThat(api.get("/branches/" + headB, tokenA).status()).isEqualTo(404);
        assertThat(api.patch("/branches/" + headB, tokenA, Map.of("name", "Hijacked")).status()).isEqualTo(404);
        assertThat(api.post("/branches", tokenA, branch("Sneaky", "BRANCH", headB)).status()).isEqualTo(404);
        long childVersion = api.get("/branches/" + childA, tokenA).data().path("version").asLong();
        assertThat(api.post("/branches/" + childA + "/move", tokenA, Map.of("newParentId", headB, "version", childVersion)).status()).isEqualTo(404);
        assertThat(api.post("/branches/" + headB + "/close", tokenA, null).status()).isEqualTo(404);
        assertThat(api.put("/me/active-branch", tokenA, Map.of("branchId", headB)).status()).isEqualTo(404);
        assertThat(api.post("/auth/switch-organisation", tokenA,
                Map.of("organisationId", api.get("/organisation", tokenB).data().path("id").asString())).status()).isEqualTo(404);

        Response listB = api.get("/branches", tokenB);
        assertThat(listB.data().path("count").asLong()).isEqualTo(1);
        assertThat(api.get("/branches/" + headB, tokenB).data().path("name").asString()).isEqualTo("Ama Holdings");
    }

    @Test
    @Order(7)
    void closeRules() {
        Response withChildren = api.post("/branches/" + headA + "/close", tokenA, null);
        assertThat(withChildren.error()).isEqualTo("BRANCH_HAS_ACTIVE_CHILDREN");

        assertThat(api.post("/branches/" + grandchildA + "/close", tokenA, null).data().path("status").asString()).isEqualTo("CLOSED");
        Response closedEdit = api.patch("/branches/" + grandchildA, tokenA, Map.of("name", "Nope"));
        assertThat(closedEdit.error()).isEqualTo("BRANCH_CLOSED");
        assertThat(api.post("/branches/" + grandchildA + "/reopen", tokenA, null).data().path("status").asString()).isEqualTo("ACTIVE");

        assertThat(api.post("/branches/" + headB + "/close", tokenB, null).error()).isEqualTo("LAST_ACTIVE_BRANCH");
    }

    @Test
    @Order(8)
    void refreshRotatesAndReuseEndsTheSession() {
        Response first = api.refresh(refreshA);
        assertThat(first.status()).isEqualTo(200);
        String rotated = first.refreshCookie().orElseThrow();
        assertThat(rotated).isNotEqualTo(refreshA);

        // the old token again at once from the same browser: a retry (two tabs), so an access token and no new cookie
        Response retry = api.refresh(refreshA);
        assertThat(retry.status()).isEqualTo(200);
        assertThat(retry.data().path("accessToken").asString()).isNotBlank();
        assertThat(retry.refreshCookie()).isEmpty();
        assertThat(api.get("/me", retry.data().path("accessToken").asString()).status()).isEqualTo(200);
        // the cookie the first refresh set is still the family's current one
        Response next = api.refresh(rotated);
        assertThat(next.status()).isEqualTo(200);
        rotated = next.refreshCookie().orElseThrow();

        // an old token after the grace window: treated as stolen, so the whole family is revoked
        TestDatabases.exec(dbUrl, "UPDATE refresh_token SET revoked_at = now() - interval '1 minute' WHERE revoked_at IS NOT NULL");
        assertThat(api.refresh(refreshA).status()).isEqualTo(401);
        assertThat(api.refresh(rotated).status()).isEqualTo(401);

        Response noHeader = api.send("POST", "/auth/refresh", null, null, rotated);
        assertThat(noHeader.status()).isIn(400, 401);
    }

    @Test
    @Order(9)
    void signIn() {
        Response wrong = api.post("/auth/login", null, Map.of("email", "owner-a@example.test", "password", "wrong password!"));
        assertThat(wrong.status()).isEqualTo(401);
        assertThat(wrong.error()).isEqualTo("INVALID_CREDENTIALS");

        Response ok = api.post("/auth/login", null, Map.of("email", "Owner-A@Example.test", "password", PASSWORD));
        assertThat(ok.status()).isEqualTo(200);
        assertThat(ok.data().path("session").path("accessibleBranches")).hasSize(3);
        tokenA = ok.data().path("accessToken").asString();
    }

    @Test
    @Order(10)
    void verifyEmailWithTheEmailedCode() {
        ArgumentCaptor<String> code = ArgumentCaptor.forClass(String.class);
        verify(mailer, org.mockito.Mockito.atLeastOnce()).sendEmailVerification(eq("owner-a@example.test"), any(), code.capture(), anyString());
        assertThat(api.post("/auth/email/verify", tokenA, Map.of("code", "000000")).error()).isEqualTo("CODE_INVALID");
        assertThat(api.post("/auth/email/verify", tokenA, Map.of("code", code.getValue())).status()).isEqualTo(200);
        assertThat(api.get("/me", tokenA).data().path("user").path("emailVerified").asBoolean()).isTrue();
    }

    @Test
    @Order(11)
    void organisationDetailsAndSwitcher() {
        JsonNode org = api.get("/organisation", tokenA).data();
        Response updated = api.patch("/organisation", tokenA, Map.of("city", "Accra", "tin", "C0001234567", "version", org.path("version").asLong()));
        assertThat(updated.status()).isEqualTo(200);
        assertThat(updated.data().path("city").asString()).isEqualTo("Accra");
        List<?> choices = api.get("/me/organisations", tokenA).data().valueStream().toList();
        assertThat(choices).hasSize(1);
        assertThat(api.put("/me/active-branch", tokenA, Map.of("branchId", childA)).data()
                .path("activeBranch").path("id").asString()).isEqualTo(childA);
    }

    @Test
    @Order(12)
    void publicAndProtectedRoutes() {
        assertThat(api.get("/me", null).status()).isEqualTo(401);
        assertThat(api.get("/me", "not-a-token").status()).isEqualTo(401);
        assertThat(api.get("/reference/regions", null).data()).hasSize(16);
        // the seven of Phase 1 and the Technician (Phase 6)
        assertThat(api.get("/roles", tokenA).data()).hasSize(8);
    }

    private static Map<String, Object> signup(String organisation, String email) {
        Map<String, Object> m = new HashMap<>();
        m.put("organisationName", organisation);
        m.put("regionCode", "GA");
        m.put("email", email);
        m.put("password", PASSWORD);
        m.put("fullName", "Test Owner");
        return m;
    }

    private static Map<String, Object> branch(String name, String type, String parentId) {
        return Map.of("name", name, "type", type, "parentId", parentId);
    }
}
