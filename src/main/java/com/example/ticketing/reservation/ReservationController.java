package com.example.ticketing.reservation;

import com.example.ticketing.common.ratelimit.RateLimitPolicy;
import com.example.ticketing.common.ratelimit.RateLimited;
import com.example.ticketing.common.security.CurrentUser;
import com.example.ticketing.common.security.CustomerOrAdmin;
import com.example.ticketing.idempotency.IdempotencyExecutor;
import com.example.ticketing.idempotency.IdempotentRequest;
import com.example.ticketing.idempotency.IdempotentResult;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
@CustomerOrAdmin
public class ReservationController {

    private static final String RESERVE = "POST /api/events/{eventId}/reservations";

    private final ReservationService reservationService;
    private final IdempotencyExecutor idempotency;

    public ReservationController(ReservationService reservationService, IdempotencyExecutor idempotency) {
        this.reservationService = reservationService;
        this.idempotency = idempotency;
    }

    /** Repeating the request with the same key returns the first response instead of reserving again. */
    @PostMapping("/events/{eventId}/reservations")
    @RateLimited(RateLimitPolicy.RESERVATION)
    public ResponseEntity<ReservationResponse> reserve(
            @PathVariable UUID eventId,
            @RequestHeader("Idempotency-Key") @NotBlank @Size(max = 255) String idempotencyKey,
            @Valid @RequestBody CreateReservationRequest request,
            CurrentUser user) {
        IdempotentResult<ReservationResponse> result = idempotency.execute(
                new IdempotentRequest(user.id(), idempotencyKey, RESERVE, new ReservePayload(eventId, request)),
                HttpStatus.CREATED.value(),
                ReservationResponse.class,
                () -> reservationService.reserve(eventId, request, user));
        return ResponseEntity.status(result.httpStatus())
                .header("Idempotent-Replayed", String.valueOf(result.replayed()))
                .body(result.body());
    }

    @PostMapping("/reservations/{id}/confirm")
    public ReservationResponse confirm(@PathVariable UUID id, CurrentUser user) {
        return reservationService.confirm(id, user);
    }

    @PostMapping("/reservations/{id}/cancel")
    public ReservationResponse cancel(@PathVariable UUID id, CurrentUser user) {
        return reservationService.cancel(id, user);
    }

    /** Includes the event: reusing a key for another event is a mistake that must not go unnoticed. */
    private record ReservePayload(UUID eventId, CreateReservationRequest request) {}
}
