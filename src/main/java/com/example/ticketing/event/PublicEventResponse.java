package com.example.ticketing.event;

import java.time.Instant;
import java.util.UUID;

/** What anonymous visitors see. Leaves out internal fields such as the owner. */
public record PublicEventResponse(
        UUID id, String title, String venue, Instant startsAt, Instant endsAt, int capacity) {

    static PublicEventResponse from(Event event) {
        return new PublicEventResponse(
                event.getId(),
                event.getTitle(),
                event.getVenue(),
                event.getStartsAt(),
                event.getEndsAt(),
                event.getCapacity());
    }
}
