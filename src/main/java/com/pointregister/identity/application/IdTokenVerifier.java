package com.pointregister.identity.application;

import com.pointregister.exception.ApiError;
import com.pointregister.identity.domain.UserIdentity;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.jwk.source.JWKSourceBuilder;
import com.nimbusds.jose.proc.JWSVerificationKeySelector;
import com.nimbusds.jose.proc.SecurityContext;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.proc.DefaultJWTClaimsVerifier;
import com.nimbusds.jwt.proc.DefaultJWTProcessor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.net.MalformedURLException;
import java.net.URI;
import java.text.ParseException;
import java.util.*;

/**
 * Verifies Google and Apple ID tokens against each provider's published signing keys (JWKS, cached and refreshed by
 * nimbus): signature (RS256), issuer, audience (our client ids), expiry, and that the email is verified.
 * <p>
 * A provider is switched off while its client ids are blank. Audiences: Google takes the web, Android and iOS client
 * ids; Apple the Services ID (web) and later the app bundle id. In staging and production the API refuses to start
 * with a client id of the wrong shape, keys fetched over plain http, or nonces turned off.
 */
@Component
public class IdTokenVerifier {
    private static final Logger log = LoggerFactory.getLogger(IdTokenVerifier.class);
    public static final String APPLE_RELAY_DOMAIN = "@privaterelay.appleid.com";

    /** What a verified ID token says about the person. */
    public record VerifiedIdentity(UserIdentity.Provider provider, String subject, String email, boolean emailVerified,
                                   boolean privateRelay, String name) {
    }

    private final Map<UserIdentity.Provider, Provider> providers = new EnumMap<>(UserIdentity.Provider.class);
    /** Every ID token must carry a nonce this API issued (on unless turned off for old tests). */
    private final boolean requireNonce;
    private final NonceService nonces;

    public IdTokenVerifier(@Value("${auth.oauth.google.client-ids:}") String googleClientIds,
                           @Value("${auth.oauth.google.jwks-uri:https://www.googleapis.com/oauth2/v3/certs}") String googleJwks,
                           @Value("${auth.oauth.google.issuers:https://accounts.google.com,accounts.google.com}") String googleIssuers,
                           @Value("${auth.oauth.apple.client-ids:}") String appleClientIds,
                           @Value("${auth.oauth.apple.jwks-uri:https://appleid.apple.com/auth/keys}") String appleJwks,
                           @Value("${auth.oauth.apple.issuers:https://appleid.apple.com}") String appleIssuers,
                           @Value("${auth.oauth.require-nonce:true}") boolean requireNonce,
                           NonceService nonces, Environment env) {
        this.requireNonce = requireNonce;
        this.nonces = nonces;
        boolean deployed = env.acceptsProfiles(Profiles.of("staging", "prod", "production"));
        if (deployed) {
            if (!requireNonce) throw new IllegalStateException("auth.oauth.require-nonce=false is for old tests only; remove OAUTH_REQUIRE_NONCE");
            checkClientIds(UserIdentity.Provider.GOOGLE, split(googleClientIds));
            checkClientIds(UserIdentity.Provider.APPLE, split(appleClientIds));
            requireHttps(UserIdentity.Provider.GOOGLE, googleJwks);
            requireHttps(UserIdentity.Provider.APPLE, appleJwks);
        }
        register(UserIdentity.Provider.GOOGLE, googleClientIds, googleJwks, googleIssuers);
        register(UserIdentity.Provider.APPLE, appleClientIds, appleJwks, appleIssuers);
        for (UserIdentity.Provider p : List.of(UserIdentity.Provider.GOOGLE, UserIdentity.Provider.APPLE)) {
            String variable = p == UserIdentity.Provider.GOOGLE ? "GOOGLE_CLIENT_IDS" : "APPLE_CLIENT_IDS";
            if (enabled(p)) log.info("{} sign-in is on ({} client id(s))", display(p), split(p == UserIdentity.Provider.GOOGLE ? googleClientIds : appleClientIds).size());
            else if (deployed) log.warn("{} sign-in is off: {} is blank. See the README, 'Google and Apple sign-in'.", display(p), variable);
        }
    }

    /** A Google OAuth client id: the project number, a dash, a key, and Google's domain. */
    private static final java.util.regex.Pattern GOOGLE_CLIENT_ID =
            java.util.regex.Pattern.compile("[0-9]+-[a-z0-9]+\\.apps\\.googleusercontent\\.com");
    /** An Apple Services ID or bundle id: reverse-DNS, at least two parts (so a Team ID or key id never matches). */
    private static final java.util.regex.Pattern APPLE_CLIENT_ID =
            java.util.regex.Pattern.compile("[A-Za-z0-9-]+(\\.[A-Za-z0-9-]+)+");

    /**
     * Staging and production refuse to start with a client id that cannot be right: every sign-in would otherwise
     * answer {@code ID_TOKEN_INVALID} (audience mismatch) with nothing in the log to say why.
     */
    static void checkClientIds(UserIdentity.Provider provider, Set<String> ids) {
        for (String id : ids) {
            boolean ok = provider == UserIdentity.Provider.GOOGLE
                    ? GOOGLE_CLIENT_ID.matcher(id).matches()
                    : APPLE_CLIENT_ID.matcher(id).matches() && !id.endsWith(".apps.googleusercontent.com");
            if (!ok) {
                String expected = provider == UserIdentity.Provider.GOOGLE
                        ? "an OAuth client id ending in .apps.googleusercontent.com"
                        : "a Services ID or bundle id such as com.example.asset.web (not the Team ID or a key id)";
                throw new IllegalStateException(display(provider) + " client id '" + id + "' is not " + expected
                        + "; check " + (provider == UserIdentity.Provider.GOOGLE ? "GOOGLE_CLIENT_IDS" : "APPLE_CLIENT_IDS"));
            }
        }
    }

    private static void requireHttps(UserIdentity.Provider provider, String jwksUri) {
        if (!jwksUri.startsWith("https://")) {
            throw new IllegalStateException(display(provider) + " signing keys must be fetched over https in staging and production: " + jwksUri);
        }
    }

    public boolean enabled(UserIdentity.Provider provider) {
        return providers.containsKey(provider);
    }

    /**
     * Verifies the token and its nonce; 401 {@code ID_TOKEN_INVALID} for anything wrong with the token and
     * {@code NONCE_INVALID} for a missing, unknown, used or expired nonce. The ID token's {@code nonce} claim is the
     * nonce itself or its SHA-256 in hex (Apple's native apps hash it). The nonce is checked, not used up: the
     * caller calls {@link #useNonce} once the token is about to grant something, so a sign-up that first comes back
     * for the organisation's details can send the same token again.
     */
    public VerifiedIdentity verify(UserIdentity.Provider provider, String idToken, String nonce, String binding) {
        Provider p = providers.get(provider);
        if (p == null) {
            throw new ApiError(HttpStatus.BAD_REQUEST, "Sign-in with " + display(provider) + " is not available.", "PROVIDER_DISABLED");
        }
        JWTClaimsSet claims;
        try {
            claims = p.processor().process(idToken == null ? "" : idToken.trim(), null);
        } catch (com.nimbusds.jose.jwk.source.RateLimitReachedException e) {
            // a key id not in the cached set, asked again within 30 seconds: a forged or stale token, not an outage
            log.debug("{} ID token refused: unknown key (refresh rate-limited)", provider);
            throw invalid(provider);
        } catch (com.nimbusds.jose.KeySourceException e) {
            // the provider's keys could not be fetched: not the person's fault, so not "invalid token"
            log.warn("{} signing keys unavailable: {}", provider, e.getMessage());
            throw new ApiError(HttpStatus.SERVICE_UNAVAILABLE, "Sign-in with " + display(provider)
                    + " is not available right now. Try again in a few minutes.", "PROVIDER_UNAVAILABLE");
        } catch (ParseException | com.nimbusds.jose.proc.BadJOSEException | com.nimbusds.jose.JOSEException e) {
            log.debug("{} ID token refused: {}", provider, e.getMessage());
            throw invalid(provider);
        }
        if (claims.getIssuer() == null || !p.issuers().contains(claims.getIssuer())) throw invalid(provider);
        checkNonce(stringClaim(claims, "nonce"), nonce, binding);

        String email = stringClaim(claims, "email");
        boolean verified = boolClaim(claims, "email_verified");
        if (email == null || email.isBlank()) throw invalid(provider);
        if (!verified) {
            throw new ApiError(HttpStatus.UNAUTHORIZED, "Your " + display(provider) + " email address is not verified.", "EMAIL_NOT_VERIFIED");
        }
        email = email.trim().toLowerCase(Locale.ROOT);
        boolean relay = provider == UserIdentity.Provider.APPLE
                && (boolClaim(claims, "is_private_email") || email.endsWith(APPLE_RELAY_DOMAIN));
        return new VerifiedIdentity(provider, claims.getSubject(), email, true, relay, stringClaim(claims, "name"));
    }

    // ---- helpers

    private void checkNonce(String claim, String nonce, String binding) {
        String given = nonce == null || nonce.isBlank() ? null : nonce.trim();
        if (!requireNonce && claim == null && given == null) return;
        if (claim == null || given == null) throw NonceService.invalid();
        boolean matches = com.pointregister.utils.JavaUtils.constantTimeEquals(claim, given)
                || com.pointregister.utils.JavaUtils.constantTimeEquals(claim.toLowerCase(Locale.ROOT), com.pointregister.utils.JavaUtils.sha256(given));
        if (!matches) throw NonceService.invalid();
        nonces.requireUsable(given, binding);
    }

    /** Uses up the nonce of a verified token (in the caller's transaction); nothing to do when nonces are off and none was sent. */
    public void useNonce(String nonce, String binding) {
        String given = nonce == null || nonce.isBlank() ? null : nonce.trim();
        if (given == null && !requireNonce) return;
        if (given == null) throw NonceService.invalid();
        nonces.consume(given, binding);
    }

    private record Provider(DefaultJWTProcessor<SecurityContext> processor, Set<String> issuers) {
    }

    private void register(UserIdentity.Provider provider, String clientIds, String jwksUri, String issuers) {
        Set<String> audiences = split(clientIds);
        if (audiences.isEmpty()) return;
        try {
            // nimbus waits only 500 ms by default: a slow key fetch would turn a sign-in into "provider unavailable"
            var retriever = new com.nimbusds.jose.util.DefaultResourceRetriever(2_000, 3_000, JWKSourceBuilder.DEFAULT_HTTP_SIZE_LIMIT);
            JWKSource<SecurityContext> keys = JWKSourceBuilder.create(URI.create(jwksUri).toURL(), retriever).retrying(true).build();
            DefaultJWTProcessor<SecurityContext> processor = new DefaultJWTProcessor<>();
            processor.setJWSKeySelector(new JWSVerificationKeySelector<>(JWSAlgorithm.RS256, keys));
            // audience must be one of ours; subject and expiry must be there (expiry is checked with 60 s skew)
            processor.setJWTClaimsSetVerifier(new DefaultJWTClaimsVerifier<SecurityContext>(audiences, new JWTClaimsSet.Builder().build(),
                    Set.of("sub", "iss", "aud", "exp", "iat"), null));
            providers.put(provider, new Provider(processor, split(issuers)));
        } catch (MalformedURLException e) {
            throw new IllegalStateException("Invalid JWKS URL for " + provider + ": " + jwksUri, e);
        }
    }

    private static Set<String> split(String csv) {
        Set<String> values = new LinkedHashSet<>();
        if (csv != null) for (String s : csv.split(",")) if (!s.isBlank()) values.add(s.trim());
        return values;
    }

    /** Apple sends some booleans as the strings "true" / "false". */
    private static boolean boolClaim(JWTClaimsSet claims, String name) {
        Object value = claims.getClaim(name);
        return value instanceof Boolean b ? b : value != null && "true".equalsIgnoreCase(value.toString());
    }

    private static String stringClaim(JWTClaimsSet claims, String name) {
        Object value = claims.getClaim(name);
        return value == null ? null : value.toString();
    }

    static String display(UserIdentity.Provider provider) {
        return provider == UserIdentity.Provider.GOOGLE ? "Google" : provider == UserIdentity.Provider.APPLE ? "Apple" : "password";
    }

    private static ApiError invalid(UserIdentity.Provider provider) {
        return new ApiError(HttpStatus.UNAUTHORIZED, "The " + display(provider) + " sign-in could not be verified. Try again.", "ID_TOKEN_INVALID");
    }
}
