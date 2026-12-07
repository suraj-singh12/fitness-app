# Backend security properties and limits

| Area | Behaviour |
| --- | --- |
| Passwords | bcrypt, 10 to 72 bytes. Unknown emails still cost a hash verification to reduce timing differences |
| Tokens | 256-bit random opaque tokens. Only SHA-256 digests are stored. Access 15 minutes, refresh 30 days, refresh rotates and reuse revokes the session |
| Account deletion | Requires the password. Deletes all rows of the user through foreign key cascades |
| Isolation | All queries filter on the authenticated user id. Foreign ids return 404 |
| Rate limits | Auth endpoints per address, other endpoints per user, 429 with `Retry-After`. In memory, one process |
| Size limits | 64 KiB default, 20 MiB sync, 50 changes per push, 500000 points per stream, 1000 documents per kind |
| Responses | `Cache-Control: no-store`, `X-Content-Type-Options: nosniff`. Errors have the shape `{"error":{"code","message"}}` and 500s do not leak exception text |
| SQL | Parameterised statements only. Text filters escape `%`, `_` and `\` |
| Logs | Method, templated path (UUIDs replaced), status, duration, user id |

Known gaps: no TLS in the process, no email verification or password reset, no multi-factor, no audit log, no tombstone pruning, no distributed rate limiting, no CORS (the clients are native apps), no encryption at rest beyond what the database host provides, and no penetration test or load test has been run.
