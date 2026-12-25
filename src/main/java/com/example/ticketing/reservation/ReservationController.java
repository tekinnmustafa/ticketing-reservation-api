package com.example.ticketing.reservation;

import com.example.ticketing.common.ratelimit.RateLimitPolicy;
import com.example.ticketing.common.ratelimit.RateLimited;
import com.example.ticketing.common.security.CurrentUser;
import com.example.ticketing.common.security.CustomerOrAdmin;
import com.example.ticketing.common.web.PageQuery;
import com.example.ticketing.common.web.PageResponse;
import com.example.ticketing.idempotency.IdempotencyExecutor;
import com.example.ticketing.idempotency.IdempotentRequest;
import com.example.ticketing.idempotency.IdempotentResult;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
@Tag(name = "Reservations")
@CustomerOrAdmin
public class ReservationController {

    private static final String REPLAYED = "Idempotent-Replayed";
    private static final String RESERVE = "POST /api/events/{eventId}/reservations";

    private final ReservationService reservationService;
    private final IdempotencyExecutor idempotency;

    public ReservationController(ReservationService reservationService, IdempotencyExecutor idempotency) {
        this.reservationService = reservationService;
        this.idempotency = idempotency;
    }

    @Operation(
            summary = "Reserves seats; they are released again if the reservation is not confirmed in time",
            description = "Repeating the request with the same `Idempotency-Key` returns the first response instead of "
                    + "reserving again. Using the key for a different request is an error.")
    @ApiResponse(
            responseCode = "201",
            description = "Reserved",
            headers = @Header(name = REPLAYED, description = "`true` if this is the response to an earlier request"),
            useReturnTypeSchema = true)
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
                .header(REPLAYED, String.valueOf(result.replayed()))
                .body(result.body());
    }

    @Operation(
            operationId = "getReservation",
            summary = "Returns a reservation of the caller, or any reservation for admins")
    @GetMapping("/reservations/{id}")
    public ReservationResponse get(@PathVariable UUID id, CurrentUser user) {
        return reservationService.get(id, user);
    }

    @Operation(
            operationId = "listReservations",
            summary = "Lists reservations, newest first; customers only get their own")
    @GetMapping("/reservations")
    public PageResponse<ReservationResponse> list(@ParameterObject @Valid PageQuery page, CurrentUser user) {
        return reservationService.list(page, user);
    }

    @Operation(summary = "Confirms a pending reservation; repeating it changes nothing")
    @PostMapping("/reservations/{id}/confirm")
    public ReservationResponse confirm(@PathVariable UUID id, CurrentUser user) {
        return reservationService.confirm(id, user);
    }

    @Operation(summary = "Cancels a reservation and frees its seats; repeating it changes nothing")
    @PostMapping("/reservations/{id}/cancel")
    public ReservationResponse cancel(@PathVariable UUID id, CurrentUser user) {
        return reservationService.cancel(id, user);
    }

    /** Includes the event: reusing a key for another event is a mistake that must not go unnoticed. */
    private record ReservePayload(UUID eventId, CreateReservationRequest request) {}
}
