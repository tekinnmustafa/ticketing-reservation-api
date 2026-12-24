package com.example.ticketing.event;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;

public record EventResponse(
        UUID id,
        UUID ownerId,
        String title,
        String venue,
        Instant startsAt,
        Instant endsAt,
        int capacity,
        @Schema(description = "Seats that one customer can occupy; absent if there is no limit")
                @JsonInclude(JsonInclude.Include.NON_NULL)
                Integer maxSeatsPerCustomer,
        boolean published,
        long version) {

    static EventResponse from(Event event) {
        return new EventResponse(
                event.getId(),
                event.getOwnerId(),
                event.getTitle(),
                event.getVenue(),
                event.getStartsAt(),
                event.getEndsAt(),
                event.getCapacity(),
                event.getMaxSeatsPerCustomer(),
                event.isPublished(),
                event.getVersion());
    }
}
