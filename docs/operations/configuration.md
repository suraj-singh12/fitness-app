# Backend configuration

Everything is configured with environment variables. There are no defaults for secrets and no secrets in the repository. `.env.example` holds only placeholders.

| Variable | Required | Default | Meaning |
| --- | --- | --- | --- |
| `DATABASE_URL` | yes | none | JDBC URL, for example `jdbc:postgresql://postgres:5432/fitness` |
| `DATABASE_USER` | yes | none | Database role. Use a role that owns the application database, not a superuser |
| `DATABASE_PASSWORD` | yes | none | Database password |
| `DATABASE_POOL_SIZE` | no | 10 | Connection pool size |
| `PORT` | no | 8080 | Listen port |
| `BIND_HOST` | no | 0.0.0.0 | Listen address |
| `MAX_BODY_BYTES` | no | 65536 | Limit for ordinary request bodies, larger returns 413 |
| `MAX_SYNC_BODY_BYTES` | no | 20971520 | Limit for sync push and activity upload |
| `ACCESS_TOKEN_TTL_SECONDS` | no | 900 | Access token lifetime |
| `REFRESH_TOKEN_TTL_SECONDS` | no | 2592000 | Refresh token lifetime (30 days) |
| `BCRYPT_COST` | no | 12 | 4 to 16. Raise it as hardware allows; tests use 4 |
| `AUTH_RATE_LIMIT_PER_MINUTE` | no | 10 | Register, login and refresh attempts per client address per minute |
| `API_RATE_LIMIT_PER_MINUTE` | no | 600 | Authenticated requests per user per minute |
| `TRUST_PROXY_HEADER` | no | false | Use the last `X-Forwarded-For` entry as client address. Enable only behind your own proxy |
| `MAX_DOCUMENTS_PER_KIND` | no | 1000 | Goals, workouts, plans per user |
| `MAX_ACTIVITIES_PER_USER` | no | 20000 | Live activities per account. A push that would exceed it has that change `REJECTED` with a `quota exceeded` reason. Tombstones are not counted |
| `MAX_STREAM_POINTS_PER_USER` | no | 20000000 | Stored stream points (all kinds) per account, about 320 MB of raw samples. Same rejection |
| `MAX_CHANGES_PAGE_POINTS` | no | 1000000 | Stream points one `/sync/changes` page may carry. The page is cut early and `hasMore` is true; a page always holds at least one change |
| `INVALID_TOKEN_LIMIT_PER_MINUTE` | no | 60 | Missing, malformed or unknown bearer tokens per client address per minute. Over the limit every request from that address gets 429 before any database lookup until the window ends |
| `REFRESH_REUSE_GRACE_SECONDS` | no | 10 | A just-rotated refresh token is accepted once more inside this window (a lost response or two racing clients). 0 restores strict reuse detection. Outside the window a replay revokes the session |

Docker Compose additionally reads `POSTGRES_DB`, `POSTGRES_USER`, `POSTGRES_PASSWORD` (required) and `BACKEND_PORT` from `.env`.

## Deployment notes

- Put a TLS terminating reverse proxy in front. The backend speaks plain HTTP and the sync contract carries location data and bearer tokens.
- Run one backend instance. Rate limits are in memory per process.
- Set `TRUST_PROXY_HEADER=true` when (and only when) the backend sits behind your own reverse proxy that sets `X-Forwarded-For`. With it off, every client reaches the backend from the proxy's address, so all users share one auth bucket (10 attempts a minute by default) and one invalid-token bucket, and a single misbehaving client can lock everyone out of sign-in. With it on and no proxy, a client can choose its own address and evade the per-address limits.
- The process listens on plain HTTP on `0.0.0.0` by default. Do not publish its port. Terminate TLS in the proxy, keep the backend reachable only from the proxy (`BIND_HOST=127.0.0.1` or a private network), and use https addresses in the app. Release builds of the app refuse http addresses.
- Registration answers 409 `account_exists` for a known email, while login answers identically for unknown email and wrong password. A client can therefore test whether an email is registered through the register endpoint. This is an accepted trade-off for a clear sign-up message; the auth limit (10 per address per minute) bounds the rate. Closing it needs email verification, which does not exist yet.
- Logs are JSON lines on stdout. They never contain passwords, tokens, request bodies or query strings.
- Health: `/health/live` for process liveness, `/health/ready` also checks the database and returns 503 when it is unreachable.
- Docker: the image was built and run against PostgreSQL, and the compose services were started under podman with a host network override; the unmodified `docker compose up` was not completed in the authoring sandbox. See `deployment.md` and `docs/verification/container-probe.md`.
- Full deployment guide (requirements, TLS proxy, secrets, backups, monitoring, recovery): `deployment.md`.
