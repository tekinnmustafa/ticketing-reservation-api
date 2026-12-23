package com.example.ticketing.common.ratelimit;

/** Which limit applies, and what it is counted by. */
public enum RateLimitPolicy {
    /** Counted by IP address, because the caller is not known yet. Slows down guessing passwords. */
    AUTHENTICATION,

    /** Counted by user, so that customers behind one shared address do not block each other. */
    RESERVATION
}
