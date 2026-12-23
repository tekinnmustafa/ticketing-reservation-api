package com.example.ticketing.idempotency;

import java.util.UUID;

/**
 * @param userId keys of different users never collide, and nobody can read a foreign response by guessing a key
 * @param key chosen by the client, one per intended operation
 * @param endpoint the operation, so that one key can be used independently for different operations
 * @param payload everything that defines the request, including path variables; must be serializable to JSON
 */
public record IdempotentRequest(UUID userId, String key, String endpoint, Object payload) {}
