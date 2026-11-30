package com.pointregister.config.logging;

import com.pointregister.utils.RequestContext;
import org.slf4j.MDC;

/**
 * The MDC keys every log line carries (spec: JSON logs with {@code requestId}, {@code orgId} and {@code userId}).
 * {@code requestId} is set by {@link com.pointregister.config.RequestIdFilter}; the organisation and the person come
 * only from the verified access token ({@link com.pointregister.config.JwtAuthenticationFilter}) and are cleared by
 * {@link RequestLogFilter} when the request ends, so a pooled thread never carries them into the next request.
 */
public final class LogContext {
    public static final String REQUEST_ID = "requestId";
    public static final String ORG_ID = "orgId";
    public static final String USER_ID = "userId";

    private LogContext() {
    }

    /** For a support session {@code userId} is the platform admin's id, as in the access token. */
    public static void bind(RequestContext ctx) {
        if (ctx.organisationId() != null) MDC.put(ORG_ID, ctx.organisationId().toString());
        if (ctx.userId() != null) MDC.put(USER_ID, ctx.userId().toString());
    }

    public static void clearCaller() {
        MDC.remove(ORG_ID);
        MDC.remove(USER_ID);
    }
}
