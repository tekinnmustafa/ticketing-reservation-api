# 5. Keep rate limits in memory

## Context

Logins have to be protected against guessing passwords, reservations against bots that block seats.

## Decision

Token buckets, counted by IP address for authentication and by user for reservations. The limit is checked before the password hash is calculated, because BCrypt is slow on purpose and would otherwise be an easy way to overload the server.

The address is that of the connection. `X-Forwarded-For` can be set by anyone, so it only counts if a trusted proxy is configured with `SERVER_FORWARD_HEADERS_STRATEGY=native`.

## Consequences

- No additional infrastructure, but every instance counts for itself. With several instances the buckets belong into Redis, which Bucket4j supports.
- An attack on one account from many addresses is not stopped. That needs an additional limit per account.
