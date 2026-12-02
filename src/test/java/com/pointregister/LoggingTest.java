package com.pointregister;

import com.pointregister.support.ApiClient;
import com.pointregister.support.ApiClient.Response;
import com.pointregister.support.TestDatabases;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * Spec: logs carry requestId, orgId and userId, and never passwords, tokens, codes or personal data.
 */
// logging levels are read before @DynamicPropertySource values exist, so the level is set here
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "logging.level.com.pointregister.http=INFO",
        // the local profile logs emailed codes for development; this test checks the lines the servers write
        "notification.log-codes=false"})
@ExtendWith(OutputCaptureExtension.class)
class LoggingTest {

    @DynamicPropertySource
    static void config(DynamicPropertyRegistry registry) {
        String url = TestDatabases.create("asset_logging");
        registry.add("spring.datasource.url", () -> url);
        registry.add("spring.datasource.username", () -> TestDatabases.APP_USER);
        registry.add("spring.datasource.password", () -> TestDatabases.APP_PASSWORD);
        registry.add("spring.flyway.user", () -> TestDatabases.OWNER_USER);
        registry.add("spring.flyway.password", () -> TestDatabases.OWNER_PASSWORD);
        registry.add("auth.refresh-cookie.secure", () -> "false");
    }

    @LocalServerPort
    int port;

    @Test
    void accessLinesCarryRequestOrganisationAndUserButNoSecrets(CapturedOutput output) {
        ApiClient api = new ApiClient(port);
        Map<String, Object> signup = new HashMap<>();
        signup.put("organisationName", "Logging Ltd");
        signup.put("regionCode", "GA");
        signup.put("email", "log-owner@example.test");
        signup.put("password", "correct horse battery");
        signup.put("fullName", "Log Owner");
        Response r = api.post("/auth/signup", null, signup);
        assertThat(r.status()).isEqualTo(201);
        String token = r.data().path("accessToken").asString();
        String orgId = r.data().path("session").path("organisation").path("id").asString();
        String userId = r.data().path("session").path("user").path("id").asString();

        Response me = api.get("/me?secret=do-not-log", token);
        assertThat(me.status()).isEqualTo(200);
        String requestId = me.raw().headers().firstValue("X-Request-Id").orElseThrow();

        // the line is written once the filter chain returns, which can be just after the client has the response
        await().atMost(Duration.ofSeconds(5)).until(() -> output.getOut().contains("GET /me -> 200"));
        String line = output.getOut().lines().filter(l -> l.contains("GET /me -> 200")).findFirst().orElseThrow();
        assertThat(line).contains("[" + requestId + "|" + orgId + "|" + userId + "]");
        assertThat(output.getOut()).doesNotContain("do-not-log", "correct horse battery", token, "log-owner@example.test");

        // the caller does not stay on the (pooled) request thread: anonymous requests afterwards carry no ids
        for (int i = 0; i < 20; i++) assertThat(api.get("/reference/regions", null).status()).isEqualTo(200);
        await().atMost(Duration.ofSeconds(5))
                .until(() -> output.getOut().lines().filter(l -> l.contains("GET /reference/regions -> 200")).count() == 20);
        assertThat(output.getOut().lines().filter(l -> l.contains("GET /reference/regions -> 200")))
                .allSatisfy(l -> assertThat(l).doesNotContain(orgId, userId).containsPattern("\\[[A-Za-z0-9-]+\\|\\|\\]"));
    }
}
