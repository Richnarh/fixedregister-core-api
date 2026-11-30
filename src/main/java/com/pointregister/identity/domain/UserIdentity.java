package com.pointregister.identity.domain;

import com.pointregister.entities.BaseModel;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;

import java.util.UUID;

/** A way a person signs in: their password, a Google account or an Apple ID. */
@Entity
@Table(name = "user_identity")
public class UserIdentity extends BaseModel {
    public enum Provider { PASSWORD, GOOGLE, APPLE }

    public static final String _userId = "userId";
    @Column(name = "user_id", nullable = false)
    private UUID userId;

    public static final String _provider = "provider";
    @Enumerated(EnumType.STRING)
    @Column(name = "provider", nullable = false)
    private Provider provider;

    public static final String _providerSubject = "providerSubject";
    @Column(name = "provider_subject", nullable = false)
    private String providerSubject;

    @Column(name = "provider_email", columnDefinition = "citext")
    private String providerEmail;

    public static final String _privateRelay = "privateRelay";
    @Column(name = "is_private_relay", nullable = false)
    private boolean privateRelay;

    public UUID getUserId() {
        return userId;
    }

    public void setUserId(UUID userId) {
        this.userId = userId;
    }

    public Provider getProvider() {
        return provider;
    }

    public void setProvider(Provider provider) {
        this.provider = provider;
    }

    public String getProviderSubject() {
        return providerSubject;
    }

    public void setProviderSubject(String providerSubject) {
        this.providerSubject = providerSubject;
    }

    public String getProviderEmail() {
        return providerEmail;
    }

    public void setProviderEmail(String providerEmail) {
        this.providerEmail = providerEmail;
    }

    public boolean isPrivateRelay() {
        return privateRelay;
    }

    public void setPrivateRelay(boolean privateRelay) {
        this.privateRelay = privateRelay;
    }

    public static QueryBuilder<UserIdentity> query(EntityManager em) {
        return new QueryBuilder<>(em, UserIdentity.class);
    }
}
