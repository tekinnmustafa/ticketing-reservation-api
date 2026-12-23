# 3. Short access tokens and rotating refresh tokens

## Context

A JWT is valid until it expires; the server cannot take it back. Long-lived tokens are convenient but dangerous when stolen, short-lived ones force users to log in again and again.

## Decision

- Access tokens live for 15 minutes and carry the roles, so requests are authorized without a database query.
- Refresh tokens live for 7 days, and their state is stored in the database. Each works once and is replaced by a new one.
- If a used refresh token appears again, it was probably stolen. The whole session is revoked, for the thief and for the user.
- Both are JWTs with a `token_type` claim. A refresh token is not accepted as a bearer token.
- Verification is left to Spring Security instead of a filter of our own.

## Consequences

- A changed role takes effect after 15 minutes at the latest.
- Every refresh starts a new period of 7 days, so an active user never has to log in again. A limit for the whole session would need the time of the login in every refresh token.
- Tokens are signed with a shared secret (HS256), which is enough while the same application issues and verifies them. Separate services would need RS256, so that they can verify tokens without being able to create them.
- Without `JWT_SECRET`, every start uses a new random secret. The PostgreSQL profile does not start without one.
