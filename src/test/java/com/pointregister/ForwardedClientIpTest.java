package com.pointregister;

import com.pointregister.support.ApiClient;
import com.pointregister.support.TestDatabases;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Behind Nginx every request comes from 127.0.0.1; the client's address is in X-Forwarded-For (deploy/nginx sets it
 * to $remote_addr). Rate limits, audit entries and sessions must use that address, or one client's sign-ups would
 * use up everyone's limit and the audit log would show only the proxy.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "auth.rate-limits.signup-per-hour=2")
class ForwardedClientIpTest {
    private static String url;

    @DynamicPropertySource
    static void config(DynamicPropertyRegistry registry) {
        url = TestDatabases.create("asset_forwarded_ip");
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
    void theForwardedAddressIsTheClientForLimitsAuditAndSessions() throws SQLException {
        ApiClient first = new ApiClient(port).withHeader("X-Forwarded-For", "203.0.113.10");
        ApiClient second = new ApiClient(port).withHeader("X-Forwarded-For", "203.0.113.11");

        assertThat(first.post("/auth/signup", null, signup(1)).status()).isEqualTo(201);
        assertThat(first.post("/auth/signup", null, signup(2)).status()).isEqualTo(201);
        // the limit (2 an hour here) counts the forwarded address, not the proxy's
        assertThat(first.post("/auth/signup", null, signup(3)).status()).isEqualTo(429);
        assertThat(second.post("/auth/signup", null, signup(4)).status()).isEqualTo(201);

        try (Connection c = TestDatabases.connectAsOwner(url)) {
            assertThat(count(c, "SELECT count(*) FROM audit_log WHERE ip = ?", "203.0.113.11")).isPositive();
            assertThat(count(c, "SELECT count(*) FROM refresh_token WHERE ip = ?", "203.0.113.11")).isEqualTo(1);
            assertThat(count(c, "SELECT count(*) FROM audit_log WHERE ip IN ('127.0.0.1', '0:0:0:0:0:0:0:1')", null)).isZero();
        }
    }

    private static Map<String, Object> signup(int n) {
        Map<String, Object> body = new HashMap<>();
        body.put("organisationName", "Forwarded " + n + " Ltd");
        body.put("regionCode", "GA");
        body.put("email", "forwarded-" + n + "@example.test");
        body.put("password", "correct horse battery");
        body.put("fullName", "Forwarded Owner");
        return body;
    }

    private static int count(Connection c, String sql, String param) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            if (param != null) ps.setString(1, param);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }
}
