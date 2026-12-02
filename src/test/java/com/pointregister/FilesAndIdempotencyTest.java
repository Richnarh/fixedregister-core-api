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

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;

/** Logo and verification uploads through pre-signed links, and idempotency keys. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class FilesAndIdempotencyTest {
    private static final String PASSWORD = "correct horse battery";
    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0x0D, 'I', 'H', 'D', 'R'};
    private static final byte[] PDF = "%PDF-1.7\n1 0 obj\n<<>>\nendobj\n%%EOF".getBytes();

    @LocalServerPort
    int port;

    @MockitoBean(reset = MockReset.NONE)
    Mailer mailer;

    @DynamicPropertySource
    static void config(DynamicPropertyRegistry registry) {
        String url = TestDatabases.create("asset_files");
        registry.add("spring.datasource.url", () -> url);
        registry.add("spring.datasource.username", () -> TestDatabases.APP_USER);
        registry.add("spring.datasource.password", () -> TestDatabases.APP_PASSWORD);
        registry.add("spring.flyway.user", () -> TestDatabases.OWNER_USER);
        registry.add("spring.flyway.password", () -> TestDatabases.OWNER_PASSWORD);
        registry.add("storage.signing-key", () -> "test-signing-key-test-signing-key");
    }

    ApiClient api;
    final HttpClient http = HttpClient.newHttpClient();
    String owner;
    String other;
    String logoKey;

    @BeforeAll
    void setUp() {
        api = new ApiClient(port);
        owner = signup("Files Ltd", "files@example.test");
        other = signup("Other Ltd", "other-files@example.test");
    }

    @Test
    @Order(1)
    void aLogoIsUploadedConfirmedAndServedThroughASignedLink() throws Exception {
        assertThat(api.post("/organisation/logo-upload", owner, Map.of("contentType", "image/gif", "size", 100)).error())
                .isEqualTo("FILE_TYPE_INVALID");
        assertThat(api.post("/organisation/logo-upload", owner, Map.of("contentType", "image/png", "size", 3 * 1024 * 1024)).error())
                .isEqualTo("FILE_TOO_LARGE");

        JsonNode ticket = api.post("/organisation/logo-upload", owner, Map.of("contentType", "image/png", "size", PNG.length)).data();
        logoKey = ticket.path("key").asString();
        String orgId = api.get("/organisation", owner).data().path("id").asString();
        assertThat(logoKey).startsWith("org/" + orgId + "/branding/");
        assertThat(ticket.path("method").asString()).isEqualTo("PUT");

        // the link takes exactly the signed type and size
        assertThat(put(ticket.path("url").asString(), "image/jpeg", PNG)).isEqualTo(400);
        assertThat(put(ticket.path("url").asString(), "image/png", Arrays.copyOf(PNG, PNG.length + 5))).isEqualTo(400);
        assertThat(put(ticket.path("url").asString().replace("t=", "t=x"), "image/png", PNG)).isEqualTo(403);
        assertThat(put(ticket.path("url").asString(), "image/png", PNG)).isEqualTo(200);

        // another organisation cannot use this key
        assertThat(api.put("/organisation/logo", other, Map.of("key", logoKey)).status()).isEqualTo(404);

        Response saved = api.put("/organisation/logo", owner, Map.of("key", logoKey));
        assertThat(saved.status()).isEqualTo(200);
        String logoUrl = saved.data().path("logoUrl").asString();
        HttpResponse<byte[]> image = http.send(HttpRequest.newBuilder(URI.create(logoUrl)).build(), HttpResponse.BodyHandlers.ofByteArray());
        assertThat(image.statusCode()).isEqualTo(200);
        assertThat(image.body()).isEqualTo(PNG);
        assertThat(api.get("/organisation", owner).data().path("logoUrl").asString()).isNotBlank();

        // the upload link is still within its 10 minutes, but it can no longer touch the confirmed logo
        byte[] junk = new byte[PNG.length];
        Arrays.fill(junk, (byte) 'X');
        put(ticket.path("url").asString(), "image/png", junk);
        String again = api.get("/organisation", owner).data().path("logoUrl").asString();
        assertThat(http.send(HttpRequest.newBuilder(URI.create(again)).build(), HttpResponse.BodyHandlers.ofByteArray()).body()).isEqualTo(PNG);
        assertThat(api.get("/organisation", owner).data().path("logoKey").asString()).doesNotContain("/incoming/");
    }

    @Test
    @Order(2)
    void aFileWhoseContentIsNotTheDeclaredTypeIsRefused() throws Exception {
        JsonNode ticket = api.post("/organisation/logo-upload", owner, Map.of("contentType", "image/png", "size", 12)).data();
        assertThat(put(ticket.path("url").asString(), "image/png", "MZ-not-a-png".getBytes())).isEqualTo(200);
        assertThat(api.put("/organisation/logo", owner, Map.of("key", ticket.path("key").asString())).error()).isEqualTo("FILE_TYPE_INVALID");
        // never uploaded
        String missing = ticket.path("key").asString().replace(".png", "0.png");
        assertThat(api.put("/organisation/logo", owner, Map.of("key", missing)).error()).isEqualTo("UPLOAD_MISSING");
    }

    @Test
    @Order(3)
    void verificationDocumentsAreSubmittedForReview() throws Exception {
        JsonNode ticket = api.post("/organisation/verification/upload", owner, Map.of("contentType", "application/pdf", "size", PDF.length)).data();
        assertThat(put(ticket.path("url").asString(), "application/pdf", PDF)).isEqualTo(200);
        String key = ticket.path("key").asString();

        assertThat(api.post("/organisation/verification", owner, Map.of("documents", List.of(Map.of("key", key, "type", "PASSPORT_OF_MARS")))).error())
                .isEqualTo("DOCUMENT_TYPE_INVALID");
        assertThat(api.post("/organisation/verification", other, Map.of("documents", List.of(Map.of("key", key, "type", "TIN_CERTIFICATE")))).status())
                .isEqualTo(404);
        Response submitted = api.post("/organisation/verification", owner,
                Map.of("documents", List.of(Map.of("key", key, "type", "REGISTRATION_CERTIFICATE"))));
        assertThat(submitted.status()).isEqualTo(200);
        assertThat(submitted.data().path("status").asString()).isEqualTo("PENDING");
        assertThat(submitted.data().path("documents").get(0).path("url").asString()).isNotBlank();
        assertThat(api.get("/organisation", owner).data().path("verificationStatus").asString()).isEqualTo("PENDING");
        assertThat(api.get("/organisation/verification", other).data().path("documents")).isEmpty();
    }

    @Test
    @Order(4)
    void aRepeatedCreateWithTheSameKeyIsReplayedNotRepeated() throws Exception {
        String head = api.get("/me", owner).data().path("homeBranch").path("id").asString();
        Map<String, Object> branch = Map.of("name", "Kasoa", "type", "BRANCH", "parentId", head);
        HttpResponse<String> first = post("/branches", owner, branch, "create-kasoa-0001");
        HttpResponse<String> second = post("/branches", owner, branch, "create-kasoa-0001");
        assertThat(first.statusCode()).isEqualTo(201);
        assertThat(second.statusCode()).isEqualTo(201);
        assertThat(second.headers().firstValue("Idempotency-Replayed")).contains("true");
        assertThat(id(second)).isEqualTo(id(first));
        assertThat(api.get("/branches?q=Kasoa", owner).data().path("count").asLong()).isEqualTo(1);

        // the same key for another request, and a bad key
        assertThat(post("/branches", owner, Map.of("name", "Winneba", "type", "BRANCH", "parentId", head), "create-kasoa-0001").statusCode())
                .isEqualTo(422);
        assertThat(post("/branches", owner, branch, "x").statusCode()).isEqualTo(400);
        // keys are per person and organisation: the other organisation's request with this key runs on its own
        String otherHead = api.get("/me", other).data().path("homeBranch").path("id").asString();
        assertThat(post("/branches", other, Map.of("name", "Kasoa", "type", "BRANCH", "parentId", otherHead), "create-kasoa-0001").statusCode())
                .isEqualTo(201);
        // only create endpoints are kept: a secret-returning POST is never stored or replayed, key or not
        HttpResponse<String> setupOne = post("/me/mfa/totp/setup", owner, Map.of(), "setup-attempt-0001");
        HttpResponse<String> setupTwo = post("/me/mfa/totp/setup", owner, Map.of(), "setup-attempt-0001");
        assertThat(setupTwo.headers().firstValue("Idempotency-Replayed")).isEmpty();
        assertThat(secretOf(setupTwo)).isNotEqualTo(secretOf(setupOne));
        // without a key, two requests are two branches
        api.post("/branches", owner, Map.of("name", "Agona", "type", "BRANCH", "parentId", head));
        api.post("/branches", owner, Map.of("name", "Agona", "type", "BRANCH", "parentId", head));
        assertThat(api.get("/branches?q=Agona", owner).data().path("count").asLong()).isEqualTo(2);
    }

    private int put(String url, String type, byte[] body) throws IOException, InterruptedException {
        return http.send(HttpRequest.newBuilder(URI.create(url)).header("Content-Type", type)
                .PUT(HttpRequest.BodyPublishers.ofByteArray(body)).build(), HttpResponse.BodyHandlers.ofString()).statusCode();
    }

    private HttpResponse<String> post(String path, String token, Map<String, Object> body, String key) throws Exception {
        String json = tools.jackson.databind.json.JsonMapper.builder().build().writeValueAsString(body);
        return http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1" + path))
                .header("Content-Type", "application/json").header("Authorization", "Bearer " + token)
                .header("Idempotency-Key", key).POST(HttpRequest.BodyPublishers.ofString(json)).build(), HttpResponse.BodyHandlers.ofString());
    }

    private static String secretOf(HttpResponse<String> r) {
        return tools.jackson.databind.json.JsonMapper.builder().build().readTree(r.body()).path("data").path("secret").asString();
    }

    private static String id(HttpResponse<String> r) {
        return tools.jackson.databind.json.JsonMapper.builder().build().readTree(r.body()).path("data").path("id").asString();
    }

    private String signup(String organisation, String email) {
        Response r = api.post("/auth/signup", null, Map.of("organisationName", organisation, "regionCode", "GA", "email", email, "password", PASSWORD));
        String token = r.data().path("accessToken").asString();
        ArgumentCaptor<String> code = ArgumentCaptor.forClass(String.class);
        verify(mailer, atLeastOnce()).sendEmailVerification(eq(email), any(), code.capture(), anyString());
        return token;
    }
}
