package com.fixedregister.platform;

import com.fixedregister.exception.ApiError;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.math.BigInteger;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.List;

/**
 * Guards {@code /platform/**} (the JWT filter treats it as public: tenant tokens mean nothing here). Every request
 * needs a platform token of an active admin, except the sign-in steps; with {@code platform.allowed-ips} set (comma-
 * separated addresses or CIDR ranges), every request, sign-in included, must come from one of them.
 */
@Component
public class PlatformGuard implements HandlerInterceptor {
    public static final String ATTRIBUTE = PlatformGuard.class.getName() + ".admin";

    private final PlatformAuthService auth;
    private final List<String> allowed = new ArrayList<>();

    public PlatformGuard(PlatformAuthService auth, @Value("${platform.allowed-ips:}") String allowedIps) {
        this.auth = auth;
        for (String s : allowedIps.split(",")) if (!s.isBlank()) allowed.add(s.trim());
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!allowed.isEmpty() && allowed.stream().noneMatch(range -> matches(range, request.getRemoteAddr()))) {
            throw new ApiError(HttpStatus.FORBIDDEN, "Not available from this network.", "IP_NOT_ALLOWED");
        }
        String path = request.getRequestURI().substring(request.getContextPath().length());
        if (path.startsWith("/platform/auth/")) return true;
        String header = request.getHeader("Authorization");
        PlatformAuthService.PlatformAdmin admin = header != null && header.startsWith("Bearer ")
                ? auth.authenticate(header.substring(7).trim()) : null;
        if (admin == null) throw new ApiError(HttpStatus.UNAUTHORIZED, "Sign in to the platform console.", "PLATFORM_UNAUTHENTICATED");
        request.setAttribute(ATTRIBUTE, admin);
        return true;
    }

    public static PlatformAuthService.PlatformAdmin admin(HttpServletRequest request) {
        return (PlatformAuthService.PlatformAdmin) request.getAttribute(ATTRIBUTE);
    }

    /** An address equals {@code range}, or falls in it when it is CIDR ({@code 10.0.0.0/8}). */
    static boolean matches(String range, String address) {
        try {
            int slash = range.indexOf('/');
            byte[] addr = InetAddress.getByName(address).getAddress();
            byte[] net = InetAddress.getByName(slash < 0 ? range : range.substring(0, slash)).getAddress();
            if (addr.length != net.length) return false;
            int bits = slash < 0 ? addr.length * 8 : Integer.parseInt(range.substring(slash + 1));
            BigInteger mask = BigInteger.ONE.shiftLeft(addr.length * 8).subtract(BigInteger.ONE)
                    .xor(BigInteger.ONE.shiftLeft(addr.length * 8 - bits).subtract(BigInteger.ONE));
            return new BigInteger(1, addr).and(mask).equals(new BigInteger(1, net).and(mask));
        } catch (UnknownHostException | NumberFormatException e) {
            return false;
        }
    }
}
