package com.pointregister.config;

import com.pointregister.access.application.MembershipGuard;
import com.pointregister.access.application.PermissionCatalog;
import com.pointregister.config.logging.LogContext;
import com.pointregister.identity.application.JwtService;
import com.pointregister.utils.ApiResponse;
import com.pointregister.utils.RequestContext;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Authenticates requests from the access token. The organisation, membership and role come only from the token,
 * never from the URL or the body. The security principal is the user id; the {@link RequestContext} travels in the
 * authentication details, with a {@code ROLE_*} authority and one authority per permission.
 * <p>
 * After the token checks out, {@link MembershipGuard} confirms the membership is still active, its role unchanged
 * and the organisation not suspended.
 */
@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {
    private final JwtService jwtService;
    private final RouteConfig routeConfig;
    private final MembershipGuard membershipGuard;
    private final PermissionCatalog permissions;
    private final JsonMapper json = JsonMapper.builder().findAndAddModules().build();

    private final AntPathMatcher pathMatcher = new AntPathMatcher();

    /**
     * What a support session never reaches: anything about a person (it has none), sign-in, support grants
     * themselves, invitations (they need an inviting member), and ownership and security settings.
     */
    static boolean supportBlocked(String method, String path) {
        return path.equals("/me") || path.startsWith("/me/") || path.startsWith("/auth/") || path.startsWith("/support-grants")
                || path.startsWith("/invitations") || path.startsWith("/organisation/transfer-ownership")
                || path.startsWith("/organisation/security-policy") || path.startsWith("/platform")
                || path.equals("/setup") || path.startsWith("/setup/");
    }

    /** All an enrol-only token may do: see and set up two-factor authentication. */
    static final java.util.Set<String> ENROL_ONLY_ROUTES = java.util.Set.of(
            "GET /me/mfa", "POST /me/mfa/totp/setup", "POST /me/mfa/totp/confirm");

    public JwtAuthenticationFilter(JwtService jwtService, RouteConfig routeConfig, MembershipGuard membershipGuard,
                                   PermissionCatalog permissions) {
        this.jwtService = jwtService;
        this.routeConfig = routeConfig;
        this.membershipGuard = membershipGuard;
        this.permissions = permissions;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            filterChain.doFilter(request, response);
            return;
        }

        // the decoded path within the application: the public list and the support and enrol-only checks all see the
        // same path (so %6De cannot pass for /me). Dot segments, semicolons and encoded slashes never get here: the
        // security firewall refuses them with 400 (SecurityRoutesTest)
        String routed = new org.springframework.web.util.UrlPathHelper().getPathWithinApplication(request);
        String token = extractToken(request);

        if (isPublic(request.getMethod(), routed)) {
            // Public routes always run in the system context, even when a token is sent: sign-up, sign-in and
            // refresh bind the organisation they act on themselves.
            filterChain.doFilter(request, response);
            return;
        }

        if (token == null) {
            write(response, HttpStatus.UNAUTHORIZED, "Sign in to continue.", "UNAUTHENTICATED");
            return;
        }

        RequestContext ctx;
        try {
            ctx = toContext(jwtService.parse(token));
        } catch (Exception e) {
            write(response, HttpStatus.UNAUTHORIZED, "Invalid or expired token", "TOKEN_INVALID");
            return;
        }

        if (ctx.isSupport() && supportBlocked(request.getMethod(), routed)) {
            write(response, HttpStatus.FORBIDDEN, "Not available in a support session.", "NOT_IN_SUPPORT_SESSION");
            return;
        }
        if (ctx.enrolOnly() && !ENROL_ONLY_ROUTES.contains(request.getMethod().toUpperCase() + " " + routed)) {
            write(response, HttpStatus.FORBIDDEN, "Set up two-factor authentication to continue.", MembershipGuard.MFA_ENROLMENT_REQUIRED);
            return;
        }
        authenticate(ctx);
        // every later log line of this request carries orgId and userId (cleared by RequestLogFilter)
        LogContext.bind(ctx);
        String denial = membershipGuard.denialFor(ctx);
        if (denial != null) {
            SecurityContextHolder.clearContext();
            // PERMISSIONS_CHANGED: the web app refreshes silently and retries; MFA_ENROLMENT_REQUIRED: it signs in
            // again and gets an enrol-only token; the others sign the person out
            HttpStatus status = MembershipGuard.PERMISSIONS_CHANGED.equals(denial) || MembershipGuard.MFA_REQUIRED.equals(denial)
                    || MembershipGuard.SESSION_ENDED.equals(denial)
                    || MembershipGuard.MFA_ENROLMENT_REQUIRED.equals(denial) ? HttpStatus.UNAUTHORIZED : HttpStatus.FORBIDDEN;
            write(response, status, switch (denial) {
                case MembershipGuard.ORGANISATION_SUSPENDED -> "This organisation is suspended.";
                case MembershipGuard.PERMISSIONS_CHANGED -> "Your permissions changed. Refreshing your session.";
                case MembershipGuard.MFA_ENROLMENT_REQUIRED -> "Your organisation requires two-factor authentication. Sign in again to set it up.";
                case MembershipGuard.MFA_REQUIRED -> "Your organisation requires two-factor authentication. Sign in again with your code.";
                case MembershipGuard.SESSION_ENDED -> "Your session has ended. Sign in again.";
                case MembershipGuard.SUPPORT_ENDED -> "The support grant has ended.";
                default -> "You no longer have access to this organisation.";
            }, denial);
            return;
        }
        filterChain.doFilter(request, response);
    }

    private static RequestContext toContext(JwtService.AccessClaims claims) {
        return new RequestContext(claims.userId(), claims.organisationId(), claims.membershipId(), claims.role(),
                claims.amr(), claims.authTime(), claims.enrolOnly(), claims.issuedAt(), claims.support(), claims.sessionId());
    }

    private void authenticate(RequestContext ctx) {
        List<GrantedAuthority> authorities = new ArrayList<>();
        authorities.add(new SimpleGrantedAuthority("ROLE_" + ctx.role()));
        permissions.permissionsOf(ctx.role()).forEach(p -> authorities.add(new SimpleGrantedAuthority(p)));
        UsernamePasswordAuthenticationToken auth = new UsernamePasswordAuthenticationToken(ctx.userId().toString(), null, authorities);
        auth.setDetails(ctx);
        SecurityContextHolder.getContext().setAuthentication(auth);
    }

    private static String extractToken(HttpServletRequest request) {
        String header = request.getHeader("Authorization");
        if (header != null && header.startsWith("Bearer ")) {
            String token = header.substring(7).trim();
            return token.isEmpty() ? null : token;
        }
        return null;
    }

    public boolean isPublic(String method, String path) {
        for (String pattern : routeConfig.getSimple()) {
            if (pathMatcher.match(pattern, path)) return true;
        }
        for (String regex : routeConfig.getRegex()) {
            if (Pattern.matches(regex, path)) return true;
        }
        if (routeConfig.getMethods() != null) {
            List<String> patterns = routeConfig.getMethods().get(method.toUpperCase());
            if (patterns != null) {
                for (String pattern : patterns) {
                    if (pathMatcher.match(pattern, path)) return true;
                }
            }
        }
        return false;
    }

    private void write(HttpServletResponse response, HttpStatus status, String message, String code) throws IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getWriter().write(json.writeValueAsString(ApiResponse.error(message, status, code)));
    }
}
