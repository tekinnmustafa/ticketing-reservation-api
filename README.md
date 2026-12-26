# Ticketing & Reservation API

[![Build](https://github.com/tekinnmustafa/ticketing-reservation-api/actions/workflows/build.yml/badge.svg)](https://github.com/tekinnmustafa/ticketing-reservation-api/actions/workflows/build.yml)

Organizers publish events, customers reserve seats. This project is built around two promises, no matter how many requests arrive at the same time: an event is **never oversold**, and a reservation that is requested again with the same `Idempotency-Key` within 24 hours is **never made twice**.

Java 21, Spring Boot 4, Spring Security, JPA/Hibernate, Flyway, H2 or PostgreSQL.

## Quick start

All you need is Java 21 or newer. Maven is downloaded by the wrapper, and the database runs in memory.

```bash
git clone https://github.com/tekinnmustafa/ticketing-reservation-api.git
cd ticketing-reservation-api
./mvnw spring-boot:run
```

On Windows, use `mvnw.cmd`. Then open <http://localhost:8080/swagger-ui.html>. Ctrl+C stops the application, and its data is gone.

The application only accepts connections from your own computer, because everybody can read the passwords below.

If another program uses port 8080, choose a different one. There is not always an error message: on macOS, for example, both programs may start, and requests to `localhost` then reach the other one.

```bash
SERVER_PORT=8081 ./mvnw spring-boot:run
```

**With PostgreSQL (optional, needs Docker):**

```bash
docker compose up --build
```

If port 8080 is taken, set `APP_PORT`. The data survives a restart, but every start creates a new random key for the tokens, so everybody has to log in again. To avoid that, set `JWT_SECRET` to a key of your own, at least 64 random bytes in Base64:

```bash
export JWT_SECRET=$(openssl rand -base64 64 | tr -d '\n')
```

`docker compose down --volumes` removes everything again.

### Demo users

| Role | Email | Password |
|---|---|---|
| ADMIN | `admin@example.com` | `Admin-Demo-1` |
| ORGANIZER | `organizer@example.com` | `Organizer-Demo-1` |
| CUSTOMER | `customer@example.com` | `Customer-Demo-1` |

They are created at startup from `application.yml`. With the PostgreSQL profile this is off unless `SEED_DEMO_USERS=true`, which `compose.yaml` sets.

## A walk through the API

Leave the application running and open a second terminal. The commands work in Bash, Zsh and Git Bash. If you changed the port, change it in the first line as well.

Prefer clicking? In Swagger UI, log in, then paste the access token under *Authorize*.

**1. Log in**

```bash
API=http://localhost:8080
field() {
  local json=$(cat)
  grep -q "\"$1\":" <<< "$json" || { echo "$json" >&2; return 1; }
  sed -E "s/.*\"$1\":\"?([^\",}]*).*/\1/" <<< "$json"
}
login() { curl -s "$API/api/auth/login" -H 'Content-Type: application/json' -d "{\"email\":\"$1\",\"password\":\"$2\"}"; }
ORGANIZER=$(login organizer@example.com 'Organizer-Demo-1' | field accessToken)
CUSTOMER=$(login customer@example.com 'Customer-Demo-1' | field accessToken)
```

Access tokens are valid for 15 minutes. If a later step prints a `401`, repeat this one.

**2. Create and publish an event with 10 seats**

```bash
EVENT=$(curl -s "$API/api/events" -H "Authorization: Bearer $ORGANIZER" -H 'Content-Type: application/json' \
  -d '{"title":"Jazz Night","venue":"City Hall","startsAt":"2030-05-01T18:00:00Z","endsAt":"2030-05-01T21:00:00Z","capacity":10}' | field id)
curl -s -X POST "$API/api/events/$EVENT/publish" -H "Authorization: Bearer $ORGANIZER"
```

**3. Reserve two seats, then repeat the same request**

```bash
reserve() { curl -s -i "$API/api/events/$EVENT/reservations" -H "Authorization: Bearer $CUSTOMER" -H "Idempotency-Key: $1" -H 'Content-Type: application/json' -d "{\"seats\":$2}"; }
reserve "first-$EVENT" 2
reserve "first-$EVENT" 2
```

Both responses contain the same reservation. The second has the header `Idempotent-Replayed: true`.

**4. Confirm it, then find it among the customer's reservations**

```bash
RESERVATION=$(reserve "first-$EVENT" 2 | tail -1 | field id)
curl -s -X POST "$API/api/reservations/$RESERVATION/confirm" -H "Authorization: Bearer $CUSTOMER"
curl -s "$API/api/reservations" -H "Authorization: Bearer $CUSTOMER"
```

**5. Try to oversell: 40 requests at once for the 8 seats that are left**

```bash
seq 40 | xargs -P 40 -I{} curl -s -o /dev/null -w '%{http_code}\n' "$API/api/events/$EVENT/reservations" \
  -H "Authorization: Bearer $CUSTOMER" -H "Idempotency-Key: parallel-$EVENT-{}" -H 'Content-Type: application/json' -d '{"seats":1}' | sort | uniq -c
```

Exactly 8 times `201`, 32 times `409`. If you repeat the steps within a minute, you will also see `429`: every user may send 60 reservations per minute.

**6. Cancel, and the two seats can be reserved again**

```bash
curl -s -X POST "$API/api/reservations/$RESERVATION/cancel" -H "Authorization: Bearer $CUSTOMER"
reserve "after-cancel-$EVENT" 2
```

**7. Try something that is not allowed**

```bash
curl -s "$API/api/events" -H "Authorization: Bearer $CUSTOMER"
curl -s "$API/api/events"
```

The list contains drafts, so a customer gets a `403`. Without a token it is a `401`.

**8. Use a refresh token twice**

```bash
REFRESH=$(login customer@example.com 'Customer-Demo-1' | field refreshToken)
refresh() { curl -s "$API/api/auth/refresh" -H 'Content-Type: application/json' -d "{\"refreshToken\":\"$REFRESH\"}"; }
refresh
refresh
```

The first call returns new tokens. The second is rejected, and the new tokens cannot be refreshed any more either, because the first token might have been stolen.

**9. Look at the metrics as an admin**

```bash
ADMIN=$(login admin@example.com 'Admin-Demo-1' | field accessToken)
curl -s "$API/actuator/metrics/ticketing.errors" -H "Authorization: Bearer $ADMIN"
```

**10. Guess passwords until the rate limit stops you**

```bash
for i in $(seq 12); do
  curl -s -o /dev/null -w '%{http_code}\n' "$API/api/auth/login" -H 'Content-Type: application/json' -d '{"email":"nobody@example.com","password":"wrong"}'
done
```

First `401`, then `429`. This is the last step because it also blocks your own logins for a while: the limit is 10 per minute and address, and one login comes back every 6 seconds.

### Look into the database (optional)

The in-memory database cannot be opened from outside. To see the tables, stop the application and start it with a database file instead:

```bash
SPRING_DATASOURCE_URL='jdbc:h2:file:./target/db/ticketing;AUTO_SERVER=TRUE;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;LOCK_TIMEOUT=10000' \
  ./mvnw spring-boot:run -Dspring-boot.run.jvmArguments=-Dh2.bindAddress=127.0.0.1
```

Repeat the steps above, then open the tables in the browser from a second terminal, also in the project directory. The H2 console is part of the database driver that Maven has already downloaded. It needs the same settings as the application, because whichever of the two opens the file first decides them for both:

```bash
java -Dh2.bindAddress=127.0.0.1 -Djava.awt.headless=true -cp ~/.m2/repository/com/h2database/h2/2.5.252/h2-2.5.252.jar \
  org.h2.tools.Console -user sa \
  -url 'jdbc:h2:file:./target/db/ticketing;AUTO_SERVER=TRUE;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;LOCK_TIMEOUT=10000;IFEXISTS=TRUE'
```

This query shows that no event is oversold:

```sql
select e.title, e.capacity, coalesce(sum(r.seats), 0) as occupied
from events e left join reservations r on r.event_id = e.id and r.status in ('PENDING', 'CONFIRMED')
group by e.id, e.title, e.capacity;
```

Ctrl+C closes the console. The data survives a restart, and `./mvnw clean` removes it.

## Authentication

1. `POST /api/auth/login` returns an access token (15 minutes) and a refresh token (7 days).
2. The access token is sent with every request: `Authorization: Bearer <token>`.
3. When it has expired, `POST /api/auth/refresh` exchanges the refresh token for two new tokens. Every refresh token works once; using one again ends the session. Refreshing does not extend the session: 7 days after the login, the user has to log in again.
4. `POST /api/auth/logout` with the refresh token ends the session earlier. Other sessions of the user go on.

A sample access token:

```text
eyJraWQiOiJyMFo5eG4tZUY1UXNuZTJOa25uV2s3cVJuc2RQb2NYTGpLTXBuaGRQQU84IiwidHlwIjoiSldUIiwiYWxnIjoiSFM1MTIifQ.eyJzdWIiOiI0NDljMzQ0Yy02ZDViLTQxNDMtYTEzNy1kZjUxZTE5MTIxYmUiLCJyb2xlcyI6WyJDVVNUT01FUiJdLCJpc3MiOiJ0aWNrZXRpbmctcmVzZXJ2YXRpb24tYXBpIiwiZXhwIjoxNzk4MjM1NDQ1LCJ0b2tlbl90eXBlIjoiYWNjZXNzIiwiaWF0IjoxNzk4MjM0NTQ1LCJqdGkiOiI2ZDdhODY5Ni1iMmMzLTQ4ZTMtOWJhNS02YmMxYjEzZmJiMzgifQ.L8mGzJZVbB_O8ZVK5J2ira7G1KdzZnr5XLSt0nlEaRLs_IjTQOwEL0yJYYTDMQL6QOwyKFTKf47f4-7S3Jm-og
```

Decoded:

```json
{"kid": "r0Z9xn-eF5Qsne2NknnWk7qRnsdPocXLjKMpnhdPAO8", "typ": "JWT", "alg": "HS512"}
{
  "sub": "449c344c-6d5b-4143-a137-df51e19121be",
  "roles": [
    "CUSTOMER"
  ],
  "iss": "ticketing-reservation-api",
  "exp": 1798235445,
  "token_type": "access",
  "iat": 1798234545,
  "jti": "6d7a8696-b2c3-48e3-9ba5-6bc1b13fbb38"
}
```

`sub` is the id of the user. A `token_type` of `refresh` is rejected everywhere except at the refresh endpoint.

## API

The full description is in [docs/openapi.yaml](docs/openapi.yaml), which a test keeps identical to the code.

| Endpoint | Who |
|---|---|
| `POST /api/auth/register`, `/login`, `/refresh`, `/logout` | everyone |
| `GET /api/events/public?from&to&q` | everyone |
| `GET /api/events/{id}` | every user; drafts only for owner and ADMIN |
| `GET /api/events?ownerId` | ORGANIZER (own events), ADMIN |
| `POST /api/events` | ORGANIZER, ADMIN |
| `PUT /api/events/{id}`, `DELETE /api/events/{id}`, `POST /api/events/{id}/publish` | owner, ADMIN |
| `POST /api/events/{id}/reservations` with `Idempotency-Key` | CUSTOMER, ADMIN |
| `GET /api/reservations` | CUSTOMER (own reservations), ADMIN |
| `GET /api/reservations/{id}` | the customer who reserved, ADMIN |
| `POST /api/reservations/{id}/confirm`, `/cancel` | the customer who reserved, ADMIN |
| `GET /actuator/health`, `/actuator/info` | everyone |
| `GET /actuator/metrics` | ADMIN |

Every error is an [RFC 9457](https://www.rfc-editor.org/rfc/rfc9457) problem with a stable `code`:

```json
{"title": "Conflict", "status": 409, "detail": "Not enough free seats: 0 left", "code": "INSUFFICIENT_SEATS"}
```

## Design decisions

| Decision | Why |
|---|---|
| [Row lock on the event](docs/adr/0001-prevent-overselling-with-a-row-lock.md) | Seats are counted only after competing requests have finished |
| [Idempotency key and reservation in one transaction](docs/adr/0002-store-idempotency-keys-with-the-reservation.md) | Never a key without a reservation, or the other way round |
| [Short access tokens, rotating refresh tokens](docs/adr/0003-short-access-tokens-and-rotating-refresh-tokens.md) | A stolen token is of little use, and its reuse is noticed |
| [Pending reservations hold seats for 15 minutes](docs/adr/0004-pending-reservations-hold-their-seats.md) | A reservation can be relied on, but does not block seats forever |
| [Rate limits in memory](docs/adr/0005-keep-rate-limits-in-memory.md) | No extra infrastructure for a single instance |
| [References by id between features](docs/adr/0006-refer-to-other-features-by-id.md) | Clear boundaries, nothing loaded by accident |

Roles are checked on the controllers, ownership in the services. Entities enforce their own rules (`reservation.confirm()`), services handle transactions and locks, and one exception handler turns every failure into a response.

### Where the case leaves room

| Question | Choice |
|---|---|
| Who sees, confirms or cancels a reservation? | The customer who reserved, or an ADMIN |
| Confirming or cancelling twice? | 200 with the same result; confirming a cancelled reservation is a 409 |
| Confirming after the 15 minutes? | 409, even if the job that releases the seats has not run yet |
| Confirming or cancelling after the event has started? | Possible; only new reservations and changes to a published event end with its start |
| Moving an event that has sold seats? | Possible until it starts, because events do get postponed. The audit log shows who did it |
| How many seats can one customer take? | As many as are free, unless the organizer sets the optional `maxSeatsPerCustomer`, which cannot be greater than the capacity. Lowering it later only affects new reservations |
| Can somebody register as ADMIN? | No, only as CUSTOMER or ORGANIZER |
| Two organizers edit the same event? | `PUT` requires the `version` last read; an outdated one is a 409 |
| "CRUD", but no endpoint to read or delete one event? | Added `GET` and `DELETE /api/events/{id}`; only drafts can be deleted |
| No endpoint to find a reservation again? | Added `GET /api/reservations` and `GET /api/reservations/{id}` |
| Somebody else's resource? | 403 |

## Tests

```bash
./mvnw verify
```

Runs 451 tests in about 20 seconds, checks the coverage (required: 90% of all lines and 70% of every class) and runs SpotBugs with Find Security Bugs. The coverage report is in `target/site/jacoco/index.html`.

- **Concurrency:** 50 threads for 10 seats, the same key 20 times at once, confirming against cancelling, selling against reducing the capacity, one customer against the seat limit, ending a session against refreshing it. Each of these tests was checked by removing the protection and watching it fail. To see it yourself with parallel HTTP requests, follow the [manual tests](docs/manual-tests.md).
- **Security:** every endpoint with every role. An endpoint that is missing in this [matrix](src/test/java/com/example/ticketing/common/security/AccessMatrixTest.java) fails the build.

The same tests also run on a real PostgreSQL, without Docker. It is downloaded once, and `postgres.platform` must match your computer: `darwin-arm64v8` for a Mac with an Apple chip, `darwin-amd64` for a Mac with an Intel chip, `linux-amd64` or `windows-amd64`. On Linux, for example:

```bash
./mvnw test -Dtest.database=postgres -Dpostgres.platform=linux-amd64
```

GitHub Actions runs both, and starts the Docker setup, on every push to `main` and on every pull request.

### Under load

The [performance tests](docs/performance-tests.md) let up to 150 users reserve at the same moment, with a [JMeter plan](performance/reservation-load-test.jmx) that is included. No event was oversold, and no request failed.

- On one computer, a single event sells about 2,000 seats per second, and ten events together about 6,000. The row lock sets the limit: four times as many database connections did not sell faster.
- The more reservations an event has, the slower it sells, because the occupied seats are added up every time: about 2,200 reservations per second for a new event, 230 for one with 100,000.
- During such a rush the public search becomes slower as well, because it shares the database connections with the reservations.
- Many logins at once hardly slow down anybody else, because no database connection is held while a password is checked. With 60 users who kept logging in, the search still took about 2 ms.
- With two instances on one database, nothing was oversold, lost or saved twice, not even when one of them was killed under load. If the database is down, requests get a `503` within about 5 seconds, and the application recovers by itself. The [failure tests](docs/failure-tests.md) show the details.

## Configuration

| Variable | Meaning | Default |
|---|---|---|
| `SPRING_PROFILES_ACTIVE` | `postgres` for PostgreSQL | H2 in memory |
| `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` | Database of the `postgres` profile | none, required there |
| `JWT_SECRET` | Key for signing tokens: at least 64 random bytes in Base64, or `random` for a new key at every start | `random`, also with `docker compose`; otherwise required with `postgres` |
| `SEED_DEMO_USERS` | Demo users with the `postgres` profile | `false` |
| `SERVER_PORT` | HTTP port | `8080` |
| `SERVER_ADDRESS` | Address to listen on; `0.0.0.0` accepts connections from other computers | `127.0.0.1`, in the Docker image `0.0.0.0` |
| `SERVER_FORWARD_HEADERS_STRATEGY` | `native` behind a trusted proxy | off |

Lifetimes and rate limits are in [application.yml](src/main/resources/application.yml) under `app`. The application does not start with a lifetime or an interval below one second. By default 10 authentication requests per minute and address, and 60 reservations per minute and user, are allowed.

### Rolling out a new version

While the instances are replaced one by one, the old and the new version share one database. With the latest migration this [works](docs/failure-tests.md#an-old-and-a-new-version-at-the-same-time), but two things need care:

- Use a new rule only once every instance is updated. The old version does not know it.
- When `JWT_SECRET` or the signing algorithm changes, the versions reject each other's tokens, and the users have to log in again. To avoid that, the application would have to accept both for a while, which it does not support yet.

## Observability

- Every response has an `X-Request-Id`, which also appears in every log line of that request.
- `ticketing.reservations` counts created, confirmed, cancelled and expired reservations, and `ticketing.errors` counts failures by code. Both are available under `/actuator/metrics`.
- Changes to events and reservations, registrations, logins and logouts are recorded in `audit_logs`, in the same transaction as the change itself.

## Known limits

- The public search ignores case, but for Turkish letters that depends on the database. `istanbul` finds `İstanbul` with PostgreSQL in Docker, but not with H2; `ışık` finds `Işık` with H2, but not with PostgreSQL.
- Email addresses are not verified, and registering reveals whether an address already has an account. Somebody with several accounts can also get around the seat limit per customer. A public deployment would need confirmation emails.
- Anybody can register as an organizer and publish events. Organizers can only manage their own events, but in a public deployment an admin should approve them first.
- Unknown fields in a request are ignored, so a misspelled `maxSeatPerCustomer` creates an event without a limit. Rejecting them would also reject an event that is changed and sent back the way `GET` returned it.
- Customers are not notified when an event is moved.
- When a session ends, also by logging out, its last access token still works for up to 15 minutes.
- Several instances need shared rate limits and a common `JWT_SECRET`.
- Metrics are only exposed as JSON. For Prometheus, its registry would be added and Actuator moved to an internal port.
