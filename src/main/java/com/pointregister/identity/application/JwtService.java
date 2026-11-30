package com.pointregister.identity.application;

import com.pointregister.utils.AppTime;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwsHeader;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.LocatorAdapter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.security.*;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.RSAPublicKeySpec;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

/**
 * Signs and reads access tokens: JWTs signed RS256, 15 minutes, with a key id ({@code kid}) so keys can be rotated.
 * <p>
 * Claims: {@code sub} (user), {@code org} (active organisation), {@code mbr} (membership), {@code role},
 * {@code amr} (sign-in methods), {@code auth_time}, {@code jti}.
 * <p>
 * The key pair comes from {@code auth.jwt.private-key} (PKCS#8, PEM or bare base64). Without one an ephemeral key is
 * generated at startup, which is only fit for local use: tokens stop working on restart.
 */
@Service
public class JwtService {
    private static final Logger log = LoggerFactory.getLogger(JwtService.class);
    public static final String ISSUER = "asset-api";
    public static final String TYPE_ACCESS = "access";

    private final PrivateKey privateKey;
    private final String keyId;
    private final Map<String, PublicKey> publicKeys = new HashMap<>();
    private final Duration accessTokenTtl;

    public JwtService(@Value("${auth.jwt.private-key:}") String privateKeyPem,
                      @Value("${auth.jwt.key-id:local}") String keyId,
                      @Value("${auth.access-token-ttl:PT15M}") Duration accessTokenTtl) {
        this.keyId = keyId;
        this.accessTokenTtl = accessTokenTtl;
        try {
            KeyPair pair = privateKeyPem == null || privateKeyPem.isBlank() ? ephemeral() : fromPem(privateKeyPem);
            this.privateKey = pair.getPrivate();
            this.publicKeys.put(keyId, pair.getPublic());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("auth.jwt.private-key is not a valid RSA PKCS#8 key", e);
        }
    }

    /** {@code enrolOnly}: the token may only set up two-factor authentication (the organisation requires it). */
    public record AccessClaims(UUID userId, UUID organisationId, UUID membershipId, String role,
                               List<String> amr, Instant authTime, String jti, boolean enrolOnly, Instant issuedAt,
                               com.pointregister.utils.RequestContext.Support support, UUID sessionId) {
    }

    public static final String SUPPORT_READ = "SUPPORT_READ";
    public static final String SUPPORT_WRITE = "SUPPORT_WRITE";

    /**
     * A support session's access token: the organisation, the grant, the platform admin, and read-only or read and
     * write. {@code sub} is the admin, {@code mbr} the grant. Short-lived and never refreshed: the admin asks again.
     */
    public String issueSupport(UUID adminId, String adminEmail, UUID organisationId, UUID grantId, boolean write, Duration ttl) {
        Instant now = AppTime.now().toInstant();
        return Jwts.builder()
                .header().keyId(keyId).and()
                .issuer(ISSUER)
                .subject(adminId.toString())
                .claim("typ", TYPE_ACCESS)
                .claim("org", organisationId.toString())
                .claim("mbr", grantId.toString())
                .claim("role", write ? SUPPORT_WRITE : SUPPORT_READ)
                .claim("amr", List.of("platform", "mfa"))
                .claim("auth_time", now.getEpochSecond())
                .claim("iat_ms", now.toEpochMilli())
                .claim("support", Map.of("grant", grantId.toString(), "admin", adminId.toString(), "email", adminEmail, "write", write))
                .id(UUID.randomUUID().toString())
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(ttl)))
                .signWith(privateKey, Jwts.SIG.RS256)
                .compact();
    }

    public Duration accessTokenTtl() {
        return accessTokenTtl;
    }

    public String issue(UUID userId, UUID organisationId, UUID membershipId, String role, List<String> amr, Instant authTime) {
        return issue(userId, organisationId, membershipId, role, amr, authTime, false);
    }

    /** An access token; with {@code enrolOnly} it reaches only the two-factor setup endpoints. */
    public String issue(UUID userId, UUID organisationId, UUID membershipId, String role, List<String> amr,
                        Instant authTime, boolean enrolOnly) {
        return issue(userId, organisationId, membershipId, role, amr, authTime, enrolOnly, null);
    }

    /**
     * As above, naming the sign-in session it belongs to ({@code sid}: the refresh-token family), so ending that session
     * (a revoked device) also ends its access tokens before they expire.
     */
    public String issue(UUID userId, UUID organisationId, UUID membershipId, String role, List<String> amr,
                        Instant authTime, boolean enrolOnly, UUID sessionId) {
        Instant now = AppTime.now().toInstant();
        var builder = Jwts.builder();
        if (enrolOnly) builder.claim("enrol", true);
        if (sessionId != null) builder.claim("sid", sessionId.toString());
        // milliseconds: a reset ends tokens issued before it, even within the same second
        builder.claim("iat_ms", now.toEpochMilli());
        return builder
                .header().keyId(keyId).and()
                .issuer(ISSUER)
                .subject(userId.toString())
                .claim("typ", TYPE_ACCESS)
                .claim("org", organisationId.toString())
                .claim("mbr", membershipId.toString())
                .claim("role", role)
                .claim("amr", amr)
                .claim("auth_time", authTime.getEpochSecond())
                .id(UUID.randomUUID().toString())
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(accessTokenTtl)))
                .signWith(privateKey, Jwts.SIG.RS256)
                .compact();
    }

    /** Verifies signature, issuer, expiry and that it is an access token, and reads the claims. Throws on anything invalid. */
    public AccessClaims parse(String token) {
        Claims claims = verified(token, TYPE_ACCESS);
        @SuppressWarnings("unchecked")
        List<String> amr = claims.get("amr", List.class);
        Number authTime = claims.get("auth_time", Number.class);
        return new AccessClaims(
                UUID.fromString(claims.getSubject()),
                UUID.fromString(claims.get("org", String.class)),
                UUID.fromString(claims.get("mbr", String.class)),
                claims.get("role", String.class),
                amr == null ? List.of() : amr,
                authTime == null ? null : Instant.ofEpochSecond(authTime.longValue()),
                claims.getId(),
                Boolean.TRUE.equals(claims.get("enrol", Boolean.class)),
                claims.get("iat_ms", Number.class) != null ? Instant.ofEpochMilli(claims.get("iat_ms", Number.class).longValue())
                        : claims.getIssuedAt() == null ? null : claims.getIssuedAt().toInstant(),
                support(claims),
                claims.get("sid", String.class) == null ? null : UUID.fromString(claims.get("sid", String.class)));
    }

    @SuppressWarnings("unchecked")
    private static com.pointregister.utils.RequestContext.Support support(Claims claims) {
        Map<String, Object> s = claims.get("support", Map.class);
        if (s == null) return null;
        return new com.pointregister.utils.RequestContext.Support(UUID.fromString((String) s.get("grant")),
                UUID.fromString((String) s.get("admin")), (String) s.get("email"), Boolean.TRUE.equals(s.get("write")));
    }

    /**
     * A short-lived signed token for a step between requests (e.g. linking a Google or Apple account), with its own
     * {@code typ} so it can never pass as an access token.
     */
    public String issueStep(String type, String subject, Map<String, Object> claims, Duration ttl) {
        Instant now = AppTime.now().toInstant();
        return Jwts.builder()
                .header().keyId(keyId).and()
                .issuer(ISSUER)
                .subject(subject)
                .claims(claims)
                .claim("typ", type)
                .id(UUID.randomUUID().toString())
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(ttl)))
                .signWith(privateKey, Jwts.SIG.RS256)
                .compact();
    }

    /** The claims of a step token of this type; throws when it is invalid, expired or of another type. */
    public Claims parseStep(String token, String type) {
        return verified(token, type);
    }

    private Claims verified(String token, String type) {
        Claims claims = Jwts.parser()
                .keyLocator(new LocatorAdapter<Key>() {
                    @Override
                    protected Key locate(JwsHeader header) {
                        PublicKey key = publicKeys.get(header.getKeyId());
                        if (key == null) throw new io.jsonwebtoken.security.SecurityException("Unknown key id");
                        return key;
                    }
                })
                .requireIssuer(ISSUER)
                .require("typ", type)
                .build()
                .parseSignedClaims(token)
                .getPayload();
        return claims;
    }

    private static KeyPair ephemeral() throws GeneralSecurityException {
        log.warn("auth.jwt.private-key is not set: using an ephemeral signing key (local use only)");
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        return generator.generateKeyPair();
    }

    private static KeyPair fromPem(String pem) throws GeneralSecurityException {
        String base64 = pem.replaceAll("-----(BEGIN|END) PRIVATE KEY-----", "").replaceAll("\\s", "");
        KeyFactory factory = KeyFactory.getInstance("RSA");
        PrivateKey key = factory.generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(base64)));
        if (!(key instanceof RSAPrivateCrtKey crt)) {
            throw new InvalidKeyException("Expected an RSA private key with CRT parameters");
        }
        PublicKey pub = factory.generatePublic(new RSAPublicKeySpec(crt.getModulus(), crt.getPublicExponent()));
        return new KeyPair(pub, key);
    }
}
