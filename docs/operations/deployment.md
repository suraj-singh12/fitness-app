# Deployment guide (self-hosted backend)

This page is for the owner who runs the backend on a machine they control. Nothing here has been deployed publicly. Each section says what was exercised and what was not. Configuration keys are in `configuration.md`, limits in `security-and-limits.md`, backups in `backup-restore.md`.

## What was verified and what was not

| Item | Status |
|---|---|
| Backend distribution (`:backend:installDist`) against a persistent PostgreSQL 16.2: registration, login, sessions, upload and download, account isolation, profile and training documents, sync, conflicts, restart, backup and restore, outage and recovery, deletion, rate limit, log content | Passed, 114 checks, `scripts/backend-e2e.sh`, summary in `evidence/backend-e2e/summary.md` |
| Bounded load test, 4000 requests | Passed with 0 errors, `scripts/backend-load.sh`, numbers in `evidence/backend-load/result.md` |
| Query plans and indexes | Reviewed with `EXPLAIN (ANALYZE, BUFFERS)`, `evidence/backend-db/explain.md`. One index added (migration V3) |
| Container image run (host network, PostgreSQL 16.2) | Passed earlier, `docs/verification/container-probe.md` |
| `docker-compose.yml` services started with podman and a host network override | Postgres 16 and backend containers started, `/health/ready` returned 200 and registration returned 201. The unmodified file was not run to completion here, see `docs/verification/container-probe.md` |
| Unmodified Compose in Codex Cloud at integration base `14ccc2a` | Rootless Docker 29.9.2, Compose 2.40.3. Both health checks passed, readiness returned `UP`, and Flyway recorded three migrations |
| TLS reverse proxy examples below, systemd unit, cron entries | Not executed. They are written against the documented behaviour, review them before use |
| Public internet exposure, TLS certificates, real devices, long soak runs, failover, point-in-time recovery | Not tested |

## Requirements

- Linux host, one backend instance (rate limits are in memory per process). Tested on Linux x86_64 with 8 CPUs and 31 GiB RAM, which is far more than needed.
- Java 17 runtime for the distribution, or the container image (`eclipse-temurin:17-jre`).
- PostgreSQL 14 or newer (tested with 16.2). The backend runs Flyway migrations at start (`db/migration`, currently V1 to V4) and needs a role that owns the database.
- Sizing: in the load test (default pool of 10 connections) the JVM used up to about 1 GiB RSS because no heap limit was set. Set one, for example `JAVA_OPTS=-Xmx512m`, and test with your data. bcrypt at the default cost 12 is deliberately slow (a register call took 525 ms in the container probe), so sign-in bursts are CPU bound.
- Disk: the synthetic seed in `backend-explain.sql` (5000 activities with 4.5 million stream points for one account) used 16 MB for activities and 59 MB for streams. Real data compresses differently, plan from your own measurement. The per-account quotas (`MAX_ACTIVITIES_PER_USER`, `MAX_STREAM_POINTS_PER_USER`) bound growth.
- A domain name and a TLS certificate for the proxy.

## Retention maintenance

The backend starts maintenance one minute after startup and repeats it hourly. Each run processes up to 1,000 rows per category. It keeps compact feed records for activity and document deletions older than 30 days. An account deletion removes those records as well. Maintenance removes sessions revoked for over one day or whose access and refresh tokens have both expired. An advisory transaction lock keeps batches from overlapping across backend instances.

## Install without containers

```sh
./gradlew :backend:installDist            # build/install/backend/bin/backend
createdb fitness                           # as the owner role, see below
```

Create a dedicated, non-superuser role that owns the database, with a generated password:

```sql
CREATE ROLE fitness LOGIN PASSWORD '<generated>';
CREATE DATABASE fitness OWNER fitness;
```

Run the backend with environment variables only, for example from a systemd unit (not executed here):

```ini
[Unit]
Description=Recovered Fitness backend
After=network-online.target postgresql.service

[Service]
User=fitness-backend
EnvironmentFile=/etc/fitness-backend.env      # mode 600, owned by root, see Secrets
ExecStart=/opt/backend/bin/backend
Restart=on-failure
RestartSec=5
NoNewPrivileges=true
ProtectSystem=strict
ProtectHome=true
PrivateTmp=true

[Install]
WantedBy=multi-user.target
```

The start script honours `JAVA_OPTS`. `SIGTERM` (what `systemctl stop` and `docker stop` send) stops the server; `scripts/backend-e2e.sh` restarts the process this way and checks that data, tokens and revision numbers survive.

## Install with Docker Compose

```sh
cp .env.example .env            # set POSTGRES_PASSWORD, for example: openssl rand -hex 24
./gradlew :backend:installDist
chmod -R a+rX backend/build/install/backend   # generated files must be readable by the container service user
docker compose up --build -d
```

The compose file publishes the backend on `${BACKEND_PORT:-8080}` and keeps PostgreSQL unpublished. Change the mapping to `127.0.0.1:8080:8080` when a proxy runs on the same host. Compose reads `POSTGRES_DB`, `POSTGRES_USER` and `POSTGRES_PASSWORD` from `.env` and passes `TRUST_PROXY_HEADER`; other backend keys must be added to the `environment:` block.

## Secrets

- The backend reads `DATABASE_URL`, `DATABASE_USER` and `DATABASE_PASSWORD` and refuses to start when one is missing. It has no other secrets: tokens are random and only their SHA-256 digests are stored, passwords are bcrypt hashes.
- Keep them in a root-owned file with mode 600 (`EnvironmentFile`), a Docker/Compose secret store or `.env` (git-ignored). Never put them on the command line, in the image or in the repository. `.env.example` holds placeholders only.
- Rotate the database password by changing it in PostgreSQL and in the environment file, then restarting the backend. Sessions and tokens are in the database and survive the restart.
- Backups hold password hashes and personal data. Encrypt them before they leave the host (for example `age` or `gpg`) and keep the key separately.

## TLS termination

The backend speaks plain HTTP and the sync contract carries location data and bearer tokens, so it must only be reachable through a TLS proxy. Release builds of the app refuse `http://` server addresses.

1. Bind the backend to loopback or a private network: `BIND_HOST=127.0.0.1`.
2. Set `TRUST_PROXY_HEADER=true` only when the proxy overwrites `X-Forwarded-For` (the backend takes the last entry as client address). Without it all clients share one rate-limit bucket.
3. Allow bodies of at least `MAX_SYNC_BODY_BYTES` (default 20 MiB) at the proxy.

nginx (illustrative, not executed here):

```nginx
server {
    listen 443 ssl http2;
    server_name fitness.example.org;
    ssl_certificate     /etc/letsencrypt/live/fitness.example.org/fullchain.pem;
    ssl_certificate_key /etc/letsencrypt/live/fitness.example.org/privkey.pem;
    ssl_protocols TLSv1.2 TLSv1.3;
    client_max_body_size 21m;
    location / {
        proxy_pass http://127.0.0.1:8080;
        proxy_set_header Host $host;
        proxy_set_header X-Forwarded-For $remote_addr;   # overwrite, never append client supplied values
        proxy_read_timeout 60s;
    }
    location /health/ { allow 127.0.0.1; deny all; proxy_pass http://127.0.0.1:8080; }   # keep probes internal
}
server { listen 80; server_name fitness.example.org; return 301 https://$host$request_uri; }
```

Caddy (illustrative): `fitness.example.org { request_body { max_size 21MB } reverse_proxy 127.0.0.1:8080 }`. Caddy sets `X-Forwarded-For` itself and obtains certificates automatically.

Check after setup: `curl -sS https://fitness.example.org/health/ready` returns `{"status":"UP"}`, and `curl http://fitness.example.org:8080` from outside the host fails.

## Health and readiness

| Endpoint | Meaning |
|---|---|
| `GET /health/live` | The process answers. Always 200 while running |
| `GET /health/ready` | 200 when the database answers a ping, 503 `{"status":"DOWN"}` otherwise |

`scripts/backend-e2e.sh` stops PostgreSQL under a running backend: liveness stays 200, readiness is 503, API calls return a JSON 5xx without internal details, and after PostgreSQL returns the backend recovers on its own without a restart. The container image has a `HEALTHCHECK` on `/health/ready`; build with `--format docker` under podman or the instruction is dropped.

## Logging

- The application writes one JSON object per line to stdout: `ts`, `level`, `event`, and for requests `method`, templated `path` (ids replaced by `:id`), `status`, `ms`, `user`. It never logs passwords, tokens, bodies or query strings; the e2e run greps the log for every issued token and password and finds none.
- Ktor and the JVM add a few plain text lines at start. Treat the stream as mixed: parse lines that start with `{`.
- systemd keeps it in the journal (`journalctl -u fitness-backend -o cat`); Docker keeps it in the container log (`docker compose logs backend`). Configure rotation (`journald.conf` `SystemMaxUse`, or the Docker `json-file` `max-size` and `max-file` options).
- Logs contain user ids and timing. Treat them as personal data and limit retention.

## Monitoring

There is no metrics endpoint. Use what exists:

- Probe `/health/ready` every 30 to 60 seconds from outside the host through the proxy path you expose, and alert after 3 failures.
- Alert on log events: `"level":"ERROR"` (an unhandled exception is logged as event `unhandled` with the exception type), repeated `"status":429` (an attack, or `TRUST_PROXY_HEADER` set wrongly so users share a bucket), repeated `"status":401`, and `"status":503`.
- Watch PostgreSQL: disk free, connections, `pg_stat_activity` long transactions, and the age of the newest backup file.
- Watch the JVM process memory and CPU with your host monitoring. In the load test a 4000 request mix used about 30 CPU seconds in total.

## Backup schedule and restore drill

Use `scripts/backup.sh` and `scripts/restore.sh` (see `backup-restore.md`). A suggested schedule (not executed here):

```cron
# /etc/cron.d/fitness-backup : daily at 02:15, keep 14 days, then copy off host and encrypt
15 2 * * * fitness  PGHOST=127.0.0.1 PGUSER=fitness PGDATABASE=fitness PGPASSFILE=/etc/fitness/pgpass /opt/fitness/scripts/backup.sh /var/backups/fitness/fitness-$(date +\%F).dump && find /var/backups/fitness -name '*.dump' -mtime +14 -delete
```

Restore drill, once after setup and then every quarter or after a PostgreSQL major upgrade:

1. `scripts/restore.sh <dump> fitness_drill` (refuses an existing database).
2. Start a second backend on another port with `DATABASE_URL` pointing at `fitness_drill` and check `/health/ready`, a login and one activity download.
3. Drop `fitness_drill`.

`scripts/backend-e2e.sh` performs exactly this once on synthetic data and also checks that a write made after the backup is absent from the restored copy, so the recovery point is the time of the dump. Between dumps up to a day of data can be lost. Shorten the interval, or add WAL archiving (not tested here), if that is too much.

## Operational recovery

| Situation | Action |
|---|---|
| Backend process died | systemd or Docker restarts it. Data, sessions and revision counters are in PostgreSQL. After a restart tokens issued earlier keep working |
| PostgreSQL unreachable | `/health/ready` is 503 and the API returns 5xx. Fix or restart the database. The backend reconnects by itself, no restart needed. Clients keep their local data and retry |
| Database lost or corrupted | Stop the backend. Restore the newest dump into a new database with `scripts/restore.sh`, point `DATABASE_URL` at it, start the backend (Flyway applies newer migrations). Data written after the dump is lost on the server. How a client that is ahead of a rolled back server behaves has not been tested |
| Bad migration or release | Stop the backend, restore the pre-upgrade dump into a new database, start the previous distribution on it. Take a dump before every upgrade. Flyway migrations are not reversible |
| Leaked token or lost device | The user revokes the session (`POST /api/v1/auth/revoke`) or all others. Access tokens last 15 minutes, refresh tokens 30 days (`ACCESS_TOKEN_TTL_SECONDS`, `REFRESH_TOKEN_TTL_SECONDS`) |
| Leaked database credentials | Change the role password, update the environment file, restart. If dumps leaked, treat all passwords as exposed (bcrypt hashes) and ask users to change them; there is no forced reset yet |
| Users locked out together | Usually `TRUST_PROXY_HEADER=false` behind a proxy. Fix the setting, restart (limits are in memory, a restart clears them) |
| Account deletion request | The user deletes in the app, or `DELETE /api/v1/account` with the password. Rows cascade. Existing backups still hold the data until they expire |

## Upgrades

1. Take a dump. 2. Build or pull the new distribution. 3. Stop the old process, start the new one: Flyway applies the pending migrations and the process starts only after they succeed. 4. Check `/health/ready` and the e2e script against a copy if the change is large.

## Known operational gaps

- Sessions are never purged after expiry or revocation, so `sessions` grows with every login. Pruning is open (OI-126).
- Every push recomputes the account's live activity count and stored stream points (query Q4 in `evidence/backend-db/explain.md`, about 37 ms at 4.5 million points, linear in the account's data, bounded by the quotas). A maintained counter would remove it.
- No TLS in the process, no metrics endpoint, no distributed rate limiting, no point-in-time recovery, no email verification or password reset.
