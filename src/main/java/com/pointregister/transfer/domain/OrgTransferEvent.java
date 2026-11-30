package com.pointregister.transfer.domain;

import com.pointregister.entities.BaseModel;
import com.pointregister.factory.QueryBuilder;
import jakarta.persistence.*;
import org.hibernate.annotations.ColumnTransformer;

import java.time.OffsetDateTime;
import java.util.UUID;

/** One step of a transfer's timeline; SENDER events stay on the sender's side. */
@Entity
@Table(name = "org_transfer_event")
public class OrgTransferEvent extends BaseModel {
    public enum Visibility { BOTH, SENDER, RECEIVER }

    public static final String _transferId = "transferId";
    @Column(name = "transfer_id", nullable = false)
    private UUID transferId;

    public static final String _type = "type";
    @Column(name = "type", nullable = false)
    private String type;

    public static final String _visibility = "visibility";
    @Enumerated(EnumType.STRING)
    @Column(name = "visibility", nullable = false)
    private Visibility visibility = Visibility.BOTH;

    public static final String _actorOrgId = "actorOrgId";
    @Column(name = "actor_org_id")
    private UUID actorOrgId;

    public static final String _actorId = "actorId";
    @Column(name = "actor_id")
    private UUID actorId;

    public static final String _actorName = "actorName";
    @Column(name = "actor_name")
    private String actorName;

    public static final String _at = "at";
    @Column(name = "at", nullable = false)
    private OffsetDateTime at;

    public static final String _data = "data";
    @ColumnTransformer(write = "?::jsonb")
    @Column(name = "data", columnDefinition = "jsonb", nullable = false)
    private String data = "{}";

    public UUID getTransferId() {
        return transferId;
    }

    public void setTransferId(UUID transferId) {
        this.transferId = transferId;
    }

    public String getType() {
        return type;
    }

    public void setType(String type) {
        this.type = type;
    }

    public Visibility getVisibility() {
        return visibility;
    }

    public void setVisibility(Visibility visibility) {
        this.visibility = visibility;
    }

    public UUID getActorOrgId() {
        return actorOrgId;
    }

    public void setActorOrgId(UUID actorOrgId) {
        this.actorOrgId = actorOrgId;
    }

    public UUID getActorId() {
        return actorId;
    }

    public void setActorId(UUID actorId) {
        this.actorId = actorId;
    }

    public String getActorName() {
        return actorName;
    }

    public void setActorName(String actorName) {
        this.actorName = actorName;
    }

    public OffsetDateTime getAt() {
        return at;
    }

    public void setAt(OffsetDateTime at) {
        this.at = at;
    }

    public String getData() {
        return data;
    }

    public void setData(String data) {
        this.data = data;
    }

    public static QueryBuilder<OrgTransferEvent> query(EntityManager em) {
        return new QueryBuilder<>(em, OrgTransferEvent.class);
    }
}
