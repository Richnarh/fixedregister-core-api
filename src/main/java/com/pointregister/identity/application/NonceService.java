package com.pointregister.identity.application;

import com.pointregister.exception.ApiError;
import com.pointregister.factory.CrudService;
import com.pointregister.identity.domain.OAuthNonce;
import com.pointregister.utils.AppTime;
import com.pointregister.utils.JavaUtils;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;

/**
 * Nonces for Google and Apple sign-in ({@code POST /auth/oauth/nonce}). The client passes the nonce to the provider
 * as it is (Google, Apple on the web) or as its SHA-256 in hex (Apple's native apps); the ID token carries it back
 * and {@link IdTokenVerifier} uses it up here, once. Each nonce is bound to the client that asked for it: the
 * response also sets an HttpOnly cookie with a binding secret, which must come back with the ID token.
 */
@Service
@Transactional(readOnly = true, noRollbackFor = ApiError.class)
public class NonceService {
    static final Duration TTL = Duration.ofMinutes(10);

    private final CrudService cs;

    public NonceService(CrudService cs) {
        this.cs = cs;
    }

    public record Nonce(String nonce, long expiresIn) {
    }

    /** A new nonce and its binding secret; the controller puts the binding in the client's cookie, never in the body. */
    public record Issued(Nonce nonce, String binding) {
    }

    @Transactional
    public Issued issue() {
        String nonce = JavaUtils.generateRandomToken();
        String binding = JavaUtils.generateRandomToken();
        OAuthNonce row = new OAuthNonce();
        row.setNonceHash(hash(nonce));
        row.setBindingHash(bindingHash(binding));
        row.setExpiresAt(AppTime.now().plus(TTL));
        cs.save(row);
        return new Issued(new Nonce(nonce, TTL.toSeconds()), binding);
    }

    /**
     * 401 {@code NONCE_INVALID} unless the nonce was issued here to this client ({@code binding} from its cookie), is
     * unexpired and unused (it is not used up).
     */
    public void requireUsable(String nonce, String binding) {
        usable(OAuthNonce.query(cs.getEm()).where(OAuthNonce._nonceHash, hash(nonce)).execute(), binding);
    }

    /** Uses up an issued, unexpired nonce of this client; 401 {@code NONCE_INVALID} otherwise. Runs in the sign-in's transaction. */
    @Transactional(propagation = Propagation.MANDATORY, noRollbackFor = ApiError.class)
    public void consume(String nonce, String binding) {
        OAuthNonce row = OAuthNonce.query(cs.getEm()).where(OAuthNonce._nonceHash, hash(nonce)).execute();
        // re-read under a row lock: the copy checked earlier in this transaction may be stale, and two sign-ins
        // racing with the same nonce must not both see it unused
        if (row != null) cs.getEm().refresh(row, jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
        usable(row, binding);
        row.setUsedAt(AppTime.now());
        cs.save(row);
    }

    private static void usable(OAuthNonce row, String binding) {
        if (row == null || row.getUsedAt() != null || !row.getExpiresAt().isAfter(AppTime.now())
                || !JavaUtils.constantTimeEquals(row.getBindingHash(), bindingHash(binding))) {
            throw invalid();
        }
    }

    /** Used and expired nonces are of no use (a replay of a deleted one is refused just the same). */
    @Scheduled(fixedDelayString = "PT1H", initialDelayString = "PT5M")
    @Transactional
    public void purge() {
        cs.sql("DELETE FROM oauth_nonce WHERE expires_at < now() OR used_at IS NOT NULL").update();
    }

    private static String bindingHash(String binding) {
        return JavaUtils.sha256("oauth-nonce-binding:" + (binding == null ? "" : binding.trim()));
    }

    static ApiError invalid() {
        return new ApiError(HttpStatus.UNAUTHORIZED, "This sign-in has expired. Try again.", "NONCE_INVALID");
    }

    private static String hash(String nonce) {
        return JavaUtils.sha256("oauth-nonce:" + (nonce == null ? "" : nonce.trim()));
    }
}
