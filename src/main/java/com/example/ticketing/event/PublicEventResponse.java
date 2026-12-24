package com.example.ticketing.event;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;

/** What anonymous visitors see. Leaves out internal fields such as the owner. */
public record PublicEventResponse(
        UUID id,
        String title,
        String venue,
        Instant startsAt,
        Instant endsAt,
        int capacity,
        @Schema(description = "Seats that one customer can occupy; absent if there is no limit")
                @JsonInclude(JsonInclude.Include.NON_NULL)
                Integer maxSeatsPerCustomer) {

    static PublicEventResponse from(Event event) {
        return new PublicEventResponse(
                event.getId(),
                event.getTitle(),
                event.getVenue(),
                event.getStartsAt(),
                event.getEndsAt(),
                event.getCapacity(),
                event.getMaxSeatsPerCustomer());
    }
}
