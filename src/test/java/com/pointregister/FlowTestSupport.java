package com.pointregister;

import com.pointregister.notification.Mailer;
import com.pointregister.support.ApiClient;
import com.pointregister.support.ApiClient.Response;
import com.pointregister.support.TestDatabases;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.TestInstance;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.bean.override.mockito.MockReset;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import tools.jackson.databind.JsonNode;

import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;

/**
 * What the end-to-end flow tests share: a database of their own (the app connected as asset_app, row-level security
 * on), organisations signed up through the API, members invited and accepted by role, files uploaded through the
 * pre-signed links, and assets registered. Each test class drives one area of the API as its users would.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
abstract class FlowTestSupport {
    static final String PASSWORD = "correct horse battery";
    static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0x0D, 'I', 'H', 'D', 'R'};

    static String dbUrl;

    /** The database and settings every flow test uses; called from each class's {@code @DynamicPropertySource}. */
    static void configure(DynamicPropertyRegistry registry, String database) {
        String url = TestDatabases.create(database);
        dbUrl = url;
        registry.add("spring.datasource.url", () -> url);
        registry.add("spring.datasource.username", () -> TestDatabases.APP_USER);
        registry.add("spring.datasource.password", () -> TestDatabases.APP_PASSWORD);
        registry.add("spring.flyway.user", () -> TestDatabases.OWNER_USER);
        registry.add("spring.flyway.password", () -> TestDatabases.OWNER_PASSWORD);
        registry.add("auth.refresh-cookie.secure", () -> "false");
        registry.add("storage.signing-key", () -> "test-signing-key-test-signing-key");
    }

    @LocalServerPort
    int port;

    @MockitoBean(reset = MockReset.NONE)
    Mailer mailer;

    ApiClient api;

    @BeforeAll
    void client() {
        api = new ApiClient(port);
    }

    /** A signed-in member: their token, membership and home branch. */
    record Member(String token, String membershipId, String homeBranchId) {
    }

    /** Signs up an organisation and confirms the owner's email; the owner. */
    Member signUp(String organisation, String email) {
        Response r = api.post("/auth/signup", null, Map.of("organisationName", organisation, "regionCode", "GA", "email", email,
                "password", PASSWORD));
        assertThat(r.status()).as("sign-up " + r.body()).isEqualTo(201);
        String token = r.data().path("accessToken").asString();
        ArgumentCaptor<String> code = ArgumentCaptor.forClass(String.class);
        verify(mailer, atLeastOnce()).sendEmailVerification(eq(email), any(), code.capture(), anyString());
        ok(api.post("/auth/email/verify", token, Map.of("code", code.getValue())));
        return me(token);
    }

    /** Invites someone with this role (every branch, or {@code branches} only) and accepts as them; the new member. */
    Member invite(Member by, String email, String role, String homeBranchId, List<String> branches) {
        Map<String, Object> body = new HashMap<>();
        body.put("email", email);
        body.put("fullName", email.substring(0, email.indexOf('@')));
        body.put("roleCode", role);
        body.put("homeBranchId", homeBranchId);
        body.put("branchScope", branches.isEmpty() ? "ALL" : "SELECTED");
        if (!branches.isEmpty()) body.put("branchIds", branches);
        ok(api.post("/invitations", by.token(), body));
        ArgumentCaptor<String> link = ArgumentCaptor.forClass(String.class);
        verify(mailer, atLeastOnce()).sendInvitation(eq(email), anyString(), anyString(), anyString(), link.capture());
        Response accepted = api.post("/invitations/accept", null, Map.of("token", link.getValue(), "password", PASSWORD));
        assertThat(accepted.status()).as("accept " + accepted.body()).isEqualTo(200);
        return me(accepted.data().path("accessToken").asString());
    }

    Member me(String token) {
        JsonNode me = ok(api.get("/me", token)).data();
        return new Member(token, me.path("membership").path("id").asString(), me.path("homeBranch").path("id").asString());
    }

    /** Uploads a small PNG through the pre-signed link and confirms it; the media id (unattached). */
    String upload(Member by, String kind) {
        JsonNode ticket = ok(api.post("/media/upload-url", by.token(), Map.of("kind", kind, "contentType", "image/png", "size", PNG.length))).data();
        assertThat(ApiClient.upload(ticket.path("url").asString(), "image/png", PNG)).isEqualTo(200);
        return ok(api.post("/media", by.token(), Map.of("kind", kind, "key", ticket.path("key").asString()))).data().path("id").asString();
    }

    String photo(Member by) {
        return upload(by, "PHOTO");
    }

    String document(Member by) {
        return upload(by, "DOCUMENT");
    }

    /** The first leaf category of the sector whose code contains {@code code} (or the first leaf at all). */
    String category(Member by, String sector, String code) {
        JsonNode tree = ok(api.get("/categories?sector=" + sector, by.token())).data();
        List<JsonNode> leaves = new ArrayList<>();
        collect(tree, leaves);
        assertThat(leaves).as("leaf categories of " + sector).isNotEmpty();
        return leaves.stream().filter(c -> c.path("code").asString().contains(code)).findFirst().orElse(leaves.getFirst())
                .path("id").asString();
    }

    private static void collect(JsonNode nodes, List<JsonNode> out) {
        for (JsonNode n : nodes) {
            JsonNode children = n.path("children");
            if (children.isArray() && !children.isEmpty()) collect(children, out);
            else out.add(n);
        }
    }

    /** Registers an asset; the asset as the API answers it. */
    JsonNode asset(Member by, String categoryId, String branchId, String name, String cost, String acquired, Integer lifeMonths) {
        return asset(by, categoryId, branchId, name, cost, acquired, lifeMonths, Map.of());
    }

    /** As above, with values for the category's fields ({@code attributes}). */
    JsonNode asset(Member by, String categoryId, String branchId, String name, String cost, String acquired, Integer lifeMonths,
                   Map<String, Object> attributes) {
        Map<String, Object> body = new HashMap<>();
        if (!attributes.isEmpty()) body.put("attributes", attributes);
        body.put("categoryId", categoryId);
        body.put("branchId", branchId);
        body.put("name", name);
        if (cost != null) {
            body.put("acquisitionCost", new java.math.BigDecimal(cost));
            body.put("currency", "GHS");
        }
        if (acquired != null) {
            body.put("acquisitionDate", acquired);
            body.put("inServiceDate", acquired);
        }
        if (lifeMonths != null) body.put("usefulLifeMonths", lifeMonths);
        Response r = api.post("/assets", by.token(), body);
        assertThat(r.status()).as("register " + name + ": " + r.body()).isEqualTo(201);
        return r.data();
    }

    long version(String path, Member by) {
        return ok(api.get(path, by.token())).data().path("version").asLong();
    }

    /** The response, after checking it succeeded (2xx), with the body in the failure message. */
    static Response ok(Response r) {
        assertThat(r.status()).as(r.raw().request().method() + " " + r.raw().request().uri().getPath() + " -> " + r.body())
                .isBetween(200, 299);
        return r;
    }

    /** The error code of a refused call, after checking its status. */
    static String refused(Response r, int status) {
        assertThat(r.status()).as(r.raw().request().method() + " " + r.raw().request().uri().getPath() + " -> " + r.body()).isEqualTo(status);
        return r.error();
    }

    /** A request body from key, value pairs (Map.of stops at ten). */
    static Map<String, Object> map(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }

    static String id(Response r) {
        return r.data().path("id").asString();
    }
}
