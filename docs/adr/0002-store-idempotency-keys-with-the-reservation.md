# 2. Store idempotency keys together with the reservation

## Context

A customer reserves seats, but the response gets lost. The client repeats the request, possibly while the first one is still running. There must be one reservation, and both requests must get the same answer.

## Decision

The key, the reservation and the response are saved in one transaction. A unique constraint on user, endpoint and key decides which of several simultaneous requests wins. The others wait for it, fail on the constraint, and return the stored response.

- The same key with a different request is answered with 422. The event is part of the comparison.
- Failed requests are rolled back together with their key. A customer who was told "sold out" can try again with the same key.
- Keys are valid for 24 hours.

## Deviations from the given model

| Given | Here | Reason |
|---|---|---|
| no user | `user_id` | Otherwise two customers who choose the same key would see each other's reservation |
| `responseHash` | also `response_status` and `response_body` | A response cannot be restored from its hash |
| `ttl` | `expires_at` | Can be indexed and compared directly |

## Alternatives

- **Saving the key in a separate transaction:** if the application stops in between, the key blocks every retry without a reservation behind it. It also needs a second database connection per request. In a trial with 50 parallel requests, all 10 connections were waiting for an eleventh.
- **Only checking whether the key exists:** two simultaneous requests would both find nothing.
