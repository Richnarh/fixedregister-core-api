package com.pointregister.maintenance.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;

import java.time.OffsetDateTime;
import java.util.UUID;

/** An asset's QR fault link (only the token's hash is kept). */
@Entity
@Table(name = "asset_public_token")
public class AssetPublicToken extends OrganisationRecord {
    public static final String _assetId = "assetId";
    @Column(name = "asset_id", nullable = false)
    private UUID assetId;

    public static final String _tokenHash = "tokenHash";
    @Column(name = "token_hash", nullable = false)
    private String tokenHash;

    public static final String _active = "active";
    @Column(name = "active", nullable = false)
    private boolean active = true;

    public static final String _revokedAt = "revokedAt";
    @Column(name = "revoked_at")
    private OffsetDateTime revokedAt;

    public UUID getAssetId() {
        return assetId;
    }

    public void setAssetId(UUID assetId) {
        this.assetId = assetId;
    }

    public String getTokenHash() {
        return tokenHash;
    }

    public void setTokenHash(String tokenHash) {
        this.tokenHash = tokenHash;
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }

    public OffsetDateTime getRevokedAt() {
        return revokedAt;
    }

    public void setRevokedAt(OffsetDateTime revokedAt) {
        this.revokedAt = revokedAt;
    }

    public static QueryBuilder<AssetPublicToken> query(EntityManager em) {
        return new QueryBuilder<>(em, AssetPublicToken.class);
    }
}
