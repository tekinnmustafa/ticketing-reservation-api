# 1. Prevent overselling with a row lock on the event

## Context

Two customers ask for the last seat at the same moment. Both transactions count one free seat, and both sell it. A transaction alone does not prevent this; something has to put the two in an order.

## Decision

A reservation locks its event first (`SELECT ... FOR UPDATE`), then counts the occupied seats, and only then saves.

- **The rule:** whatever raises the number of occupied seats or lowers the capacity must hold the lock of the event. Reducing the capacity in `PUT /api/events/{id}` oversells just like an unprotected reservation, so it takes the same lock.
- The optional seat limit per customer is checked under the same lock, so simultaneous requests of one customer cannot exceed it.
- Confirming and cancelling only lock the reservation. A confirmed seat was already occupied, and a cancelled one only makes room.
- The isolation level is `READ_COMMITTED`, stated explicitly. With `REPEATABLE_READ`, a transaction that waited for the lock would still count the seats as they were before the wait. The application refuses to join a transaction with a different level.

## Alternatives

- **Optimistic locking:** for a popular event nearly all requests would collide and have to be repeated, exactly when the load is highest.
- **A counter of occupied seats:** faster for events with [very many reservations](../performance-tests.md#a-very-large-event), but a second source of truth that can drift away from them. This is the next step if summing up becomes too slow. It would need its own table: as a field of `Event`, every sale would also increase the `version`, and the organizer could hardly save a change during a sale.
- **`synchronized`:** only works while there is a single instance.

## Consequences

Reservations for the same event run one after the other; different events have different locks. They do share the database connections, so a rush on one event slows down other requests as well ([measured](../performance-tests.md)). Waiting is limited to 10 seconds, after which the client gets a 503 with `Retry-After`.

On PostgreSQL, 50 parallel requests for 10 seats sell exactly 10. In a trial without the lock they sold up to 18, and with the lock but `REPEATABLE_READ` 19.
