package com.pointregister.config;

import com.pointregister.factory.CrudService;
import com.pointregister.utils.AppTime;
import com.pointregister.utils.JavaUtils;
import com.pointregister.utils.RequestContext;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Writes every request of a support session to the organisation's own audit log ({@code SUPPORT_REQUEST}, actor the
 * platform admin, with method, path and status), after the request, in a transaction of its own. Read-only support
 * transactions are {@code READ ONLY} in the database; this one write is the exception ({@link #writing()}).
 */
public class SupportAudit extends OncePerRequestFilter {
    private static final ThreadLocal<Boolean> WRITING = new ThreadLocal<>();
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final CrudService cs;
    private final TransactionTemplate tx;

    public SupportAudit(CrudService cs, PlatformTransactionManager tm) {
        this.cs = cs;
        this.tx = new TransactionTemplate(tm);
        this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /** True while the audit entry is written (the transaction manager then leaves the transaction writable). */
    static boolean writing() {
        return Boolean.TRUE.equals(WRITING.get());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        RequestContext ctx = RequestContext.find().orElse(null);
        if (ctx == null || !ctx.isSupport()) {
            chain.doFilter(request, response);
            return;
        }
        try {
            chain.doFilter(request, response);
        } finally {
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("method", request.getMethod());
            details.put("path", request.getRequestURI().substring(request.getContextPath().length()));
            if (request.getQueryString() != null) details.put("query", request.getQueryString());
            details.put("status", response.getStatus());
            details.put("grantId", ctx.support().grantId().toString());
            details.put("access", ctx.support().write() ? "WRITE" : "READ");
            WRITING.set(Boolean.TRUE);
            try {
                tx.executeWithoutResult(s -> cs.sql("""
                                INSERT INTO audit_log (id, organisation_id, occurred_at, actor_type, actor_id, action, entity_type,
                                                       entity_id, changes, ip, user_agent, request_id)
                                VALUES (:id, :org, :at, 'PLATFORM_ADMIN', :admin, 'SUPPORT_REQUEST', 'support_grant', :grant,
                                        CAST(:changes AS jsonb), :ip, :ua, :rid)""")
                        .param("id", JavaUtils.genId())
                        .param("org", ctx.organisationId())
                        .param("at", AppTime.now())
                        .param("admin", ctx.support().adminId())
                        .param("grant", ctx.support().grantId())
                        .param("changes", JSON.writeValueAsString(details))
                        .param("ip", request.getRemoteAddr())
                        .param("ua", request.getHeader("User-Agent"))
                        .param("rid", (String) request.getAttribute("requestId"))
                        .update());
            } finally {
                WRITING.remove();
            }
        }
    }
}
