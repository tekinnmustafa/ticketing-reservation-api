# 3. Short access tokens and rotating refresh tokens

## Context

A JWT is valid until it expires; the server cannot take it back. Long-lived tokens are convenient but dangerous when stolen, short-lived ones force users to log in again and again.

## Decision

- Access tokens live for 15 minutes and carry the roles, so requests are authorized without a database query.
- Refresh tokens live for 7 days, and their state is stored in the database. Each works once and is replaced by a new one.
- The new token expires when the old one would have. A session therefore ends 7 days after the login, however often it is refreshed.
- If a used refresh token appears again, it was probably stolen. The whole session is revoked, for the thief and for the user.
- `POST /api/auth/logout` ends the session in the same way. It takes the refresh token and needs no access token, which may have expired by then.
- Both are JWTs with a `token_type` claim. A refresh token is not accepted as a bearer token.
- Verification is left to Spring Security instead of a filter of our own.

## Consequences

- A changed role takes effect after 15 minutes at the latest.
- Active users also have to log in once a week. In return, a stolen refresh token cannot keep a session alive forever. If that is too often, `refresh-token-ttl` can be raised; a short limit for inactive users next to a long one for the session would need a second date in every refresh token.
- The last access token can outlive the session by up to 15 minutes, just as it outlives a revoked one.
- Tokens are signed with a shared key (HS512), which is enough while the same application issues and verifies them. Separate services would need an asymmetric algorithm such as RS256, so that they can verify tokens without being able to create them.
- HS256 would be secure as well. HS512 makes every token 43 characters longer and takes slightly more time: on an Apple M5 Pro with Java 21, a signature took 0.6 microseconds instead of 0.3. Other machines will differ, but next to a database query this does not matter.
- A signature is only as strong as its key. The application refuses a `JWT_SECRET` below 64 bytes, but it cannot tell whether the bytes are random.
- Without `JWT_SECRET`, every start creates a random key. The PostgreSQL profile does not start without one. `compose.yaml` asks for a random one, because a default that everybody can read is no secret.
