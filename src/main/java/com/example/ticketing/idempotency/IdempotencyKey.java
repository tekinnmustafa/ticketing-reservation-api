package com.example.ticketing.idempotency;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/** Remembers the response of a request, so that a retry with the same key gets it back unchanged. */
@Entity
@Table(name = "idempotency_keys")
public class IdempotencyKey {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false, updatable = false)
    private UUID userId;

    @Column(name = "idem_key", nullable = false, updatable = false)
    private String key;

    @Column(nullable = false, updatable = false, length = 200)
    private String endpoint;

    @Column(nullable = false, updatable = false, length = 64)
    private String requestHash;

    @Column(length = 64)
    private String responseHash;

    private Integer responseStatus;

    @Column(length = 4000)
    private String responseBody;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private IdempotencyStatus status;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @Column(nullable = false, updatable = false)
    private Instant expiresAt;

    protected IdempotencyKey() {
        // Required by JPA
    }

    public IdempotencyKey(
            UUID userId, String key, String endpoint, String requestHash, Instant createdAt, Duration ttl) {
        this.userId = userId;
        this.key = key;
        this.endpoint = endpoint;
        this.requestHash = requestHash;
        this.createdAt = createdAt;
        this.expiresAt = createdAt.plus(ttl);
        this.status = IdempotencyStatus.IN_PROGRESS;
    }

    public void complete(int httpStatus, String body, String bodyHash) {
        this.responseStatus = httpStatus;
        this.responseBody = body;
        this.responseHash = bodyHash;
        this.status = IdempotencyStatus.COMPLETED;
    }

    public boolean matches(String otherRequestHash) {
        return requestHash.equals(otherRequestHash);
    }

    public boolean isExpired(Instant now) {
        return !expiresAt.isAfter(now);
    }

    public UUID getId() {
        return id;
    }

    public UUID getUserId() {
        return userId;
    }

    public String getKey() {
        return key;
    }

    public String getEndpoint() {
        return endpoint;
    }

    public String getRequestHash() {
        return requestHash;
    }

    public String getResponseHash() {
        return responseHash;
    }

    public Integer getResponseStatus() {
        return responseStatus;
    }

    public String getResponseBody() {
        return responseBody;
    }

    public IdempotencyStatus getStatus() {
        return status;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }
}
