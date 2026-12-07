# Backend development and testing

The backend is the Gradle module `backend` (ADR 0010). It needs JDK 17 and a PostgreSQL 14 or newer.

## Run from a fresh checkout

```sh
source /projects/sandbox/.tc/env.sh        # only in the authoring sandbox; elsewhere use any JDK 17
./gradlew :backend:installDist
export DATABASE_URL=jdbc:postgresql://127.0.0.1:5432/fitness
export DATABASE_USER=fitness
export DATABASE_PASSWORD='<your password>'
backend/build/install/backend/bin/backend
curl http://127.0.0.1:8080/health/ready
```

Migrations run automatically at start. See `docs/operations/configuration.md` for all variables.

## Integration tests

The tests start the real server on a random port and talk to it over HTTP against a real PostgreSQL. They do not fall back to another database engine; without a database they fail with an explanation.

Variables read by the tests: `BACKEND_TEST_PG_URL` (a JDBC URL of a database such as `postgres` where the user may create databases), `BACKEND_TEST_PG_USER`, `BACKEND_TEST_PG_PASSWORD`, and `BACKEND_TEST_PG_BIN` (a PostgreSQL `bin` directory with `pg_dump`, `pg_restore`, `psql`, `createdb`, used by the backup and restore test). Each test creates its own empty database.

Without Docker, `scripts/test-postgres.sh` starts a throwaway PostgreSQL from any PostgreSQL `bin` directory and prints the variables:

```sh
export PG_BIN=/path/to/postgresql/bin
eval "$(scripts/test-postgres.sh start)"
./gradlew :backend:build
scripts/test-postgres.sh stop
```

Where Docker is available, `docker run -d -p 5432:5432 -e POSTGRES_PASSWORD=test postgres:16` plus the four variables works the same way.

Authoring environment (truthful record): no container daemon was usable (podman without `conmon`) and no system PostgreSQL existed. A real PostgreSQL 16.2 distribution was taken from the `pgserver` Python wheel and run as the unprivileged user `ecs-user` because PostgreSQL refuses to run as root. The Gradle test JVM does not receive `-D` properties in that sandbox, so the tests read environment variables. Testcontainers is not used because it requires a Docker daemon.

## What the tests cover

`BackendIntegrationTest` (22 tests, migrations V1 and V2): registration and validation, bcrypt storage and hashed tokens, token expiry, refresh rotation and reuse detection, logout and revoke, account deletion with cascade check, rate limiting, payload limits, idempotent push, contract examples from `docs/api/examples`, rejection of changed immutable content, last-writer-wins conflicts in both directions, tombstones and terminal deletion, revision cursor paging, cross-account isolation (404 on read, edit, delete, session revoke, documents, feed), REST CRUD with keyset pagination and filters, documents and profile, restart persistence, Flyway migration and database level constraints.

`DocumentFeedTest` (6 tests): the document change feed in revision order with tombstones, paging without gaps, conditional writes that do not burn revisions, tombstone revival and quota, per-account isolation, and migration V2 applied to a database that already holds documents and a profile. `DocumentClientIntegrationTest` (2 tests) runs the real `DocumentSyncEngine` and `HttpSyncTransport` with up to four devices against the real server: sharing, conflicts with copies, goal and profile conflicts, tombstones, token refresh, quota and offline behaviour, and acceptance of the new sport names.

`BackupRestoreTest` runs the real `scripts/backup.sh` and `scripts/restore.sh`, refuses a restore over an existing database, and serves the restored database to check data and sessions.
