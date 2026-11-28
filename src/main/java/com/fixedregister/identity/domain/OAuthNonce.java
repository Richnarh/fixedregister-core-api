package com.fixedregister.identity.domain;

import com.fixedregister.entities.BaseModel;
import com.fixedregister.factory.QueryBuilder;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Table;

import java.time.OffsetDateTime;

/** A nonce issued for a Google or Apple sign-in; single use, 10 minutes. Only its hash is stored. */
@Entity
@Table(name = "oauth_nonce")
public class OAuthNonce extends BaseModel {
    public static final String _nonceHash = "nonceHash";
    @Column(name = "nonce_hash", nullable = false, unique = true, updatable = false)
    private String nonceHash;

    /** Hash of the binding secret held in the asking client's HttpOnly cookie. */
    @Column(name = "binding_hash", nullable = false, updatable = false)
    private String bindingHash;

    public static final String _expiresAt = "expiresAt";
    @Column(name = "expires_at", nullable = false)
    private OffsetDateTime expiresAt;

    public static final String _usedAt = "usedAt";
    @Column(name = "used_at")
    private OffsetDateTime usedAt;

    public String getNonceHash() {
        return nonceHash;
    }

    public void setNonceHash(String nonceHash) {
        this.nonceHash = nonceHash;
    }

    public String getBindingHash() {
        return bindingHash;
    }

    public void setBindingHash(String bindingHash) {
        this.bindingHash = bindingHash;
    }

    public OffsetDateTime getExpiresAt() {
        return expiresAt;
    }

    public void setExpiresAt(OffsetDateTime expiresAt) {
        this.expiresAt = expiresAt;
    }

    public OffsetDateTime getUsedAt() {
        return usedAt;
    }

    public void setUsedAt(OffsetDateTime usedAt) {
        this.usedAt = usedAt;
    }

    public static QueryBuilder<OAuthNonce> query(EntityManager em) {
        return new QueryBuilder<>(em, OAuthNonce.class);
    }
}
