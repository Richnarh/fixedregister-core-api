package com.pointregister;

import com.pointregister.identity.application.JwtService;
import com.pointregister.notification.Mailer;
import com.pointregister.support.ApiClient;
import com.pointregister.support.ApiClient.Response;
import com.pointregister.support.FakeIdentityProvider;
import com.pointregister.support.TestDatabases;
import com.pointregister.utils.JavaUtils;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockReset;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import tools.jackson.databind.JsonNode;

import javax.sql.DataSource;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.pointregister.support.FakeIdentityProvider.APPLE_CLIENT;
import static com.pointregister.support.FakeIdentityProvider.GOOGLE_CLIENT;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Carry-over item 10: Google and Apple ID tokens must carry a single-use nonce issued by this API, and a sensitive
 * action after the 10-minute window is unlocked by re-entering the password (or a 2FA code).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class NonceAndReconfirmTest {
    private static final String PASSWORD = "correct horse battery";
    private static final FakeIdentityProvider IDP = FakeIdentityProvider.get();

    @DynamicPropertySource
    static void config(DynamicPropertyRegistry registry) {
        String url = TestDatabases.create("asset_nonce");
        registry.add("spring.datasource.url", () -> url);
        registry.add("spring.datasource.username", () -> TestDatabases.APP_USER);
        registry.add("spring.datasource.password", () -> TestDatabases.APP_PASSWORD);
        registry.add("spring.flyway.user", () -> TestDatabases.OWNER_USER);
        registry.add("spring.flyway.password", () -> TestDatabases.OWNER_PASSWORD);
        registry.add("auth.refresh-cookie.secure", () -> "false");
        registry.add("auth.oauth.require-nonce", () -> "true");
        registry.add("auth.oauth.google.client-ids", () -> GOOGLE_CLIENT);
        registry.add("auth.oauth.google.jwks-uri", IDP::jwksUri);
        registry.add("auth.oauth.apple.client-ids", () -> APPLE_CLIENT);
        registry.add("auth.oauth.apple.jwks-uri", IDP::jwksUri);
    }

    @LocalServerPort
    int port;

    @MockitoBean(reset = MockReset.NONE)
    Mailer mailer;

    @Autowired
    JwtService jwt;

    @Autowired
    DataSource dataSource;

    ApiClient api;

    @BeforeAll
    void client() {
        api = new ApiClient(port);
    }

    @Test
    @Order(1)
    void googleTokensNeedAnIssuedNonceAndWorkOnce() {
        // without a nonce, or with one this API never issued: refused
        assertThat(api.post("/auth/google", null, Map.of("idToken", IDP.google("n-1", "nina@example.test"))).error())
                .isEqualTo("NONCE_INVALID");
        String made_up = JavaUtils.generateRandomToken();
        assertThat(api.post("/auth/google", null, Map.of("idToken", IDP.google("n-1", "nina@example.test", made_up), "nonce", made_up))
                .error()).isEqualTo("NONCE_INVALID");

        Response issued = api.post("/auth/oauth/nonce", null, null);
        String nonce = issued.data().path("nonce").asString();
        String binding = binding(issued);
        assertThat(issued.data().path("expiresIn").asLong()).isEqualTo(600);
        assertThat(issued.body().toString()).doesNotContain(binding);
        String token = IDP.google("n-1", "nina@example.test", nonce);
        // a nonce in the token that is not the one sent
        Response otherIssued = api.post("/auth/oauth/nonce", null, null);
        assertThat(google(Map.of("idToken", token, "nonce", otherIssued.data().path("nonce").asString()), binding(otherIssued)).error())
                .isEqualTo("NONCE_INVALID");
        // the right nonce from another client (without, or with another, binding cookie): refused
        assertThat(google(Map.of("idToken", token, "nonce", nonce), null).error()).isEqualTo("NONCE_INVALID");
        assertThat(google(Map.of("idToken", token, "nonce", nonce), binding(otherIssued)).error()).isEqualTo("NONCE_INVALID");

        // the first answer asks for the organisation's details and leaves the nonce unused, so the token comes back
        assertThat(google(Map.of("idToken", token, "nonce", nonce), binding).data().path("outcome").asString())
                .isEqualTo("SIGNUP_DETAILS_REQUIRED");
        Response signedUp = google(Map.of("idToken", token, "nonce", nonce, "organisationName", "Nina Supplies", "regionCode", "GA"), binding);
        assertThat(signedUp.data().path("outcome").asString()).isEqualTo("SIGNED_IN");

        // replaying the same token and nonce: refused
        assertThat(google(Map.of("idToken", token, "nonce", nonce), binding).error()).isEqualTo("NONCE_INVALID");
    }

    @Test
    @Order(2)
    void appleNativeAppsSendTheNonceHashed() {
        Response issued = api.post("/auth/oauth/nonce", null, null);
        String nonce = issued.data().path("nonce").asString();
        String token = IDP.apple("a-1", "andy@example.test", JavaUtils.sha256(nonce));
        Response signedUp = api.send("POST", "/auth/apple", null, Map.of("idToken", token, "nonce", nonce,
                "organisationName", "Andy Apples", "regionCode", "GA"), null, "asset_nb=" + binding(issued));
        assertThat(signedUp.data().path("outcome").asString()).isEqualTo("SIGNED_IN");
    }

    @Test
    @Order(3)
    void anOldSignInIsReconfirmedWithThePassword() {
        Response signup = api.post("/auth/signup", null, signup("Reconfirm Ltd", "rita@example.test"));
        String fresh = signup.data().path("accessToken").asString();
        String refreshCookie = signup.refreshCookie().orElseThrow();
        JsonNode session = api.get("/me", fresh).data();
        String old = oldToken(session, Duration.ofMinutes(30));

        Map<String, Object> grant = Map.of("durationHours", 2, "reason", "Help with import", "access", "READ");
        assertThat(api.post("/support-grants", old, grant).error()).isEqualTo("REAUTH_REQUIRED");

        // the access token alone cannot be extended: the live session (its refresh cookie) must come too
        assertThat(api.post("/auth/reconfirm", old, Map.of("password", PASSWORD)).error()).isEqualTo("SESSION_ENDED");
        assertThat(api.send("POST", "/auth/reconfirm", old, Map.of(), refreshCookie).error()).isEqualTo("REAUTH_METHOD_REQUIRED");
        assertThat(api.send("POST", "/auth/reconfirm", old, Map.of("code", "123456"), refreshCookie).error()).isEqualTo("MFA_NOT_ENABLED");
        assertThat(api.send("POST", "/auth/reconfirm", old, Map.of("password", "not my password"), refreshCookie).error())
                .isEqualTo("INVALID_PASSWORD");

        // the session's refresh token is made old as well, to show that re-confirming refreshes it too
        new JdbcTemplate(dataSource).update("UPDATE refresh_token SET auth_time = now() - interval '30 minutes'");
        Response confirmed = api.send("POST", "/auth/reconfirm", old, Map.of("password", PASSWORD), refreshCookie);
        assertThat(confirmed.status()).isEqualTo(200);
        String renewed = confirmed.data().path("accessToken").asString();
        assertThat(api.post("/support-grants", renewed, grant).status()).isEqualTo(201);

        // a refresh within the window keeps the new sign-in time
        String refreshed = api.refresh(refreshCookie).data().path("accessToken").asString();
        assertThat(api.post("/support-grants", refreshed, Map.of("durationHours", 1, "reason", "Second look", "access", "READ")).status())
                .isEqualTo(201);

        JsonNode audit = api.get("/audit-log?action=REAUTHENTICATED", renewed).data().path("pageResult");
        assertThat(audit.size()).isEqualTo(1);

        // after signing out, the session is gone and cannot be re-confirmed into a new one
        Response login = api.post("/auth/login", null, Map.of("email", "rita@example.test", "password", PASSWORD));
        String cookie = login.refreshCookie().orElseThrow();
        String access = login.data().path("accessToken").asString();
        api.send("POST", "/auth/logout", access, null, cookie);
        assertThat(api.send("POST", "/auth/reconfirm", access, Map.of("password", PASSWORD), cookie).error()).isEqualTo("SESSION_ENDED");
    }

    private Response google(Map<String, Object> body, String binding) {
        return api.send("POST", "/auth/google", null, body, null, binding == null ? null : "asset_nb=" + binding);
    }

    /** The binding secret from the nonce response's HttpOnly cookie. */
    private static String binding(Response issued) {
        return issued.raw().headers().allValues("Set-Cookie").stream()
                .filter(c -> c.startsWith("asset_nb="))
                .map(c -> c.substring("asset_nb=".length(), c.indexOf(';')))
                .findFirst().orElseThrow();
    }

    /** An access token for the person whose sign-in was {@code age} ago. */
    private String oldToken(JsonNode session, Duration age) {
        return jwt.issue(UUID.fromString(session.path("user").path("id").asString()),
                UUID.fromString(session.path("organisation").path("id").asString()),
                UUID.fromString(session.path("membership").path("id").asString()),
                session.path("membership").path("role").asString(), List.of("pwd"), Instant.now().minus(age));
    }

    private static Map<String, Object> signup(String organisation, String email) {
        Map<String, Object> m = new HashMap<>();
        m.put("organisationName", organisation);
        m.put("regionCode", "GA");
        m.put("email", email);
        m.put("password", PASSWORD);
        return m;
    }
}
