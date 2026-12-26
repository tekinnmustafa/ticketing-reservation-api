# Manual tests

The automated tests cover everything below. These tests show the same from outside, with real HTTP requests that arrive in parallel. The simpler steps, such as roles, the login limit and using a refresh token twice, are in the [README](../README.md#a-walk-through-the-api).

| Test | What could go wrong | What prevents it |
|---|---|---|
| [1. The last seat](#1-the-last-seat) | One seat is sold to several customers | Row lock on the event |
| [2. A smaller capacity](#2-a-smaller-capacity-while-seats-are-sold) | The capacity drops below the seats sold at the same moment | The same lock |
| [3. The limit per customer](#3-the-limit-per-customer) | A customer gets around the limit with parallel requests | The same lock |
| [4. Repeated requests](#4-repeated-requests) | A retry reserves a second time | `Idempotency-Key` with a unique constraint |
| [5. Confirm against cancel](#5-confirm-against-cancel) | A cancelled reservation comes back to life | Row lock on the reservation |
| [6. Two edits of one event](#6-two-edits-of-one-event) | One change silently overwrites the other | `version` in the request |
| [7. Unconfirmed reservations](#7-unconfirmed-reservations) | Seats stay blocked forever | Expiry after 15 minutes |
| [8. A copied refresh token](#8-a-copied-refresh-token) | A thief and the user both keep a session | Every refresh token works once |
| [9. Forged and foreign access](#9-forged-and-foreign-access) | Somebody uses rights they do not have | Signature, token type and ownership checks |
| [10. A rush on one event](#10-a-rush-on-one-event) | Too many seats are sold under load, or everything becomes slow | The row lock keeps the result correct; the speed has a limit |

## Preparation

Start the application and log in as in [step 1 of the README](../README.md#a-walk-through-the-api). Then define these functions in the same terminal. They need curl 7.68 or newer.

```bash
calls=()
call() { curl -s -w ' [%{http_code}]\n' "$API/api$1" -H "Authorization: Bearer $2" -H 'Content-Type: application/json' "${@:3}"; }
add() { calls+=(--next -s -o /dev/null -w "$1 %{http_code}\n" "$API/api$2" -H "Authorization: Bearer $3" -H 'Content-Type: application/json' "${@:4}"); }
fire() { curl -s -Z --parallel-immediate "${calls[@]:1}" | sort | uniq -c; calls=(); }

event_json() { echo "{\"title\":\"$1\",\"venue\":\"City Hall\",\"startsAt\":\"2030-05-01T18:00:00Z\",\"endsAt\":\"2030-05-01T21:00:00Z\",$2}"; }
new_event() {
  EVENT=$(call /events "$ORGANIZER" -d "$(event_json Test "$1")" | field id) || return
  VERSION=$(call "/events/$EVENT/publish" "$ORGANIZER" -X POST | field version)
}
book() { call "/events/$EVENT/reservations" "$CUSTOMER" -H "Idempotency-Key: $1" -d "{\"seats\":$2}"; }
add_bookings() {
  for n in $(seq "$1"); do
    add reserve "/events/$EVENT/reservations" "$CUSTOMER" -H "Idempotency-Key: $EVENT-$n" -d '{"seats":1}'
  done
}
race() { new_event '"capacity":1' && add_bookings "$1" && fire; }
```

- `call` sends one request and prints the answer with its status code.
- `add` puts a request on a list. `fire` sends the whole list in parallel and counts the status codes.
- `new_event` creates and publishes an event, `book` reserves seats with a given idempotency key.
- `add_bookings` adds reservations of one seat, each with its own key. With a shared key they would count as one request, and there would be no race.

Every user may send 60 reservations per minute. If a test prints `429`, wait a minute and repeat it, or start the application with the environment variable `APP_RATE_LIMIT_RESERVATION_REQUESTS=1000`. If a test unexpectedly prints `401`, log in again, because access tokens are valid for 15 minutes.

## 1. The last seat

```bash
race 20
```

```
   1 reserve 201
  19 reserve 409
```

Twenty requests for one seat: one gets it, the others are rejected with `INSUFFICIENT_SEATS`. The result is the same every time.

### Without the lock

1. In [`EventRepository`](../src/main/java/com/example/ticketing/event/EventRepository.java), comment out `@Lock(LockModeType.PESSIMISTIC_WRITE)`.
2. Restart the application and log in again. The restart has made the old tokens invalid.
3. Run `race 20` again.

```
  10 reserve 201
  10 reserve 409
```

The only seat was sold ten times. The number can change from run to run, because it depends on the timing:

| | Runs | Seats sold (capacity 1) |
|---|---|---|
| With the lock | 20 | always 1 |
| Without the lock | 20 | 10 in most runs, never fewer than 4 |

**Why:** a reservation first counts the occupied seats and then saves. Without the lock, several requests count before any of them has committed. They all see a free seat, and all of them take it. More than ten are unlikely, because the connection pool lets only ten transactions run at a time.

Tests 2 and 3 depend on the same lock, so they are worth repeating now. **Afterwards**, put the annotation back and restart. `git diff` must not show the change any more. The [last section](#without-the-protection) lists what else can be switched off this way.

### Watch the lock with a debugger

The tests above depend on timing. This one does not.

1. Start the application in debug mode.
2. In [`ReservationService.reserve`](../src/main/java/com/example/ticketing/reservation/ReservationService.java), set a breakpoint on the line that calls `reservations.save`. The seats have been counted at this point. The breakpoint must suspend only its own thread (IntelliJ IDEA: right-click it and choose *Suspend: Thread*).
3. Run `race 2` and look at how many threads stop there.

| | Threads at the breakpoint | Answers after resuming |
|---|---|---|
| With the lock | 1, the other one waits for the lock in the database | `201` and `409` |
| Without the lock | 2, both have seen a free seat | `201` twice |

With the lock, resume within 10 seconds. After that the waiting request gives up with a `503`.

## 2. A smaller capacity while seats are sold

The organizer lowers the capacity from 10 to 5 while ten customers reserve.

```bash
new_event '"capacity":10'
add_bookings 5
add 'capacity 5' "/events/$EVENT" "$ORGANIZER" -X PUT -d "$(event_json Test "\"capacity\":5,\"version\":$VERSION")"
for n in $(seq 6 10); do
  add reserve "/events/$EVENT/reservations" "$CUSTOMER" -H "Idempotency-Key: $EVENT-$n" -d '{"seats":1}'
done
fire
```

Two results are correct. The first is the usual one, because the change is in the middle of the list:

| `capacity 5` | `reserve` | Meaning |
|---|---|---|
| `200` | 5 × `201`, 5 × `409` | The capacity was lowered in time, and only five seats were sold |
| `409` | 10 × `201` | More than five seats were already taken, so the capacity stays at 10 |

A `200` together with more than five `201` is an oversold event.

## 3. The limit per customer

One customer may take four seats and sends 20 requests at once.

```bash
new_event '"capacity":50,"maxSeatsPerCustomer":4'
add_bookings 20
fire
```

```
   4 reserve 201
  16 reserve 409
```

## 4. Repeated requests

The same request arrives 20 times at once, for example because an impatient client keeps retrying.

```bash
new_event '"capacity":10'
for n in $(seq 20); do
  add reserve "/events/$EVENT/reservations" "$CUSTOMER" -H "Idempotency-Key: same-$EVENT" -d '{"seats":1}'
done
fire
book "all-$EVENT" 10
```

```
  20 reserve 201
{... "detail":"Not enough free seats: 9 left" ...} [409]
```

Every request is told that it succeeded, but nine of ten seats are still free: all 20 answers describe the same reservation.

**The same key for a different request** is a mistake of the client, and is not answered with the old response:

```bash
book "same-$EVENT" 2
```

This is a `422` with the code `IDEMPOTENCY_KEY_REUSED`.

**A failed request does not use up its key.** The seat is taken, then it becomes free, and the same request succeeds:

```bash
new_event '"capacity":1'
RESERVATION=$(book "first-$EVENT" 1 | field id)
book "second-$EVENT" 1
call "/reservations/$RESERVATION/cancel" "$CUSTOMER" -X POST
book "second-$EVENT" 1
```

The second reservation is a `409` at first and a `201` after the cancellation.

## 5. Confirm against cancel

```bash
new_event '"capacity":1'
RESERVATION=$(book "first-$EVENT" 1 | field id)
add confirm "/reservations/$RESERVATION/confirm" "$CUSTOMER" -X POST
add cancel "/reservations/$RESERVATION/cancel" "$CUSTOMER" -X POST
fire
call "/reservations/$RESERVATION/confirm" "$CUSTOMER" -X POST
```

`cancel` is always a `200`. `confirm` is a `200` if it came first and a `409` otherwise. The last line must always be a `409`: whoever was told that the reservation is cancelled can rely on it, and the seat can be sold again.

## 6. Two edits of one event

Two people have opened the same version of an event and save different titles.

```bash
new_event '"capacity":10'
add 'title A' "/events/$EVENT" "$ORGANIZER" -X PUT -d "$(event_json A "\"capacity\":10,\"version\":$VERSION")"
add 'title B' "/events/$EVENT" "$ORGANIZER" -X PUT -d "$(event_json B "\"capacity\":10,\"version\":$VERSION")"
fire
call "/events/$EVENT" "$ORGANIZER"
```

One is a `200`, the other a `409` with the code `VERSION_CONFLICT`. The event has the title of the one that succeeded. The other person has to load the event again and sees the change before overwriting it.

## 7. Unconfirmed reservations

Nobody wants to wait 15 minutes, so start the application with shorter times, then log in again. In an IDE, set the two variables in the run configuration.

```bash
APP_RESERVATION_PENDING_TTL=20s APP_RESERVATION_EXPIRY_CHECK_INTERVAL=5s ./mvnw spring-boot:run
```

```bash
new_event '"capacity":1'
RESERVATION=$(book "slow-$EVENT" 1 | field id)
book "waiting-$EVENT" 1
sleep 30
call "/reservations/$RESERVATION/confirm" "$CUSTOMER" -X POST
book "waiting-$EVENT" 1
```

1. The only seat is held by the first reservation, so the second one is a `409`.
2. After 30 seconds, confirming the first one is a `409` as well: it was too late.
3. The seat is free again, and the second one gets a `201`.

## 8. A copied refresh token

A stolen refresh token is used by several clients at once. Logins and refreshes together are limited to 10 per minute and address, so wait a minute if you have just logged in several times.

```bash
REFRESH=$(login customer@example.com 'Customer-Demo-1' | field refreshToken)
for n in $(seq 5); do
  add refresh /auth/refresh "$CUSTOMER" -d "{\"refreshToken\":\"$REFRESH\"}"
done
fire
```

```
   1 refresh 200
   4 refresh 401
```

Only one gets new tokens. The other attempts end the whole session, so even the new refresh token no longer works.

## 9. Forged and foreign access

**A refresh token is not an access token:**

```bash
call /events "$REFRESH"
```

**A customer turns the role in their token into ADMIN.** The content of a token is only encoded, so anybody can change it. But then the signature no longer matches.

```bash
decode() { cut -d. -f2 | tr '_-' '/+' | awk '{ while (length($0) % 4) $0 = $0 "="; print }' | base64 -d; }
encode() { base64 | tr -d '=\n' | tr '/+' '_-'; }
CONTENT=$(echo "$CUSTOMER" | decode | sed 's/CUSTOMER/ADMIN/')
echo "$CONTENT"
call /events "$(echo "$CUSTOMER" | cut -d. -f1).$(printf %s "$CONTENT" | encode).$(echo "$CUSTOMER" | cut -d. -f3)"
```

Both are a `401`.

**An organizer changes the event of somebody else:**

```bash
new_event '"capacity":10'
RIVAL=rival-$EVENT@example.com
call /auth/register "" -d "{\"email\":\"$RIVAL\",\"password\":\"Rival-Demo-1\",\"role\":\"ORGANIZER\"}"
RIVAL=$(login "$RIVAL" 'Rival-Demo-1' | field accessToken)
call "/events/$EVENT" "$RIVAL" -X PUT -d "$(event_json Stolen "\"capacity\":10,\"version\":$VERSION")"
```

The role is right, but the event is not theirs, so this is a `403`.

**Somebody registers as an administrator:**

```bash
call /auth/register "" -d '{"email":"boss@example.com","password":"Boss-Demo-1","role":"ADMIN"}'
```

This is a `400`. Only `CUSTOMER` and `ORGANIZER` can register.

## 10. A rush on one event

The other tests ask whether the result is correct. This one also asks how long it takes. A sale opens with 5,000 seats, and 8,000 reservations arrive, 150 at a time. Meanwhile, other visitors use the public search.

That is far more than the rate limit allows, so start the application with a higher one. Then log in and repeat the [preparation](#preparation).

```bash
APP_RATE_LIMIT_RESERVATION_REQUESTS=1000000 ./mvnw spring-boot:run
```

Define these functions as well:

```bash
ADMIN=$(login admin@example.com 'Admin-Demo-1' | field accessToken)
timed='%{http_code} %{time_total}\n'
summary() {
  LC_ALL=C sort -k2 -n | LC_ALL=C awk '{ count[$1]++; ms[NR] = $2 * 1000 } END {
    for (status in count) printf "%d x %s, ", count[status], status
    printf "median %.0f ms, 95%% below %.0f ms\n", ms[int((NR + 1) / 2)], ms[int(NR * 0.95)] }'
}
rush() {
  for n in $(seq "$1"); do
    printf '%s\n' "next
      url = \"$API/api/events/$EVENT/reservations\"
      header = \"Authorization: Bearer $CUSTOMER\"
      header = \"Content-Type: application/json\"
      header = \"Idempotency-Key: $EVENT-$n\"
      data = {\"seats\":1}
      output = /dev/null
      write-out = \"$timed\""
  done | curl -s -Z --parallel-immediate --parallel-max 150 -K - | summary
}
search() { curl -s -Z --parallel-immediate --parallel-max 5 -o /dev/null -w "$timed" "$API/api/events/public#[1-$1]" | summary; }
waiting() { curl -s "$API/actuator/metrics/hikaricp.connections.pending" -H "Authorization: Bearer $ADMIN" | field value; }
```

- `rush` sends reservations for one event, each with its own key. 150 are always under way: as soon as one is answered, the next one starts.
- `search` does the same with the public search, five at a time.
- `summary` counts the status codes and shows how long the requests took. The median is the time of a typical request, and only 5% took longer than the second number.
- `waiting` shows how many requests are waiting for a database connection.

Warm up first. Java is slow until it has compiled the code that is used most.

```bash
new_event '"capacity":5000'
rush 3000 > /dev/null
search 1000 > /dev/null
```

Now the test:

```bash
new_event '"capacity":5000'
search 1000
rush 8000 &
sleep 1
waiting
search 100
wait
```

```
1000 x 200, median 1 ms, 95% below 2 ms
138.0
100 x 200, median 35 ms, 95% below 72 ms
3000 x 409, 5000 x 201, median 63 ms, 95% below 114 ms
```

The times depend on the computer. These are the medians of three runs each, with the application, the database and curl on the same one:

| | Search before the rush | Search during the rush | Reservations | Seats sold |
|---|---|---|---|---|
| H2 | 1 ms or less | 38 to 41 ms | 43 to 72 ms | always 5,000 |
| PostgreSQL 18 | 1 ms | 33 to 35 ms | 39 to 63 ms | always 5,000 |
| PostgreSQL 18, 40 connections instead of 10 | 1 ms | 26 to 31 ms | 49 to 76 ms | always 5,000 |

**What it shows:**

- **The result stays correct.** Exactly 5,000 seats are sold, the other 3,000 requests get a `409`, and none fails.
- **The lock is the bottleneck.** Reservations for the same event run one after the other, so most of the time is spent waiting.
- **The search becomes slower too, although it needs no lock.** Every reservation that waits for the lock keeps one of the ten database connections. The search has to queue for a connection together with everybody else.
- **A larger pool hardly helps.** With 40 connections (`SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE=40`), more reservations wait inside the database, and the search still takes about 30 times as long as before the rush.

What would help is letting fewer reservations in at once, for example with a waiting room in front of the sale, or giving the search its own connections. For the size of this project, neither is worth the extra parts.

## Without the protection

A test only proves something if it fails without the protection. These lines can be commented out one at a time, as in [test 1](#without-the-lock):

| Test | Line | With it | Without it |
|---|---|---|---|
| 1 | `@Lock` on `EventRepository.findByIdForUpdate` | 1 seat sold in all 20 runs | 4 to 10 seats sold in all 20 runs |
| 2 | the same | At most 5 seats sold in all 15 runs | 9 or 10 seats sold in all 10 runs |
| 3 | the same | 4 seats for the customer in all 15 runs | 8 or 10 seats in all 10 runs |
| 5 | `@Lock` on `ReservationRepository.findByIdForUpdate` | Cancelled at the end in all 15 runs | In 8 of 15 runs the cancelled reservation was confirmed at the end |
| 6 | `event.requireVersion(...)` in `EventService.update` | One change rejected in all 15 runs | Both accepted in all 15 runs, and one of them lost |

## See also

- The [design decisions](../README.md#design-decisions) explain why the application works this way.
- [`ReservationConcurrencyTest`](../src/test/java/com/example/ticketing/reservation/ReservationConcurrencyTest.java), [`IdempotentReservationTest`](../src/test/java/com/example/ticketing/idempotency/IdempotentReservationTest.java) and [`AuthFlowTest`](../src/test/java/com/example/ticketing/auth/AuthFlowTest.java) are the automated versions of these tests.
- One case cannot be triggered from outside: a failure in the middle of a reservation. [`ReservationRollbackTest`](../src/test/java/com/example/ticketing/idempotency/ReservationRollbackTest.java) checks that nothing is left behind.
