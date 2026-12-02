package com.pointregister;

import com.pointregister.notification.Mailer;
import com.pointregister.support.ApiClient;
import com.pointregister.support.ApiClient.Response;
import com.pointregister.support.FakeIdentityProvider;
import com.pointregister.support.TestDatabases;
import org.junit.jupiter.api.*;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockReset;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.pointregister.support.FakeIdentityProvider.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;

/** Google and Apple sign-in, sign-up, account linking and invitation acceptance, against a fake key server. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class GoogleAppleSignInTest {
    private static final String PASSWORD = "correct horse battery";
    private static final FakeIdentityProvider IDP = FakeIdentityProvider.get();

    @DynamicPropertySource
    static void config(DynamicPropertyRegistry registry) {
        String url = TestDatabases.create("asset_oauth");
        registry.add("spring.datasource.url", () -> url);
        registry.add("spring.datasource.username", () -> TestDatabases.APP_USER);
        registry.add("spring.datasource.password", () -> TestDatabases.APP_PASSWORD);
        registry.add("spring.flyway.user", () -> TestDatabases.OWNER_USER);
        registry.add("spring.flyway.password", () -> TestDatabases.OWNER_PASSWORD);
        registry.add("auth.refresh-cookie.secure", () -> "false");
        registry.add("auth.oauth.google.client-ids", () -> GOOGLE_CLIENT + ",another-client");
        registry.add("auth.oauth.google.jwks-uri", IDP::jwksUri);
        registry.add("auth.oauth.apple.client-ids", () -> APPLE_CLIENT);
        registry.add("auth.oauth.apple.jwks-uri", IDP::jwksUri);
    }

    @LocalServerPort
    int port;

    @MockitoBean(reset = MockReset.NONE)
    Mailer mailer;

    ApiClient api;
    String googleOwner;

    @BeforeAll
    void client() {
        api = new ApiClient(port);
    }

    @Test
    @Order(1)
    void aNewPersonIsAskedForOrganisationDetailsThenSignedUp() {
        Response first = api.post("/auth/google", null, Map.of("idToken", IDP.google("g-1", "Gina@Example.test")));
        assertThat(first.status()).isEqualTo(200);
        assertThat(first.data().path("outcome").asString()).isEqualTo("SIGNUP_DETAILS_REQUIRED");
        assertThat(first.data().path("email").asString()).isEqualTo("gina@example.test");
        assertThat(first.data().path("suggestedName").asString()).isEqualTo("Gina Google");
        assertThat(first.refreshCookie()).isEmpty();

        Response signedUp = api.post("/auth/google", null, Map.of("idToken", IDP.google("g-1", "gina@example.test"),
                "organisationName", "Gina Logistics", "regionCode", "AS"));
        assertThat(signedUp.data().path("outcome").asString()).isEqualTo("SIGNED_IN");
        assertThat(signedUp.refreshCookie()).isPresent();
        assertThat(signedUp.data().has("refreshToken")).isFalse();
        var session = signedUp.data().path("auth").path("session");
        assertThat(session.path("membership").path("role").asString()).isEqualTo("OWNER");
        assertThat(session.path("user").path("emailVerified").asBoolean()).isTrue();
        assertThat(session.path("user").path("fullName").asString()).isEqualTo("Gina Google");
        googleOwner = signedUp.data().path("auth").path("accessToken").asString();

        Response again = api.post("/auth/google", null, Map.of("idToken", IDP.google("g-1", "gina@example.test")));
        assertThat(again.data().path("outcome").asString()).isEqualTo("SIGNED_IN");
        assertThat(again.data().path("auth").path("session").path("organisation").path("name").asString()).isEqualTo("Gina Logistics");
    }

    @Test
    @Order(2)
    void badTokensAreRefused() {
        assertThat(api.post("/auth/google", null, Map.of("idToken", "not-a-jwt")).error()).isEqualTo("ID_TOKEN_INVALID");
        assertThat(api.post("/auth/google", null, Map.of("idToken",
                IDP.token(GOOGLE_ISSUER, "someone-elses-client", "g-2", Map.of("email", "x@example.test", "email_verified", true), 600)))
                .error()).isEqualTo("ID_TOKEN_INVALID");
        assertThat(api.post("/auth/google", null, Map.of("idToken",
                IDP.token("https://evil.example", GOOGLE_CLIENT, "g-2", Map.of("email", "x@example.test", "email_verified", true), 600)))
                .error()).isEqualTo("ID_TOKEN_INVALID");
        assertThat(api.post("/auth/google", null, Map.of("idToken",
                IDP.token(GOOGLE_ISSUER, GOOGLE_CLIENT, "g-2", Map.of("email", "x@example.test", "email_verified", true), -600)))
                .error()).isEqualTo("ID_TOKEN_INVALID");
        assertThat(api.post("/auth/google", null, Map.of("idToken",
                IDP.token(GOOGLE_ISSUER, GOOGLE_CLIENT, "g-2", Map.of("email", "x@example.test", "email_verified", false), 600)))
                .error()).isEqualTo("EMAIL_NOT_VERIFIED");
        // a key the provider never published: invalid, not "Google is down", also when the key refresh is rate-limited
        for (int i = 0; i < 2; i++) {
            assertThat(api.post("/auth/google", null, Map.of("idToken", IDP.googleWithUnknownKey("g-2", "x@example.test"))).error())
                    .isEqualTo("ID_TOKEN_INVALID");
        }
        // a Google token is not an Apple token
        assertThat(api.post("/auth/apple", null, Map.of("idToken", IDP.google("g-2", "x@example.test"))).error())
                .isEqualTo("ID_TOKEN_INVALID");
    }

    @Test
    @Order(3)
    void anExistingAccountIsLinkedOnlyAfterConfirmation() {
        api.post("/auth/signup", null, Map.of("organisationName", "Pat Supplies", "regionCode", "GA",
                "email", "pat@example.test", "password", PASSWORD));

        Response link = api.post("/auth/apple", null, Map.of("idToken", IDP.apple("a-1", "pat@example.test")));
        assertThat(link.data().path("outcome").asString()).isEqualTo("LINK_REQUIRED");
        assertThat(link.data().path("methods").valueStream().map(m -> m.asString()).toList()).containsExactly("password", "email_code");
        assertThat(link.refreshCookie()).isEmpty();
        String linkToken = link.data().path("linkToken").asString();

        // a link token is not an access token
        assertThat(api.get("/me", linkToken).status()).isEqualTo(401);
        assertThat(api.post("/auth/link/confirm", null, Map.of("linkToken", linkToken, "password", "wrong password!")).error())
                .isEqualTo("INVALID_CREDENTIALS");
        assertThat(api.post("/auth/link/confirm", null, Map.of("linkToken", linkToken, "code", "000000")).error())
                .isEqualTo("CODE_INVALID");

        ArgumentCaptor<String> code = ArgumentCaptor.forClass(String.class);
        verify(mailer, atLeastOnce()).sendLinkCode(eq("pat@example.test"), any(), eq("Apple"), code.capture());
        Response linked = api.post("/auth/link/confirm", null, Map.of("linkToken", linkToken, "code", code.getValue()));
        assertThat(linked.data().path("outcome").asString()).isEqualTo("SIGNED_IN");
        assertThat(linked.data().path("auth").path("session").path("organisation").path("name").asString()).isEqualTo("Pat Supplies");

        Response direct = api.post("/auth/apple", null, Map.of("idToken", IDP.apple("a-1", "pat@example.test")));
        assertThat(direct.data().path("outcome").asString()).isEqualTo("SIGNED_IN");
        // the same password still works
        assertThat(api.post("/auth/login", null, Map.of("email", "pat@example.test", "password", PASSWORD)).status()).isEqualTo(200);
    }

    @Test
    @Order(4)
    void appleRelayAddressesSignUp() {
        Map<String, Object> body = new HashMap<>();
        body.put("idToken", IDP.apple("a-2", "xyz123@privaterelay.appleid.com"));
        body.put("organisationName", "Quiet Co");
        body.put("regionCode", "WP");
        body.put("fullName", "Ann Apple");
        Response r = api.post("/auth/apple", null, body);
        assertThat(r.data().path("outcome").asString()).isEqualTo("SIGNED_IN");
        assertThat(r.data().path("auth").path("session").path("user").path("fullName").asString()).isEqualTo("Ann Apple");
    }

    @Test
    @Order(5)
    void anInvitationCanBeAcceptedWithGoogle() {
        String head = api.get("/me", googleOwner).data().path("homeBranch").path("id").asString();
        Map<String, Object> invite = new HashMap<>();
        invite.put("email", "newbie@example.test");
        invite.put("roleCode", "VIEWER");
        invite.put("homeBranchId", head);
        assertThat(api.post("/invitations", googleOwner, invite).status()).isEqualTo(201);
        ArgumentCaptor<String> token = ArgumentCaptor.forClass(String.class);
        verify(mailer, atLeastOnce()).sendInvitation(eq("newbie@example.test"), anyString(), anyString(), anyString(), token.capture());

        Response mismatch = api.post("/invitations/accept", null, Map.of("token", token.getValue(), "provider", "GOOGLE",
                "idToken", IDP.google("g-9", "someone.else@example.test")));
        assertThat(mismatch.error()).isEqualTo("EMAIL_MISMATCH");

        Response accepted = api.post("/invitations/accept", null, Map.of("token", token.getValue(), "provider", "GOOGLE",
                "idToken", IDP.google("g-9", "newbie@example.test")));
        assertThat(accepted.status()).isEqualTo(200);
        assertThat(accepted.data().path("session").path("membership").path("role").asString()).isEqualTo("VIEWER");

        // from now on Google signs this person straight in
        Response later = api.post("/auth/google", null, Map.of("idToken", IDP.google("g-9", "newbie@example.test")));
        assertThat(later.data().path("outcome").asString()).isEqualTo("SIGNED_IN");
        assertThat(api.get("/me/organisations", later.data().path("auth").path("accessToken").asString()).data())
                .hasSize(1);
        assertThat(List.of(later.data().path("auth").path("session").path("organisation").path("name").asString()))
                .containsExactly("Gina Logistics");
    }
}
