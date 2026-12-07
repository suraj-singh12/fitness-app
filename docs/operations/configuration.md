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

Docker Compose additionally reads `POSTGRES_DB`, `POSTGRES_USER`, `POSTGRES_PASSWORD` (required) and `BACKEND_PORT` from `.env`.

## Deployment notes

- Put a TLS terminating reverse proxy in front. The backend speaks plain HTTP and the sync contract carries location data and bearer tokens.
- Run one backend instance. Rate limits are in memory per process.
- Logs are JSON lines on stdout. They never contain passwords, tokens, request bodies or query strings.
- Health: `/health/live` for process liveness, `/health/ready` also checks the database and returns 503 when it is unreachable.
- Docker: `backend/Dockerfile` and `docker-compose.yml` are written but were not built or run in the authoring environment because no container daemon was available. Treat them as untested until `docker compose up --build` has been run once on a machine with Docker.
