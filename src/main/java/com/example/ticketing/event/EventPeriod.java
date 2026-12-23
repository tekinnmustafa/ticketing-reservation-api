package com.example.ticketing.event;

import java.time.Instant;

/** Implemented by requests that contain a start and an end, which are then validated together. */
@EndsAfterStart
interface EventPeriod {

    Instant startsAt();

    Instant endsAt();
}
