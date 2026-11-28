package com.fixedregister.identity.application;

import java.util.Locale;

/** A short device description for the sessions screen, e.g. "Chrome on Windows". */
final class UserAgents {
    private UserAgents() {
    }

    static String describe(String userAgent) {
        if (userAgent == null || userAgent.isBlank()) return "Unknown device";
        String ua = userAgent.toLowerCase(Locale.ROOT);
        String browser = ua.contains("edg/") ? "Edge"
                : ua.contains("chrome/") ? "Chrome"
                : ua.contains("firefox/") ? "Firefox"
                : ua.contains("safari/") ? "Safari"
                : ua.contains("dart") ? "App"
                : "Browser";
        String os = ua.contains("windows") ? "Windows"
                : ua.contains("android") ? "Android"
                : ua.contains("iphone") || ua.contains("ipad") ? "iOS"
                : ua.contains("mac os") ? "macOS"
                : ua.contains("linux") ? "Linux"
                : "unknown system";
        return browser + " on " + os;
    }
}
