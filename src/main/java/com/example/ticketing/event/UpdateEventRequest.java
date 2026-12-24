package com.example.ticketing.event;

import com.example.ticketing.common.validation.FourDigitYear;
import com.example.ticketing.common.validation.NoNullCharacter;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.time.Instant;

/** @param version the version the client last read; the update is rejected if the event has changed since then */
public record UpdateEventRequest(
        @NotBlank @Size(max = 200) @NoNullCharacter String title,
        @NotBlank @Size(max = 200) @NoNullCharacter String venue,
        @NotNull @Future @FourDigitYear Instant startsAt,
        @NotNull @FourDigitYear Instant endsAt,
        @NotNull @Positive Integer capacity,
        @Schema(description = "Seats that one customer can occupy, at most the capacity; no limit if left out")
                @Positive
                Integer maxSeatsPerCustomer,
        @NotNull Long version)
        implements EventPeriod, EventSeats {}
