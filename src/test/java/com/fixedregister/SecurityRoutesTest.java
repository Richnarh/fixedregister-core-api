package com.fixedregister;

import com.fixedregister.config.JwtAuthenticationFilter;
import com.fixedregister.notification.Mailer;
import com.fixedregister.support.ApiClient;
import com.fixedregister.support.ApiClient.Response;
import com.fixedregister.support.TestDatabases;
import org.junit.jupiter.api.*;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockReset;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;

/**
 * Every endpoint that is not on the public list answers 401 without a token, and with an invalid one; plus the
 * password reset flow and the real sign-in, sign-up and reset rate limits.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class SecurityRoutesTest {
    private static final String PASSWORD = "correct horse battery";

    @DynamicPropertySource
    static void config(DynamicPropertyRegistry registry) {
        String url = TestDatabases.create("asset_security_routes");
        registry.add("spring.datasource.url", () -> url);
        registry.add("spring.datasource.username", () -> TestDatabases.APP_USER);
        registry.add("spring.datasource.password", () -> TestDatabases.APP_PASSWORD);
        registry.add("spring.flyway.user", () -> "postgres");
        registry.add("spring.flyway.password", () -> "postgres");
        registry.add("auth.refresh-cookie.secure", () -> "false");
        // the real limits
        registry.add("auth.rate-limits.signin-per-minute", () -> "5");
        registry.add("auth.rate-limits.signup-per-hour", () -> "3");
        registry.add("auth.rate-limits.password-reset-per-hour", () -> "10");
    }

    @LocalServerPort
    int port;

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    RequestMappingHandlerMapping mappings;

    @Autowired
    JwtAuthenticationFilter jwtFilter;

    @MockitoBean(reset = MockReset.NONE)
    Mailer mailer;

    ApiClient api;

    @BeforeAll
    void client() {
        api = new ApiClient(port);
    }

    @Test
    @Order(1)
    void everyNonPublicRouteNeedsAToken() {
        List<String> checked = new ArrayList<>();
        mappings.getHandlerMethods().forEach((info, method) -> {
            if (info.getPathPatternsCondition() == null) return;
            Set<RequestMethod> verbs = info.getMethodsCondition().getMethods();
            for (String pattern : info.getPathPatternsCondition().getPatternValues()) {
                if (pattern.startsWith("/error") || pattern.startsWith("/v3/api-docs") || pattern.startsWith("/swagger-ui")) continue;
                String path = pattern.replaceAll("\\{[^}]+}", UUID.randomUUID().toString());
                for (RequestMethod verb : verbs.isEmpty() ? Set.of(RequestMethod.GET) : verbs) {
                    if (jwtFilter.isPublic(verb.name(), path)) continue;
                    Response none = api.send(verb.name(), path, null, verb == RequestMethod.GET ? null : Map.of(), null);
                    assertThat(none.status()).as(verb + " " + path + " without a token").isEqualTo(401);
                    Response bad = api.send(verb.name(), path, "not.a.token", verb == RequestMethod.GET ? null : Map.of(), null);
                    assertThat(bad.status()).as(verb + " " + path + " with a bad token").isEqualTo(401);
                    checked.add(verb + " " + path);
                }
            }
        });
        assertThat(checked).hasSizeGreaterThan(30);
    }

    @Test
    @Order(2)
    void forgottenPasswordsAreReset() {
        Response signup = api.post("/auth/signup", null, Map.of("organisationName", "Reset Co", "regionCode", "GA",
                "email", "reset@example.test", "password", PASSWORD));
        String refresh = signup.refreshCookie().orElseThrow();
        String access = signup.data().path("accessToken").asString();

        // the same answer for an email without an account
        assertThat(api.post("/auth/password/forgot", null, Map.of("email", "nobody@example.test")).status()).isEqualTo(200);
        assertThat(api.post("/auth/password/forgot", null, Map.of("email", "reset@example.test")).status()).isEqualTo(200);
        ArgumentCaptor<String> code = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> link = ArgumentCaptor.forClass(String.class);
        verify(mailer, atLeastOnce()).sendPasswordReset(eq("reset@example.test"), any(), code.capture(), link.capture());

        assertThat(api.post("/auth/password/reset", null, Map.of("email", "reset@example.test", "code", "000000",
                "password", "a new long passphrase")).error()).isEqualTo("CODE_INVALID");
        assertThat(api.post("/auth/password/reset", null, Map.of("email", "reset@example.test", "code", code.getValue(),
                "password", "Password2026!")).error()).isEqualTo("PASSWORD_TOO_COMMON");
        assertThat(api.post("/auth/password/reset", null, Map.of("email", "reset@example.test", "code", code.getValue(),
                "password", "a new long passphrase")).status()).isEqualTo(200);

        // every session ended, access tokens included; the old password no longer works, the new one does; the link is used up
        assertThat(api.refresh(refresh).status()).isEqualTo(401);
        Response ended = api.get("/me", access);
        assertThat(ended.status()).isEqualTo(401);
        assertThat(ended.error()).isEqualTo("SESSION_ENDED");
        assertThat(api.post("/auth/login", null, Map.of("email", "reset@example.test", "password", PASSWORD)).status()).isEqualTo(401);
        Response fresh = api.post("/auth/login", null, Map.of("email", "reset@example.test", "password", "a new long passphrase"));
        assertThat(fresh.status()).isEqualTo(200);
        assertThat(api.get("/me", fresh.data().path("accessToken").asString()).status()).isEqualTo(200);
        assertThat(api.post("/auth/password/reset", null, Map.of("token", link.getValue(), "password", "yet another passphrase")).error())
                .isEqualTo("CODE_INVALID");
    }

    @Test
    @Order(2)
    void anUnknownRefreshCookieIs401Not500() {
        // reported by the owner UI: a stale cookie after an API restart answered 500
        for (int i = 0; i < 2; i++) {
            Response stale = api.refresh("0000000000000000000000000000000000000000000000000000000000000000");
            assertThat(stale.status()).isEqualTo(401);
            assertThat(stale.error()).isEqualTo("REFRESH_INVALID");
        }
        assertThat(api.send("POST", "/auth/refresh", null, null, null).error()).isEqualTo("REFRESH_MISSING");
    }

    @Test
    @Order(3)
    void signInIsLimitedPerAddressAndEmail() {
        for (int i = 0; i < 5; i++) {
            api.post("/auth/login", null, Map.of("email", "limit@example.test", "password", "wrong password!"));
        }
        Response limited = api.post("/auth/login", null, Map.of("email", "limit@example.test", "password", "wrong password!"));
        assertThat(limited.status()).isEqualTo(429);
        assertThat(limited.raw().headers().firstValue("Retry-After")).isPresent();
        // another email from the same address is not affected
        assertThat(api.post("/auth/login", null, Map.of("email", "other@example.test", "password", "wrong password!")).status())
                .isEqualTo(401);
    }

    @Test
    @Order(4)
    void signUpIsLimitedPerAddress() {
        // order 2 used one of the three sign-ups this hour
        for (int i = 0; i < 2; i++) {
            assertThat(api.post("/auth/signup", null, Map.of("organisationName", "Org " + i, "regionCode", "GA",
                    "email", "many" + i + "@example.test", "password", PASSWORD)).status()).isEqualTo(201);
        }
        Response limited = api.post("/auth/signup", null, Map.of("organisationName", "One too many", "regionCode", "GA",
                "email", "many9@example.test", "password", PASSWORD));
        assertThat(limited.status()).isEqualTo(429);
    }
}
