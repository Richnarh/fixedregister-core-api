package com.pointregister.access.domain;

import com.pointregister.entities.OrganisationRecord;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * An invitation to join the organisation with a role, a home branch (required) and a branch scope. The emailed link
 * carries {@code <organisationId>.<secret>}; only the SHA-256 of the whole token is stored. Valid 7 days.
 */
@Entity
@Table(name = "invitation")
public class Invitation extends OrganisationRecord {
    public enum State { PENDING, ACCEPTED, REVOKED, EXPIRED }

    public static final String _email = "email";
    @Column(name = "email", nullable = false, columnDefinition = "citext")
    private String email;

    @Column(name = "full_name")
    private String fullName;

    public static final String _roleCode = "roleCode";
    @Column(name = "role_code", nullable = false)
    private String roleCode;

    @Column(name = "home_branch_id", nullable = false)
    private UUID homeBranchId;

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(name = "branch_ids", nullable = false, columnDefinition = "uuid[]")
    private UUID[] branchIds = new UUID[0];

    @Enumerated(EnumType.STRING)
    @Column(name = "branch_scope", nullable = false)
    private Membership.BranchScope branchScope = Membership.BranchScope.SELECTED;

    /** ALL, or only the sectors in {@code sectorCodes}, as a member's own setting. */
    @Enumerated(EnumType.STRING)
    @Column(name = "sector_scope", nullable = false)
    private Membership.SectorScope sectorScope = Membership.SectorScope.ALL;

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(name = "sector_codes", nullable = false, columnDefinition = "text[]")
    private String[] sectorCodes = new String[0];

    public Membership.SectorScope getSectorScope() {
        return sectorScope;
    }

    public void setSectorScope(Membership.SectorScope sectorScope) {
        this.sectorScope = sectorScope;
    }

    public String[] getSectorCodes() {
        return sectorCodes;
    }

    public void setSectorCodes(String[] sectorCodes) {
        this.sectorCodes = sectorCodes == null ? new String[0] : sectorCodes;
    }

    public static final String _tokenHash = "tokenHash";
    @com.pointregister.audit.AuditIgnore
    @Column(name = "token_hash", nullable = false, unique = true)
    private String tokenHash;

    @Column(name = "invited_by", nullable = false, updatable = false)
    private UUID invitedBy;

    public static final String _expiresAt = "expiresAt";
    @Column(name = "expires_at", nullable = false)
    private OffsetDateTime expiresAt;

    public static final String _acceptedAt = "acceptedAt";
    @Column(name = "accepted_at")
    private OffsetDateTime acceptedAt;

    public static final String _revokedAt = "revokedAt";
    @Column(name = "revoked_at")
    private OffsetDateTime revokedAt;

    public State state(OffsetDateTime now) {
        if (acceptedAt != null) return State.ACCEPTED;
        if (revokedAt != null) return State.REVOKED;
        return expiresAt.isAfter(now) ? State.PENDING : State.EXPIRED;
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public String getFullName() {
        return fullName;
    }

    public void setFullName(String fullName) {
        this.fullName = fullName;
    }

    public String getRoleCode() {
        return roleCode;
    }

    public void setRoleCode(String roleCode) {
        this.roleCode = roleCode;
    }

    public UUID getHomeBranchId() {
        return homeBranchId;
    }

    public void setHomeBranchId(UUID homeBranchId) {
        this.homeBranchId = homeBranchId;
    }

    public UUID[] getBranchIds() {
        return branchIds;
    }

    public void setBranchIds(UUID[] branchIds) {
        this.branchIds = branchIds == null ? new UUID[0] : branchIds;
    }

    public Membership.BranchScope getBranchScope() {
        return branchScope;
    }

    public void setBranchScope(Membership.BranchScope branchScope) {
        this.branchScope = branchScope;
    }

    public String getTokenHash() {
        return tokenHash;
    }

    public void setTokenHash(String tokenHash) {
        this.tokenHash = tokenHash;
    }

    public UUID getInvitedBy() {
        return invitedBy;
    }

    public void setInvitedBy(UUID invitedBy) {
        this.invitedBy = invitedBy;
    }

    public OffsetDateTime getExpiresAt() {
        return expiresAt;
    }

    public void setExpiresAt(OffsetDateTime expiresAt) {
        this.expiresAt = expiresAt;
    }

    public OffsetDateTime getAcceptedAt() {
        return acceptedAt;
    }

    public void setAcceptedAt(OffsetDateTime acceptedAt) {
        this.acceptedAt = acceptedAt;
    }

    public OffsetDateTime getRevokedAt() {
        return revokedAt;
    }

    public void setRevokedAt(OffsetDateTime revokedAt) {
        this.revokedAt = revokedAt;
    }

    public static QueryBuilder<Invitation> query(EntityManager em) {
        return new QueryBuilder<>(em, Invitation.class);
    }
}
