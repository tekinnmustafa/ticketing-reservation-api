# 4. Pending reservations hold their seats for 15 minutes

## Context

The case leaves open whether a `PENDING` reservation occupies seats. If it does not, 50 customers can get a pending reservation for 10 seats, and 40 of them fail when they confirm. If it does, abandoned reservations block an event forever.

## Decision

`PENDING` occupies seats, and a scheduled job cancels reservations that were not confirmed within 15 minutes.

Seats stay occupied until the job has really changed the status. Leaving overdue reservations out of the count would be simpler, but then a reservation could be confirmed at the same moment in which its seats are sold to somebody else.

## Consequences

- Seats may be released up to a minute late, because the job runs once a minute.
- Several instances can run the job at the same time: rows that another instance is working on are skipped (`SKIP LOCKED`).
