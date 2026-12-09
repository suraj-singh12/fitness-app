# Backend security properties and limits

| Area | Behaviour |
| --- | --- |
| Passwords | bcrypt, 10 to 72 bytes. Unknown emails still cost a hash verification to reduce timing differences |
| Tokens | 256-bit random opaque tokens. Only SHA-256 digests are stored. Access 15 minutes, refresh 30 days, refresh rotates; a replay of a rotated token outside the 10 second grace period revokes the session. Inside the grace period (a lost response or two racing clients) the holder gets the next pair instead |
| Account deletion | Requires the password. Deletes all rows of the user through foreign key cascades |
| Isolation | All queries filter on the authenticated user id. Foreign ids return 404 |
| Rate limits | Auth endpoints per address, other endpoints per user, 429 with `Retry-After`. Requests with a missing, malformed or unknown bearer token are counted per address (60 a minute) and, over the limit, refused before the database is queried. In memory, one process. Behind a proxy set `TRUST_PROXY_HEADER`, see `configuration.md` |
| Size limits | 64 KiB default, 20 MiB sync, 50 changes per push, 500000 points per stream, 1000 documents per kind |
| Account quotas | 20000 live activities and 20 million stored stream points per account (configurable). Over quota a change is `REJECTED`, which the client treats as permanent. `/sync/changes` pages are cut at 1 million stream points. Tombstones are not counted: they hold no personal content and are needed for convergence, and their growth is bounded by the creation quota and request limits. Older tombstones compact into minimal feed records |
| Tombstones | A deleted activity keeps id, version, revision and deletion time. A deleted document keeps the same and an empty name and data. Neither keeps personal text |
| Responses | `Cache-Control: no-store`, `X-Content-Type-Options: nosniff`. Errors have the shape `{"error":{"code","message"}}` and 500s do not leak exception text |
| SQL | Parameterised statements only. Text filters escape `%`, `_` and `\` |
| Logs | Method, templated path (UUIDs replaced), status, duration, user id |

Known gaps: no TLS in the process, no email verification or password reset, no multi-factor, no audit log, no distributed rate limiting, no CORS (the clients are native apps), no encryption at rest beyond what the database host provides, and no penetration test has been run. A bounded load test (4000 requests, one machine) is recorded in `evidence/backend-load/result.md`; it is a baseline, not a capacity guarantee.
