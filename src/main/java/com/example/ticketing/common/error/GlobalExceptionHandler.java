package com.example.ticketing.common.error;

import com.example.ticketing.common.ratelimit.RateLimitExceededException;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.List;
import java.util.Map;
import org.hibernate.JDBCException;
import org.hibernate.TransactionException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.MethodParameter;
import org.springframework.core.NestedRuntimeException;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.orm.jpa.JpaSystemException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.firewall.RequestRejectedException;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.validation.FieldError;
import org.springframework.validation.ObjectError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/** The single place where exceptions become HTTP responses. */
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final String ERROR_METRIC = "ticketing.errors";

    /** The SQL states with which PostgreSQL closes connections, for example 57P01 when it is being shut down. */
    private static final String CLOSED_BY_POSTGRES = "57P";

    private static final Logger LOG = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    private final MeterRegistry meters;

    public GlobalExceptionHandler(MeterRegistry meters) {
        this.meters = meters;
    }

    @ExceptionHandler
    ProblemDetail handleDomainException(DomainException exception) {
        HttpStatus status =
                switch (exception) {
                    case NotFoundException ignored -> HttpStatus.NOT_FOUND;
                    case ConflictException ignored -> HttpStatus.CONFLICT;
                    case UnauthorizedException ignored -> HttpStatus.UNAUTHORIZED;
                    case ForbiddenException ignored -> HttpStatus.FORBIDDEN;
                    case UnprocessableException ignored -> HttpStatus.UNPROCESSABLE_CONTENT;
                };
        return countedProblem(status, exception.getCode(), exception.getMessage());
    }

    @ExceptionHandler
    ProblemDetail handleAuthenticationException(AuthenticationException exception) {
        return countedProblem(
                HttpStatus.UNAUTHORIZED, ErrorCode.UNAUTHENTICATED, "A valid access token is required");
    }

    /** Without this method, {@link #handleUnexpectedException} would turn a denied {@code @PreAuthorize} into a 500. */
    @ExceptionHandler
    ProblemDetail handleAccessDeniedException(AccessDeniedException exception) {
        return countedProblem(
                HttpStatus.FORBIDDEN, ErrorCode.ACCESS_DENIED, "You are not allowed to perform this action");
    }

    /** The firewall of Spring Security checks a header when it is read, which can be as late as in a controller. */
    @ExceptionHandler
    ProblemDetail handleRequestRejected(RequestRejectedException exception) {
        return countedProblem(
                HttpStatus.BAD_REQUEST, ErrorCode.INVALID_REQUEST, "A header contains characters that are not allowed");
    }

    /**
     * The database gave up waiting for a lock or broke a deadlock. The transaction was rolled back, so nothing was
     * saved and the client can simply try again.
     */
    @ExceptionHandler
    ResponseEntity<ProblemDetail> handleConcurrencyFailure(ConcurrencyFailureException exception) {
        LOG.warn("Request gave up because of concurrent changes: {}", exception.getMessage());
        return temporarilyUnavailable(1, "Too many simultaneous changes; please try again");
    }

    /**
     * The database cannot be reached, or all connections stayed in use for too long. If the connection broke during a
     * commit, nobody knows whether the change was saved. That is why reservations have an idempotency key.
     */
    @ExceptionHandler({DataAccessResourceFailureException.class, CannotCreateTransactionException.class})
    ResponseEntity<ProblemDetail> handleDatabaseUnavailable(NestedRuntimeException exception) {
        // Without the stack trace: during an outage, every request ends up here.
        LOG.error("Database unavailable: {}", exception.getMostSpecificCause().getMessage());
        return temporarilyUnavailable(5, "The service is temporarily unavailable; please try again");
    }

    /** Database errors that Spring does not translate any further. A lost connection can be one of them. */
    @ExceptionHandler
    ResponseEntity<ProblemDetail> handleJpaSystemException(JpaSystemException exception) {
        return isConnectionLost(exception.getCause())
                ? handleDatabaseUnavailable(exception)
                : ResponseEntity.internalServerError().body(handleUnexpectedException(exception));
    }

    /** When a connection breaks, the rollback fails as well, and often only the failed rollback is reported. */
    private static boolean isConnectionLost(Throwable cause) {
        String sqlState = cause instanceof JDBCException failure ? failure.getSQLState() : null;
        return cause instanceof TransactionException || (sqlState != null && sqlState.startsWith(CLOSED_BY_POSTGRES));
    }

    @ExceptionHandler
    ResponseEntity<ProblemDetail> handleRateLimitExceeded(RateLimitExceededException exception) {
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header(HttpHeaders.RETRY_AFTER, String.valueOf(exception.getRetryAfterSeconds()))
                .body(countedProblem(
                        HttpStatus.TOO_MANY_REQUESTS,
                        ErrorCode.RATE_LIMIT_EXCEEDED,
                        "Too many requests; please slow down"));
    }

    /** Logs the cause but never exposes it: internal messages can leak SQL, class names or data. */
    @ExceptionHandler
    ProblemDetail handleUnexpectedException(Exception exception) {
        LOG.error("Unhandled exception", exception);
        return countedProblem(
                HttpStatus.INTERNAL_SERVER_ERROR, ErrorCode.INTERNAL_ERROR, "An unexpected error occurred");
    }

    /** Rejected {@code @Valid @RequestBody} objects. */
    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException exception,
            HttpHeaders headers,
            HttpStatusCode status,
            WebRequest request) {
        List<FieldViolation> violations = exception.getBindingResult().getAllErrors().stream()
                .map(GlobalExceptionHandler::toViolation)
                .toList();
        return handleExceptionInternal(exception, validationProblem(status, violations), headers, status, request);
    }

    /** Rejected constraints on individual parameters, such as {@code @RequestParam @Max(100) int size}. */
    @Override
    protected ResponseEntity<Object> handleHandlerMethodValidationException(
            HandlerMethodValidationException exception,
            HttpHeaders headers,
            HttpStatusCode status,
            WebRequest request) {
        List<FieldViolation> violations = exception.getParameterValidationResults().stream()
                .flatMap(result -> result.getResolvableErrors().stream()
                        .map(error -> new FieldViolation(
                                error instanceof FieldError fieldError
                                        ? fieldError.getField()
                                        : nameOf(result.getMethodParameter()),
                                error.getDefaultMessage())))
                .toList();
        return handleExceptionInternal(exception, validationProblem(status, violations), headers, status, request);
    }

    /** Every exception Spring MVC handles itself passes through here, so it also gets a {@code code}. */
    @Override
    protected ResponseEntity<Object> createResponseEntity(
            Object body, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        if (body instanceof ProblemDetail problem) {
            Map<String, Object> properties = problem.getProperties();
            if (properties == null || !properties.containsKey(ApiProblem.CODE)) {
                ErrorCode code = defaultCodeFor(status);
                problem.setProperty(ApiProblem.CODE, code);
                count(code);
            }
        }
        return super.createResponseEntity(body, headers, status, request);
    }

    private ResponseEntity<ProblemDetail> temporarilyUnavailable(int retryAfterSeconds, String detail) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .header(HttpHeaders.RETRY_AFTER, String.valueOf(retryAfterSeconds))
                .body(countedProblem(
                        HttpStatus.SERVICE_UNAVAILABLE, ErrorCode.TEMPORARILY_UNAVAILABLE, detail));
    }

    private ProblemDetail countedProblem(HttpStatusCode status, ErrorCode code, String detail) {
        count(code);
        return ApiProblem.of(status, code, detail);
    }

    /** The HTTP metrics only know the status; the code tells a sold-out event from an outdated version. */
    private void count(ErrorCode code) {
        meters.counter(ERROR_METRIC, "code", code.name()).increment();
    }

    /** Clients know a header by its own name, not by the name of the Java parameter. */
    private static String nameOf(MethodParameter parameter) {
        RequestHeader header = parameter.getParameterAnnotation(RequestHeader.class);
        return header == null || header.name().isEmpty() ? parameter.getParameterName() : header.name();
    }

    private static FieldViolation toViolation(ObjectError error) {
        if (error instanceof FieldError fieldError) {
            // For text that is not a number, for example, Spring's message would expose Java class names.
            String message = fieldError.isBindingFailure() ? "has an invalid format" : fieldError.getDefaultMessage();
            return new FieldViolation(fieldError.getField(), message);
        }
        return new FieldViolation(error.getObjectName(), error.getDefaultMessage());
    }

    private ProblemDetail validationProblem(HttpStatusCode status, List<FieldViolation> violations) {
        ProblemDetail problem = countedProblem(
                status, ErrorCode.VALIDATION_FAILED, "One or more values in the request are invalid");
        problem.setProperty(ApiProblem.ERRORS, violations);
        return problem;
    }

    private static ErrorCode defaultCodeFor(HttpStatusCode status) {
        if (status.isSameCodeAs(HttpStatus.NOT_FOUND)) {
            return ErrorCode.RESOURCE_NOT_FOUND;
        }
        return status.is4xxClientError() ? ErrorCode.INVALID_REQUEST : ErrorCode.INTERNAL_ERROR;
    }
}
