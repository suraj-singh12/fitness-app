# Container probe

Bounded probe of whether the Dockerfile and compose file can be exercised in this sandbox (Linux x86_64, no `/dev/kvm`, read-only `/run` and `/etc`, no daemon).

## Blocker found

The preinstalled `docker` is podman 5.2.3 and failed with a missing `conmon`. After that, `/run/lock/netavark.lock` could not be opened because `/run` is read-only.

## What made it work

Everything lives outside the repository in `/projects/sandbox/.tc/tools`:

- `conmon` 2.2.1 and `netavark` 2.1.0 / `aardvark-dns` 2.1.0 (built from source) in `bin` and `podman-helpers`.
- `containers/containers.conf` and `storage.conf` select vfs storage and host networking; `containers/registries.conf` and `policy.json` supply registry settings.
- `podman-ns.sh` runs a command in a private mount namespace (`unshare -m`) with a tmpfs `/run` and a writable copy of `/etc`.
- `docker-compose` v5.8.1 standalone binary.

## Results

| Check | Command | Result |
|---|---|---|
| Image build | `./gradlew :backend:installDist` then `podman-ns.sh docker build -f backend/Dockerfile -t recovered-fitness-backend backend` | Passed. A warning says `HEALTHCHECK` is ignored for the OCI image format (podman default). Build with `--format docker` to keep it. |
| Compose syntax | `POSTGRES_PASSWORD=x docker-compose config` | Passed. Without `POSTGRES_PASSWORD` it fails with the intended "set POSTGRES_PASSWORD in .env" message. |
| Run the built image | Container on host network with `PORT=18080`, `DATABASE_URL` pointing at a local PostgreSQL 16.2 | Passed. Flyway migrations ran, `GET /health/ready` returned `200 {"status":"UP"}`. |
| Full stack with the `postgres:16` image (compose), later attempt | Failed three ways, all sandbox limits: (1) the default bridge network needs `nft` (`netavark: nftables error: unable to execute "nft"`); (2) with host networking the `service_healthy` gate never opens, because podman has no systemd timer to run the postgres `pg_isready` healthcheck, so compose waited until its timeout; (3) rebuilding the image through the podman service failed with `enable controllers ... cgroup.subtree_control: Read-only file system`, and compose `--build` needs buildx 0.17. With an override file (`network_mode: host`, `depends_on` reduced to `service_started`, existing image tagged `fitness-app-backend`) both services of the real compose file started: postgres:16 initialised from `POSTGRES_*`, the backend (image built before migration V3) applied its migrations, `/health/ready` returned 200 and a registration returned 201. Not an unmodified run. |

## Baseline (2026-12-08, this session)

Environment: `source /projects/sandbox/.tc/env.sh`, local PostgreSQL 16.2 from `scripts/test-postgres.sh start`, `BACKEND_TEST_REQUIRE_PG_TOOLS=true`.

```sh
./gradlew --no-daemon -Duser.home=/projects/sandbox/.tc/home :core-domain:test :core-analytics:test :core-recording:test :core-export:test :core-sensors:test :core-sync:test :core-maps:test :reference-server:test :backend:test :app:testDebugUnitTest
./gradlew --no-daemon -Duser.home=/projects/sandbox/.tc/home :app:assembleDebug :app:assembleRelease :app:assembleDebugAndroidTest :reference-server:build :backend:build :benchmarks:build
```

Both BUILD SUCCESSFUL. Test result files: 447 tests, 0 failures, 0 errors, 0 skipped.

## BackupRestoreTest

| Condition | Result |
|---|---|
| Client tools from `scripts/fetch-postgres-tools.sh` (pg_dump 16.2) via `BACKEND_TEST_PG_BIN` | Executed and passed (real `scripts/backup.sh` and `scripts/restore.sh`). Full `:backend:test`: 45 tests, 0 skipped. |
| No client tools, PostgreSQL available | Reported skipped, message `ENVIRONMENTALLY BLOCKED: ...` listing where it looked. Gradle build succeeds, so the skip must be recorded as blocked, not passed. |
| No client tools with `BACKEND_TEST_REQUIRE_PG_TOOLS=true` | Test fails with the same message, BUILD FAILED. |

Note: in this sandbox a started PostgreSQL does not survive between separate shell invocations, so start the server and run Gradle in the same command.
