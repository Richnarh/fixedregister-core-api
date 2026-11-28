package com.fixedregister.platform;

import com.fixedregister.utils.JavaUtils;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.util.Map;
import java.util.UUID;

/** The platform's own audit log ({@code platform_audit_log}): what platform staff did. */
@Component
public class PlatformAudit {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** Writes on the platform connection, in the caller's platform transaction. */
    public void write(JdbcTemplate jdbc, UUID adminId, String action, UUID organisationId, Map<String, ?> details,
                      HttpServletRequest http) {
        String ua = http == null ? null : http.getHeader("User-Agent");
        jdbc.update("""
                        INSERT INTO platform_audit_log (id, occurred_at, admin_id, action, organisation_id, details, ip, user_agent, request_id)
                        VALUES (?, now(), ?, ?, ?, CAST(? AS jsonb), ?, ?, ?)""",
                JavaUtils.genId(), adminId, action, organisationId, details == null ? null : JSON.writeValueAsString(details),
                http == null ? null : http.getRemoteAddr(), ua == null || ua.length() <= 512 ? ua : ua.substring(0, 512),
                http == null ? null : (String) http.getAttribute("requestId"));
    }
}
