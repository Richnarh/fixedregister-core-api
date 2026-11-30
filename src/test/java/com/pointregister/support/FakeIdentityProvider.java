package com.pointregister.support;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.github.tomakehurst.wiremock.WireMockServer;

import java.time.Instant;
import java.util.Date;
import java.util.Map;

import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;

/**
 * Stands in for Google and Apple in tests: a WireMock server on localhost serves the JWKS, and ID tokens are signed
 * with its key, so the real verification code (nimbus, JWKS fetching, issuer and audience checks) runs without the
 * network. {@link #unavailableJwksUri()} answers 503, for the provider-down case.
 */
public final class FakeIdentityProvider {
    public static final String GOOGLE_ISSUER = "https://accounts.google.com";
    public static final String GOOGLE_CLIENT = "test-google-client";
    public static final String APPLE_ISSUER = "https://appleid.apple.com";
    public static final String APPLE_CLIENT = "test.apple.services";

    private static FakeIdentityProvider instance;

    private final RSAKey key;
    private final WireMockServer server;

    private FakeIdentityProvider() {
        try {
            key = new RSAKeyGenerator(2048).keyID("fake-key").generate();
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
        server = new WireMockServer(options().bindAddress("127.0.0.1").dynamicPort());
        server.start();
        server.stubFor(com.github.tomakehurst.wiremock.client.WireMock.get(urlEqualTo("/jwks")).willReturn(okJson(new JWKSet(key.toPublicJWK()).toString())));
        server.stubFor(com.github.tomakehurst.wiremock.client.WireMock.get(urlEqualTo("/jwks-down")).willReturn(com.github.tomakehurst.wiremock.client.WireMock.serviceUnavailable()));
        // one server for the whole test run (shared by every Spring context); it ends with the test JVM
        warmUp();
    }

    /** WireMock's first answer is slow on a cold JVM; take it here, not in a test's first sign-in. */
    private void warmUp() {
        try (java.net.http.HttpClient http = java.net.http.HttpClient.newHttpClient()) {
            http.send(java.net.http.HttpRequest.newBuilder(java.net.URI.create(jwksUri())).build(),
                    java.net.http.HttpResponse.BodyHandlers.discarding());
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    public static synchronized FakeIdentityProvider get() {
        if (instance == null) instance = new FakeIdentityProvider();
        return instance;
    }

    public String jwksUri() {
        return server.baseUrl() + "/jwks";
    }

    /** A key endpoint that answers 503 (the provider is down). */
    public String unavailableJwksUri() {
        return server.baseUrl() + "/jwks-down";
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

    /** A well-formed Google token signed with a key the fake provider never published (a forgery). */
    public String googleWithUnknownKey(String subject, String email) {
        try {
            RSAKey other = new RSAKeyGenerator(2048).keyID("not-published").generate();
            JWTClaimsSet claims = new JWTClaimsSet.Builder().issuer(GOOGLE_ISSUER).audience(GOOGLE_CLIENT).subject(subject)
                    .claim("email", email).claim("email_verified", true)
                    .issueTime(new Date()).expirationTime(Date.from(Instant.now().plusSeconds(600))).build();
            SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(other.getKeyID()).build(), claims);
            jwt.sign(new RSASSASigner(other));
            return jwt.serialize();
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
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
