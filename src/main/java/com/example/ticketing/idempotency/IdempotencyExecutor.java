package com.example.ticketing.idempotency;

import com.example.ticketing.common.error.ErrorCode;
import com.example.ticketing.common.error.UnprocessableException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Optional;
import java.util.function.Supplier;
import org.hibernate.exception.ConstraintViolationException;
import org.hibernate.exception.ConstraintViolationException.ConstraintKind;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/**
 * Executes an action at most once per idempotency key and answers repetitions with the first response.
 *
 * <p>The key, the effects of the action and its response are saved in one transaction, so there is never a key without
 * a result or a result without a key. Of several simultaneous requests with the same key, the unique constraint lets
 * one through. The others wait in their insert until it has finished, then fail and read its response.
 *
 * <p>Failed actions are rolled back together with their key. The client can retry them with the same key.
 */
@Component
public class IdempotencyExecutor {

    private final IdempotencyKeyRepository keys;
    private final IdempotencyProperties properties;
    private final TransactionTemplate transaction;
    private final JsonMapper jsonMapper;
    private final Clock clock;

    public IdempotencyExecutor(
            IdempotencyKeyRepository keys,
            IdempotencyProperties properties,
            PlatformTransactionManager transactionManager,
            JsonMapper jsonMapper,
            Clock clock) {
        this.keys = keys;
        this.properties = properties;
        this.transaction = new TransactionTemplate(transactionManager);
        this.transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        this.jsonMapper = jsonMapper;
        this.clock = clock;
    }

    /**
     * Deliberately not transactional itself. After a duplicate key the transaction is unusable, so the earlier response
     * has to be read outside of it. Running one after the other also needs only one database connection at a time.
     *
     * @param httpStatus the status to answer with if the action succeeds
     */
    public <T> IdempotentResult<T> execute(
            IdempotentRequest request, int httpStatus, Class<T> responseType, Supplier<T> action) {
        String requestHash = sha256(jsonMapper.writeValueAsString(request.payload()));

        Optional<IdempotentResult<T>> earlier = findEarlierResult(request, requestHash, responseType);
        if (earlier.isPresent()) {
            return earlier.get();
        }
        try {
            T body = transaction.execute(status -> executeAndRemember(request, requestHash, httpStatus, action));
            return new IdempotentResult<>(httpStatus, body, false);
        } catch (KeyTakenException exception) {
            return findEarlierResult(request, requestHash, responseType).orElseThrow(() -> exception);
        }
    }

    private <T> T executeAndRemember(
            IdempotentRequest request, String requestHash, int httpStatus, Supplier<T> action) {
        Instant now = clock.instant();
        keys.deleteExpired(request.userId(), request.endpoint(), request.key(), now);
        IdempotencyKey key = insertKey(new IdempotencyKey(
                request.userId(), request.key(), request.endpoint(), requestHash, now, properties.ttl()));

        T body = action.get();

        String json = jsonMapper.writeValueAsString(body);
        key.complete(httpStatus, json, sha256(json));
        return body;
    }

    /** Flushes at once: the insert has to claim the key before the action runs, not when the transaction ends. */
    private IdempotencyKey insertKey(IdempotencyKey key) {
        try {
            return keys.saveAndFlush(key);
        } catch (DataIntegrityViolationException exception) {
            throw isDuplicate(exception) ? new KeyTakenException(exception) : exception;
        }
    }

    private static boolean isDuplicate(DataIntegrityViolationException exception) {
        return exception.getCause() instanceof ConstraintViolationException violation
                && violation.getKind() == ConstraintKind.UNIQUE;
    }

    private <T> Optional<IdempotentResult<T>> findEarlierResult(
            IdempotentRequest request, String requestHash, Class<T> responseType) {
        return keys.findActive(request.userId(), request.endpoint(), request.key(), clock.instant())
                .map(key -> {
                    if (!key.matches(requestHash)) {
                        throw new UnprocessableException(
                                ErrorCode.IDEMPOTENCY_KEY_REUSED,
                                "This Idempotency-Key was already used for a different request");
                    }
                    T body = jsonMapper.readValue(key.getResponseBody(), responseType);
                    return new IdempotentResult<>(key.getResponseStatus(), body, true);
                });
    }

    private static String sha256(String text) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("Every Java platform must support SHA-256", exception);
        }
    }

    /**
     * Another request holds the key. Extends a lock exception because, should the record of the other request be gone
     * again when it is looked up, the client is asked to try again like after a lock timeout.
     */
    private static final class KeyTakenException extends CannotAcquireLockException {

        KeyTakenException(DataIntegrityViolationException cause) {
            super("Idempotency key is already in use", cause);
        }
    }
}
