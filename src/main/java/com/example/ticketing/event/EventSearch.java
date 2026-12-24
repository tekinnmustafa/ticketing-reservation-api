package com.example.ticketing.event;

import com.example.ticketing.common.validation.FourDigitYear;
import com.example.ticketing.common.validation.NoNullCharacter;
import jakarta.validation.constraints.Size;
import java.time.Instant;

/**
 * The query parameters of the public search, all of them optional.
 *
 * @param from earliest start of the event, inclusive
 * @param to latest start of the event, inclusive
 * @param q text in title or venue
 */
@FromNotAfterTo
public record EventSearch(
        @FourDigitYear Instant from,
        @FourDigitYear Instant to,
        @Size(max = 100) @NoNullCharacter String q) {}
