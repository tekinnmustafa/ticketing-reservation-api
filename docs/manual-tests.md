# Manual test: selling the last seat

An event must never be oversold, even when many customers want the last seat at the same moment. The automated tests check this inside the application. This test checks it from outside, with parallel HTTP requests, and shows what happens without the lock.

## Preparation

Start the application and log in as in [step 1 of the README](../README.md#a-walk-through-the-api). Then define this function in the same terminal. It needs curl 7.68 or newer.

```bash
race() {
  EVENT=$(curl -s "$API/api/events" -H "Authorization: Bearer $ORGANIZER" -H 'Content-Type: application/json' \
    -d '{"title":"Race","venue":"City Hall","startsAt":"2030-05-01T18:00:00Z","endsAt":"2030-05-01T21:00:00Z","capacity":1}' | field id) || return
  curl -s -o /dev/null -X POST "$API/api/events/$EVENT/publish" -H "Authorization: Bearer $ORGANIZER"
  calls=()
  for n in $(seq "$1"); do
    calls+=(--next -s -o /dev/null -w '%{http_code}\n' "$API/api/events/$EVENT/reservations" -H "Authorization: Bearer $CUSTOMER"
      -H "Idempotency-Key: race-$EVENT-$n" -H 'Content-Type: application/json' -d '{"seats":1}')
  done
  curl -s -Z --parallel-immediate "${calls[@]:1}" | sort | uniq -c
}
```

It publishes a new event with **one seat**, sends the given number of reservations in parallel and counts the status codes. Every request has its own idempotency key. With a shared key they would count as one request, and there would be no race.

## 1. With the lock

```bash
race 20
```

```
   1 201
  19 409
```

One request gets the seat. The others are rejected with `INSUFFICIENT_SEATS`. The result is the same every time.

Three runs per minute are possible. After that the answer is `429`, because every user may send 60 reservations per minute.

## 2. Without the lock

1. In [`EventRepository`](../src/main/java/com/example/ticketing/event/EventRepository.java), comment out `@Lock(LockModeType.PESSIMISTIC_WRITE)`.
2. Restart the application and log in again. The restart has made the old tokens invalid.
3. Run `race 20` again.

```
  10 201
  10 409
```

The only seat was sold ten times. The number can change from run to run, because it depends on the timing:

| | Runs | Seats sold (capacity 1) |
|---|---|---|
| With the lock | 20 | always 1 |
| Without the lock | 20 | 10 in most runs, never fewer than 4 |

**Why:** a reservation first counts the occupied seats and then saves. Without the lock, several requests count before any of them has committed. They all see a free seat, and all of them take it. More than ten are unlikely, because the connection pool lets only ten transactions run at a time.

**Afterwards:** put the annotation back and restart. `git diff` must not show the change any more.

## 3. Watch the lock with a debugger

The first two tests depend on timing. This one does not.

1. Start the application in debug mode.
2. In [`ReservationService.reserve`](../src/main/java/com/example/ticketing/reservation/ReservationService.java), set a breakpoint on the line that calls `reservations.save`. The seats have been counted at this point. The breakpoint must suspend only its own thread (IntelliJ IDEA: right-click it and choose *Suspend: Thread*).
3. Run `race 2` and look at how many threads stop there.

| | Threads at the breakpoint | Answers after resuming |
|---|---|---|
| With the lock | 1, the other one waits for the lock in the database | `201` and `409` |
| Without the lock | 2, both have seen a free seat | `201` twice |

With the lock, resume within 10 seconds. After that the waiting request gives up with a `503`.

## See also

- [ADR 1](adr/0001-prevent-overselling-with-a-row-lock.md) explains why the application uses a row lock.
- [`ReservationConcurrencyTest`](../src/test/java/com/example/ticketing/reservation/ReservationConcurrencyTest.java) is the automated version of this test.
