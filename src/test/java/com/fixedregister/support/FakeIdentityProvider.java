package com.fixedregister.support;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.Map;

/**
 * Stands in for Google and Apple in tests: serves a JWKS on localhost and signs ID tokens with its key, so the real
 * verification code (nimbus, JWKS fetching, issuer and audience checks) runs without the network.
 */
public final class FakeIdentityProvider {
    public static final String GOOGLE_ISSUER = "https://accounts.google.com";
    public static final String GOOGLE_CLIENT = "test-google-client";
    public static final String APPLE_ISSUER = "https://appleid.apple.com";
    public static final String APPLE_CLIENT = "test.apple.services";

    private static FakeIdentityProvider instance;

    private final RSAKey key;
    private final int port;

    private FakeIdentityProvider() {
        try {
            key = new RSAKeyGenerator(2048).keyID("fake-key").generate();
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            byte[] jwks = new JWKSet(key.toPublicJWK()).toString().getBytes(StandardCharsets.UTF_8);
            server.createContext("/", exchange -> {
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, jwks.length);
                try (OutputStream out = exchange.getResponseBody()) {
                    out.write(jwks);
                }
            });
            server.setExecutor(null);
            server.start();
            port = server.getAddress().getPort();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }

    public static synchronized FakeIdentityProvider get() {
        if (instance == null) instance = new FakeIdentityProvider();
        return instance;
    }

    public String jwksUri() {
        return "http://127.0.0.1:" + port + "/jwks";
    }

    public String google(String subject, String email) {
        return token(GOOGLE_ISSUER, GOOGLE_CLIENT, subject, Map.of("email", email, "email_verified", true, "name", "Gina Google"), 600);
    }

    public String apple(String subject, String email) {
        // Apple sends its booleans as strings
        return token(APPLE_ISSUER, APPLE_CLIENT, subject, Map.of("email", email, "email_verified", "true",
                "is_private_email", String.valueOf(email.endsWith("@privaterelay.appleid.com"))), 600);
    }

    /** A Google token carrying a nonce (as the client passed it to Google). */
    public String google(String subject, String email, String nonce) {
        return token(GOOGLE_ISSUER, GOOGLE_CLIENT, subject, Map.of("email", email, "email_verified", true, "name", "Gina Google",
                "nonce", nonce), 600);
    }

    /** An Apple token carrying a nonce claim, which native apps set to the SHA-256 of the nonce. */
    public String apple(String subject, String email, String nonceClaim) {
        return token(APPLE_ISSUER, APPLE_CLIENT, subject, Map.of("email", email, "email_verified", "true",
                "is_private_email", String.valueOf(email.endsWith("@privaterelay.appleid.com")), "nonce", nonceClaim), 600);
    }

    /** A token with any issuer, audience, claims and lifetime (negative for an expired token). */
    public String token(String issuer, String audience, String subject, Map<String, Object> claims, long ttlSeconds) {
        Instant now = Instant.now();
        JWTClaimsSet.Builder b = new JWTClaimsSet.Builder()
                .issuer(issuer).audience(audience).subject(subject)
                .issueTime(Date.from(now.minusSeconds(ttlSeconds < 0 ? -ttlSeconds * 2 : 5)))
                .expirationTime(Date.from(now.plusSeconds(ttlSeconds)));
        claims.forEach(b::claim);
        try {
            SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(), b.build());
            jwt.sign(new RSASSASigner(key));
            return jwt.serialize();
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }
}
