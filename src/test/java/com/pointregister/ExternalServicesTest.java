package com.pointregister;

import com.pointregister.support.ApiClient;
import com.pointregister.support.FakeIdentityProvider;
import com.pointregister.support.TestDatabases;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import javax.sql.DataSource;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * Carry-over item 13: "WireMock serves fake Google and Apple signing keys and tokens, the SMS gateway and email,
 * including failure cases (expired token, wrong audience, SMS gateway down)". The real senders run here (no mocks):
 * {@code sms.provider=http} and {@code MAIL_PROVIDER=resend} point at WireMock. Expired tokens and wrong audiences are
 * in {@link GoogleAppleSignInTest}, against the same WireMock key server.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ExternalServicesTest {
    private static final String PASSWORD = "correct horse battery";
    private static final Pattern CODE = Pattern.compile("\\b(\\d{6})\\b");
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final WireMockServer GATEWAY = new WireMockServer(options().bindAddress("127.0.0.1").dynamicPort());
    private static final FakeIdentityProvider IDP = FakeIdentityProvider.get();

    static {
        GATEWAY.start();
    }

    @DynamicPropertySource
    static void config(DynamicPropertyRegistry registry) {
        String url = TestDatabases.create("asset_external");
        registry.add("spring.datasource.url", () -> url);
        registry.add("spring.datasource.username", () -> TestDatabases.APP_USER);
        registry.add("spring.datasource.password", () -> TestDatabases.APP_PASSWORD);
        registry.add("spring.flyway.user", () -> TestDatabases.OWNER_USER);
        registry.add("spring.flyway.password", () -> TestDatabases.OWNER_PASSWORD);
        registry.add("auth.refresh-cookie.secure", () -> "false");
        registry.add("sms.provider", () -> "http");
        registry.add("sms.http.url", () -> GATEWAY.baseUrl() + "/sms");
        registry.add("sms.http.api-key", () -> "test-sms-key");
        registry.add("sms.http.sender-id", () -> "AssetReg");
        registry.add("pointregister.mail.provider", () -> "resend");
        registry.add("pointregister.mail.resend.api-key", () -> "test-resend-key");
        registry.add("pointregister.mail.resend.endpoint", () -> GATEWAY.baseUrl() + "/emails");
        // Google's keys are down for this whole context
        registry.add("auth.oauth.google.client-ids", () -> FakeIdentityProvider.GOOGLE_CLIENT);
        registry.add("auth.oauth.google.jwks-uri", IDP::unavailableJwksUri);
    }

    @LocalServerPort
    int port;

    @Autowired
    DataSource dataSource;

    ApiClient api;
    JdbcTemplate jdbc;

    @BeforeAll
    void setUp() {
        api = new ApiClient(port);
        jdbc = new JdbcTemplate(dataSource);
        GATEWAY.resetAll();
        GATEWAY.stubFor(post("/emails").willReturn(okJson("{\"id\":\"re_test_1\"}")));
        GATEWAY.stubFor(post("/sms").willReturn(okJson("{\"status\":\"queued\"}")));
    }

    @AfterAll
    void stop() {
        GATEWAY.stop();
    }

    @Test
    @Order(1)
    void signUpEmailGoesThroughTheEmailApi() {
        String token = api.post("/auth/signup", null, signup("Mail Works", "mail@external.test")).data().path("accessToken").asString();

        LoggedRequest mail = awaitOne(postRequestedFor(urlEqualTo("/emails")).withRequestBody(containing("mail@external.test")));
        assertThat(mail.getHeader("Authorization")).isEqualTo("Bearer test-resend-key");
        JsonNode body = JSON.readTree(mail.getBodyAsString());
        assertThat(body.path("to").get(0).asString()).isEqualTo("mail@external.test");
        assertThat(body.path("subject").asString()).isEqualTo("Verify your email address");

        // the code that reached the provider verifies the address
        assertThat(api.post("/auth/email/verify", token, Map.of("code", code(body.path("text").asString()))).status()).isEqualTo(200);
        assertThat(api.get("/me", token).data().path("user").path("emailVerified").asBoolean()).isTrue();
    }

    @Test
    @Order(2)
    void anEmailProviderOutageDoesNotFailTheRequest() {
        GATEWAY.stubFor(post("/emails").withRequestBody(containing("down@external.test")).atPriority(1)
                .willReturn(serviceUnavailable()));
        ApiClient.Response signedUp = api.post("/auth/signup", null, signup("Mail Down", "down@external.test"));
        // the account is saved and signed in; the email can be sent again (resend) once the provider is back
        assertThat(signedUp.status()).isEqualTo(201);
        assertThat(signedUp.data().path("accessToken").asString()).isNotBlank();
        awaitOne(postRequestedFor(urlEqualTo("/emails")).withRequestBody(containing("down@external.test")));
    }

    @Test
    @Order(3)
    void phoneCodesGoThroughTheSmsGateway() {
        String token = signedUp("sms@external.test");
        assertThat(api.post("/me/phone", token, Map.of("phone", "024 765 4321")).status()).isEqualTo(200);

        LoggedRequest sms = awaitOne(postRequestedFor(urlEqualTo("/sms")).withRequestBody(containing("+233247654321")));
        assertThat(sms.getHeader("Authorization")).isEqualTo("Bearer test-sms-key");
        JsonNode body = JSON.readTree(sms.getBodyAsString());
        assertThat(body.path("to").asString()).isEqualTo("+233247654321");
        assertThat(body.path("from").asString()).isEqualTo("AssetReg");

        JsonNode verified = api.post("/me/phone/verify", token, Map.of("code", code(body.path("text").asString()))).data();
        assertThat(verified).isNotNull();
        assertThat(api.get("/me", token).data().path("user").path("phoneVerified").asBoolean()).isTrue();
    }

    @Test
    @Order(4)
    void whenTheSmsGatewayIsDownThePersonCanAskAgain() {
        String token = signedUp("smsdown@external.test");
        GATEWAY.stubFor(post("/sms").withRequestBody(containing("+233207654321")).atPriority(1)
                .willReturn(serviceUnavailable()));

        // the code is saved and the request answers as usual; the gateway failure is logged after commit
        assertThat(api.post("/me/phone", token, Map.of("phone", "020 765 4321")).status()).isEqualTo(200);
        awaitOne(postRequestedFor(urlEqualTo("/sms")).withRequestBody(containing("+233207654321")));

        // the gateway comes back; after the one-minute wait the person asks again and the new code works
        GATEWAY.resetMappings();
        GATEWAY.stubFor(post("/sms").willReturn(okJson("{\"status\":\"queued\"}")));
        GATEWAY.resetRequests();
        jdbc.update("UPDATE phone_otp SET created_at = created_at - interval '2 minutes' WHERE phone_e164 = '+233207654321'");
        assertThat(api.post("/me/phone", token, Map.of("phone", "020 765 4321")).status()).isEqualTo(200);
        LoggedRequest sms = awaitOne(postRequestedFor(urlEqualTo("/sms")).withRequestBody(containing("+233207654321")));
        String code = code(JSON.readTree(sms.getBodyAsString()).path("text").asString());
        assertThat(api.post("/me/phone/verify", token, Map.of("code", code)).status()).isEqualTo(200);
    }

    @Test
    @Order(5)
    void whenGooglesKeysAreUnreachableSignInSaysSoInsteadOfBlamingTheToken() {
        ApiClient.Response r = api.post("/auth/google", null, Map.of("idToken", IDP.google("g-down", "g@external.test")));
        assertThat(r.status()).isEqualTo(503);
        assertThat(r.error()).isEqualTo("PROVIDER_UNAVAILABLE");
    }

    // ---- helpers

    /** Waits for the one request the asynchronous sender makes after commit. */
    private static LoggedRequest awaitOne(com.github.tomakehurst.wiremock.matching.RequestPatternBuilder pattern) {
        await().atMost(Duration.ofSeconds(10)).until(() -> !GATEWAY.findAll(pattern).isEmpty());
        List<LoggedRequest> found = GATEWAY.findAll(pattern);
        assertThat(found).hasSize(1);
        return found.getFirst();
    }

    private String signedUp(String email) {
        return api.post("/auth/signup", null, signup("Org " + email, email)).data().path("accessToken").asString();
    }

    private static String code(String text) {
        Matcher m = CODE.matcher(text);
        assertThat(m.find()).as("a code in: %s", text).isTrue();
        return m.group(1);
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
