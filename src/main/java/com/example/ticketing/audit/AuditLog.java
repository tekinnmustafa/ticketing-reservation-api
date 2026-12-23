package com.example.ticketing.audit;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** An append-only record of who did what, and from where. */
@Entity
@Table(name = "audit_logs")
public class AuditLog {

    static final int USER_AGENT_MAX_LENGTH = 255;

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    /** Null when nobody is authenticated, for example on a failed login. */
    @Column(updatable = false)
    private UUID actorId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 50)
    private AuditAction action;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 50)
    private AuditResourceType resourceType;

    @Column(updatable = false)
    private UUID resourceId;

    @Column(updatable = false, length = 45)
    private String ip;

    @Column(updatable = false, length = USER_AGENT_MAX_LENGTH)
    private String userAgent;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    protected AuditLog() {
        // Required by JPA
    }

    public AuditLog(
            UUID actorId,
            AuditAction action,
            AuditResourceType resourceType,
            UUID resourceId,
            String ip,
            String userAgent,
            Instant createdAt) {
        this.actorId = actorId;
        this.action = action;
        this.resourceType = resourceType;
        this.resourceId = resourceId;
        this.ip = ip;
        this.userAgent = truncate(userAgent);
        this.createdAt = createdAt;
    }

    /** The header is client-controlled; an oversized value must not make the audited request fail. */
    private static String truncate(String userAgent) {
        if (userAgent == null || userAgent.length() <= USER_AGENT_MAX_LENGTH) {
            return userAgent;
        }
        return userAgent.substring(0, USER_AGENT_MAX_LENGTH);
    }

    public UUID getId() {
        return id;
    }

    public UUID getActorId() {
        return actorId;
    }

    public AuditAction getAction() {
        return action;
    }

    public AuditResourceType getResourceType() {
        return resourceType;
    }

    public UUID getResourceId() {
        return resourceId;
    }

    public String getIp() {
        return ip;
    }

    public String getUserAgent() {
        return userAgent;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
