package com.pointregister.config.logging;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * One access line per request: method, path, status and duration, with the MDC of the request (requestId, and orgId
 * and userId once the token is checked). Runs just inside {@link com.pointregister.config.RequestIdFilter}.
 * <p>
 * The query string is never logged: signed file links, invitation previews and similar carry secrets there. Health
 * checks are skipped. Logger {@code com.pointregister.http}: set it to WARN to keep only failures (5xx).
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
public class RequestLogFilter extends OncePerRequestFilter {
    private static final Logger log = LoggerFactory.getLogger("com.pointregister.http");
    private static final int MAX_PATH = 200;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        long start = System.nanoTime();
        boolean failed = false;
        try {
            chain.doFilter(request, response);
        } catch (IOException | ServletException | RuntimeException e) {
            failed = true;
            throw e;
        } finally {
            try {
                write(request, response, failed, (System.nanoTime() - start) / 1_000_000);
            } finally {
                LogContext.clearCaller();
            }
        }
    }

    private void write(HttpServletRequest request, HttpServletResponse response, boolean failed, long millis) {
        String path = path(request);
        if (path.startsWith("/actuator/health")) return;
        int status = failed && response.getStatus() < 400 ? 500 : response.getStatus();
        if (status >= 500) {
            log.warn("{} {} -> {} ({} ms)", request.getMethod(), path, status, millis);
        } else if (log.isInfoEnabled()) {
            log.info("{} {} -> {} ({} ms)", request.getMethod(), path, status, millis);
        }
    }

    /** The path after the context path, without the query; control characters shown as '?', capped. */
    static String path(HttpServletRequest request) {
        String uri = request.getRequestURI();
        String context = request.getContextPath();
        String path = context != null && !context.isEmpty() && uri.startsWith(context) ? uri.substring(context.length()) : uri;
        String clean = path.replaceAll("\\p{Cntrl}", "?");
        return clean.length() > MAX_PATH ? clean.substring(0, MAX_PATH) + "…" : clean;
    }
}
