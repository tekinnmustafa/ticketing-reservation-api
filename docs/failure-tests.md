# Several instances and failures

The locks, the idempotency keys and the sessions are in the database, so the application should also work with several instances and survive a crash. These tests check that with PostgreSQL 18.7 and a small test client that is not part of this repository.

## Two instances

Two instances share one database and one `JWT_SECRET`. The requests are sent at the same moment and spread over both. The automated tests race parallel requests as well, but against a single instance.

| Test | Repeated | Result |
|---|---|---|
| 40 reservations for the last 10 seats | 20 times | Always exactly 10 seats sold |
| 20 reservations of one customer, with a limit of four seats per customer | 20 times | Always exactly 4 |
| 20 requests with the same `Idempotency-Key` | 20 times | Always one reservation, and the same answer for all 20 |
| Confirm the same reservation 10 times | 20 times | Always confirmed, with one entry in the audit log |
| Confirm on one instance, cancel on the other | 40 times | Always cancelled at the end |
| Confirm just as the time runs out | 600 reservations | 467 confirmed, 133 expired, none both |
| Lower the capacity from 10 to 5 during ten reservations | 20 times | Never more seats sold than the capacity |
| 10 updates of an event with the same `version` | 20 times | Always one accepted, the others got a `409` |
| Publish a draft 10 times | 20 times | Always published once |
| Publish on one instance, delete on the other | 40 times | Either published or deleted, never both |
| 10 registrations with the same email | 20 times | Always one user |
| The same refresh token on both | 20 times | It worked once. The second use ended the session |
| 5,000 overdue reservations | once | One instance released 2,200, the other 2,800, none twice |
| 200 reservations of one customer with the normal rate limit | once | 120 accepted, 60 by each instance |

The last row is a [known limit](../README.md#known-limits): every instance counts for itself.

Everything else holds because the locks and the unique constraints are in the database, not in the memory of an instance. That depends on two things:

- **All instances use the same PostgreSQL database.** The H2 database in memory belongs to one instance only, and seats must never be counted on a read replica, because it can be behind.
- **A client repeats a request with the same key.** Two different keys are two reservations. Creating an event has no such key, so repeating that request after a lost answer can create a second draft.

Both instances can also be started at the same moment with an empty database. This test found a mistake: both tried to create the [demo users](../README.md#demo-users), and the slower one stopped with an error. Now it continues with the users of the other one.

## An instance dies under load

100 clients reserve on both instances. After 1.5 seconds, one of them is killed with `kill -9`. A client that gets no answer repeats its request with the same key on the other instance. In two runs, this happened to 100 requests.

- The 7,654 reservations that were confirmed to the clients are exactly the ones in the database.
- There is no key without its reservation, no reservation without its key, and none is missing in the audit log. They are [saved in one transaction](adr/0002-store-idempotency-keys-with-the-reservation.md), and the database rolls back what the dead instance had not finished.
- After its restart, the killed instance answers old keys with the original reservations.

None of these 100 requests had been saved before the crash. The next test aims at exactly that case.

## The answer gets lost after the commit

This is the moment for which the idempotency key exists: the reservation is saved, but the customer does not know it. A small proxy between the application and the database lets the `COMMIT` through and loses the answer to it.

| What happens after the commit | Repeated | First answer | Same key again |
|---|---|---|---|
| The connection to the database breaks | 10 times | `503` with `Retry-After` | The original reservation |
| The instance is killed with `kill -9` | 3 times | None | The original reservation, from the other instance |

In all 13 cases there was exactly one reservation. The repeated request was answered with `Idempotent-Replayed: true`.

## The database is gone

The database is stopped for 37 seconds while 20 clients keep sending requests.

- Requests that were using a connection fail at once. The others wait up to 5 seconds for a new one. All of them get a `503` with `Retry-After: 5`.
- The application recovers without a restart. The first reservation succeeded 3 seconds after the database was back.
- Nothing was lost or saved twice. All 72 failed reservations succeeded when they were repeated with the same key.
- `/actuator/health` reports `DOWN`, but `/actuator/health/readiness` stays `UP`. That is the default of Spring Boot: if every instance reported itself as not ready, there would be nobody left to answer.

This test led to two changes. Before, the failed requests got a `500`, which does not tell the client that it can try again, and some of them waited 30 seconds for it.

Here, the database was stopped abruptly. When it is shut down in the normal way, for example for maintenance, PostgreSQL closes the connections itself, and the application sees a different error. A second test with four such shutdowns showed that 16 of 111 failed requests still got a `500`. After another change, all 111 failed requests of the same test got a `503`, and all of them succeeded when they were repeated.

## An old and a new version at the same time

When a new version is rolled out, both versions use the same database for a while. This was tried with the version before the seat limit per customer (`48a4b9f`), 20 events and 100 reservations. The automated tests do not cover it, because they always start with an empty database.

- The migration kept all data, and both versions continued to take reservations. It only adds a column that may be empty.
- The old version also starts again with the new schema, so going back is possible.
- **The old version does not know the new rule.** For an event with a limit of four seats per customer, it sold six. A new rule should therefore only be used once all instances are updated.
- **The two versions rejected each other's access tokens,** because the signature changed from HS256 to HS512 in between. Without an interruption, that change needs a version that accepts both for a while.
