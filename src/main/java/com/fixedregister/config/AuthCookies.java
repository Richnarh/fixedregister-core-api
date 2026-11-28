package com.fixedregister.config;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * The web app's refresh token: an HttpOnly, Secure, SameSite=Strict cookie scoped to {@code <context-path>/auth}, so
 * it is only ever sent to the auth endpoints.
 */
@Component
public class AuthCookies {
    public static final String REFRESH_COOKIE = "asset_rt";
    /** Binds a Google or Apple sign-in nonce to the client that asked for it (10 minutes). */
    public static final String NONCE_COOKIE = "asset_nb";

    private final String path;
    private final boolean secure;
    private final String sameSite;
    private final Duration ttl;
    private final String rootPath;

    public AuthCookies(@Value("${server.servlet.context-path:}") String contextPath,
                       @Value("${auth.refresh-cookie.secure:true}") boolean secure,
                       @Value("${auth.refresh-cookie.same-site:Strict}") String sameSite,
                       @Value("${auth.refresh-token-ttl:P30D}") Duration ttl) {
        this.path = contextPath + "/auth";
        // sign-in (under /auth) and invitation acceptance (under /invitations) both send the ID token
        this.rootPath = contextPath.isEmpty() ? "/" : contextPath;
        this.secure = secure;
        this.sameSite = sameSite;
        this.ttl = ttl;
    }

    /** Sets the cookie; nothing when there is no token (a sign-in waiting for its second factor). */
    public void setRefresh(HttpServletResponse response, String token) {
        if (token == null) return;
        response.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from(REFRESH_COOKIE, token)
                .httpOnly(true).secure(secure).sameSite(sameSite).path(path).maxAge(ttl).build().toString());
    }

    public void clearRefresh(HttpServletResponse response) {
        response.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from(REFRESH_COOKIE, "")
                .httpOnly(true).secure(secure).sameSite(sameSite).path(path).maxAge(0).build().toString());
    }

    public void setNonceBinding(HttpServletResponse response, String binding, Duration maxAge) {
        response.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from(NONCE_COOKIE, binding)
                .httpOnly(true).secure(secure).sameSite(sameSite).path(rootPath).maxAge(maxAge).build().toString());
    }

    public static String readNonceBinding(HttpServletRequest request) {
        if (request == null || request.getCookies() == null) return null;
        for (Cookie cookie : request.getCookies()) {
            if (NONCE_COOKIE.equals(cookie.getName()) && cookie.getValue() != null && !cookie.getValue().isBlank()) {
                return cookie.getValue();
            }
        }
        return null;
    }

    public String readRefresh(HttpServletRequest request) {
        if (request.getCookies() == null) return null;
        for (Cookie cookie : request.getCookies()) {
            if (REFRESH_COOKIE.equals(cookie.getName()) && cookie.getValue() != null && !cookie.getValue().isBlank()) {
                return cookie.getValue();
            }
        }
        return null;
    }
}
