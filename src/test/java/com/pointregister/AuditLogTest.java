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

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;

/** The audit log records data changes and security events, is searchable and exportable, and stays per organisation. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AuditLogTest {
    private static final String PASSWORD = "correct horse battery";

    @DynamicPropertySource
    static void config(DynamicPropertyRegistry registry) {
        String url = TestDatabases.create("asset_audit");
        registry.add("spring.datasource.url", () -> url);
        registry.add("spring.datasource.username", () -> TestDatabases.APP_USER);
        registry.add("spring.datasource.password", () -> TestDatabases.APP_PASSWORD);
        registry.add("spring.flyway.user", () -> TestDatabases.OWNER_USER);
        registry.add("spring.flyway.password", () -> TestDatabases.OWNER_PASSWORD);
    }

    @LocalServerPort
    int port;

    @MockitoBean(reset = MockReset.NONE)
    Mailer mailer;

    ApiClient api;
    String owner;
    String branch;

    @BeforeAll
    void client() {
        api = new ApiClient(port);
    }

    @Test
    @Order(1)
    void dataChangesAreRecordedWithTheirValues() {
        Response signup = api.post("/auth/signup", null, Map.of("organisationName", "Audit Ltd", "regionCode", "GA",
                "email", "audit@example.test", "password", PASSWORD, "fullName", "Ada Audit"));
        owner = signup.data().path("accessToken").asString();
        String head = signup.data().path("session").path("homeBranch").path("id").asString();
        branch = api.post("/branches", owner, Map.of("name", "Tema", "type", "BRANCH", "parentId", head)).data().path("id").asString();
        long version = api.get("/branches/" + branch, owner).data().path("version").asLong();
        api.patch("/branches/" + branch, owner, Map.of("name", "Tema Port", "version", version));

        List<JsonNode> entries = api.get("/audit-log?entityId=" + branch, owner).data().path("pageResult").valueStream().toList();
        JsonNode created = entries.stream().filter(e -> e.path("action").asString().equals("BRANCH_CREATE")).findFirst().orElseThrow();
        assertThat(created.path("changes").path("name").get(1).asString()).isEqualTo("Tema");
        assertThat(created.path("actorEmail").asString()).isEqualTo("audit@example.test");
        assertThat(created.path("ip").asString()).isNotBlank();
        JsonNode updated = entries.stream().filter(e -> e.path("action").asString().equals("BRANCH_UPDATE")).findFirst().orElseThrow();
        assertThat(updated.path("changes").path("name").get(0).asString()).isEqualTo("Tema");
        assertThat(updated.path("changes").path("name").get(1).asString()).isEqualTo("Tema Port");
        // bookkeeping columns are left out
        assertThat(updated.path("changes").has("version")).isFalse();
        assertThat(updated.path("changes").has("updatedAt")).isFalse();
    }

    @Test
    @Order(2)
    void secretsAreNeverRecorded() {
        ArgumentCaptor<String> code = ArgumentCaptor.forClass(String.class);
        verify(mailer, atLeastOnce()).sendEmailVerification(eq("audit@example.test"), any(), code.capture(), anyString());
        api.post("/auth/email/verify", owner, Map.of("code", code.getValue()));
        String head = api.get("/me", owner).data().path("homeBranch").path("id").asString();
        api.post("/invitations", owner, Map.of("email", "new@example.test", "roleCode", "VIEWER", "homeBranchId", head));
        JsonNode created = api.get("/audit-log?action=INVITATION_CREATE", owner).data().path("pageResult").get(0);
        assertThat(created.path("changes").path("tokenHash").get(1).asString()).isEqualTo("changed");
        assertThat(created.path("changes").path("email").get(1).asString()).isEqualTo("new@example.test");
    }

    @Test
    @Order(3)
    void securityEventsAreRecorded() {
        api.post("/auth/login", null, Map.of("email", "audit@example.test", "password", "not my password"));
        JsonNode failed = api.get("/audit-log?action=SIGN_IN_FAILED", owner).data().path("pageResult").get(0);
        assertThat(failed.path("changes").path("method").asString()).isEqualTo("password");
        assertThat(api.get("/audit-log?action=SIGN_IN", owner).data().path("count").asLong()).isGreaterThanOrEqualTo(1);
    }

    @Test
    @Order(4)
    void filtersAndCsvExport() {
        assertThat(api.get("/audit-log?from=2000-01-01&to=2000-01-02", owner).data().path("count").asLong()).isZero();
        assertThat(api.get("/audit-log?from=yesterday", owner).error()).isEqualTo("DATE_INVALID");
        Response csv = api.send("GET", "/audit-log/export?entityType=branch", owner, null, null);
        assertThat(csv.status()).isEqualTo(200);
        assertThat(csv.raw().headers().firstValue("content-type").orElse("")).startsWith("text/csv");
        assertThat(csv.raw().body()).startsWith("occurred_at,actor_type,actor,action,entity_type").contains("BRANCH_UPDATE");
    }

    @Test
    @Order(5)
    void onlyPermittedRolesInTheSameOrganisationSeeIt() {
        Response other = api.post("/auth/signup", null, Map.of("organisationName", "Other Ltd", "regionCode", "GA",
                "email", "other@example.test", "password", PASSWORD));
        String otherOwner = other.data().path("accessToken").asString();
        assertThat(api.get("/audit-log?entityId=" + branch, otherOwner).data().path("count").asLong()).isZero();

        String head = api.get("/me", owner).data().path("homeBranch").path("id").asString();
        api.post("/invitations", owner, Map.of("email", "viewer@example.test", "roleCode", "VIEWER", "homeBranchId", head));
        ArgumentCaptor<String> token = ArgumentCaptor.forClass(String.class);
        verify(mailer, atLeastOnce()).sendInvitation(eq("viewer@example.test"), anyString(), anyString(), anyString(), token.capture());
        String viewer = api.post("/invitations/accept", null, Map.of("token", token.getValue(), "password", PASSWORD))
                .data().path("accessToken").asString();
        assertThat(api.get("/audit-log", viewer).status()).isEqualTo(403);
    }
}
