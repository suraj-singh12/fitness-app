# Final verification (FEAT-007)

Date: 2026-12-07T18:42Z (UTC), refreshed after the review follow-up (the FEAT-007 run of 409 tests is superseded)
Branch: `product/integration`
Code revision: `e7853de` (the review follow-up commit, `fix: address review findings ...`). The recorded run built the working tree that this commit contains; the commits after it change only documentation, the portal and verification records. The earlier FEAT-007 verification was at `a7878d6`.
Environment: JDK 17.0.2, Gradle 8.13 wrapper with `--no-daemon`, Android SDK platform 36 and build-tools 35/36, PostgreSQL 16.2 from the `pgserver` wheel started by `scripts/test-postgres.sh` (trust auth on 127.0.0.1, port 54329) in the same shell as Gradle. 8 CPUs, Linux. No Android device, no `/dev/kvm`, no container daemon.

## Command

```sh
source /projects/sandbox/.tc/env.sh
export PG_BIN=/projects/sandbox/.tc/pgserver/pgserver/pginstall/bin
eval "$(scripts/test-postgres.sh start)"
./gradlew --no-daemon -Duser.home=/projects/sandbox/.tc/home --continue \
  :app:assembleDebug :app:assembleRelease :app:assembleDebugAndroidTest :app:testDebugUnitTest \
  :core-domain:test :core-recording:test :core-export:test :core-sensors:test :core-sync:test \
  :core-analytics:test :core-maps:test :reference-server:build :backend:build :benchmarks:build
scripts/test-postgres.sh stop
```

## Result

Gradle: `BUILD SUCCESSFUL in 1m 17s`, exit code 0. This run did not use `--rerun-tasks`, so modules whose inputs had not changed since the previous run in the same session reused their earlier result (the module XML below is from the run that last executed each test task; every test source and main source of the changed modules was rebuilt and executed: `:app:testDebugUnitTest`, `:backend:test`, `:core-analytics:test`, `:core-export:test`, `:core-sync:test`).

## Test results (from the JUnit XML in each module's `build/test-results`)

| Task | Result files | Tests | Failures | Errors | Skipped |
|---|---|---|---|---|---|
| `:app:test`DebugUnitTest | 29 | 179 | 0 | 0 | 0 |
| `:backend:test` | 6 | 45 | 0 | 0 | 0 |
| `:core-analytics:test` | 2 | 35 | 0 | 0 | 0 |
| `:core-domain:test` | 3 | 19 | 0 | 0 | 0 |
| `:core-export:test` | 4 | 36 | 0 | 0 | 0 |
| `:core-maps:test` | 3 | 10 | 0 | 0 | 0 |
| `:core-recording:test` | 9 | 51 | 0 | 0 | 0 |
| `:core-sensors:test` | 5 | 23 | 0 | 0 | 0 |
| `:core-sync:test` | 9 | 49 | 0 | 0 | 0 |

Total: 447 tests, 0 failures, 0 errors, 0 skipped. `reference-server` has no tests of its own (`:reference-server:test NO-SOURCE`); its contract is exercised by `core-sync` tests. The backend tests ran against the real PostgreSQL 16 (none skipped; they skip only when `BACKEND_TEST_PG_URL` is unset).

Earlier documentation quoted 50 tests (baseline), 30 backend tests and, at FEAT-007, 409 tests. Those numbers are historical. The 38 tests added by the review follow-up are in `HttpSessionTransportTest`, `ServerAddressTest`, `YouViewModelTest`, `SyncTests`, `RecordingLifecycleTest`, `InsightsComposeTest`, `AuthAndQuotaHardeningTest`, `ImportHardeningTest` and `InsightsTest`. The refresh single-flight test was confirmed to fail when the lock is removed.

## Build artefacts

All of the following were produced: debug APKs (universal, arm64-v8a, armeabi-v7a, x86_64), unsigned release APKs (the same four), and the androidTest APK. `lintVitalRelease` ran as part of `assembleRelease` and passed. SHA-256 values: `docs/verification/artifact-checksums.md`.

## Benchmarks

`:benchmarks:run` was executed separately. Raw output is in `benchmarks/results/2026-12-07-calculation.txt`:

```
# Raw output of ./gradlew :benchmarks:run at a7878d6 (working tree with FEAT-007 documentation changes), 2026-12-07T18:08:51Z
# Host: 8 CPUs, AMD EPYC 7R13 Processor, JDK 17.0.2, shared build sandbox, no device. Synthetic deterministic data, JVM only.
benchmark=calculation points=100000 accepted=100000 rejected=0 elapsedMs=79 memoryDeltaMb=3.42
benchmark=gpx-export points=100000 bytes=12512480 elapsedMs=317
benchmark=gpx-import points=100000 elapsedMs=890
environment=jvm-17.0.2 host-utc-2026-12-07T18:08:46.216358896Z deterministic-synthetic
```

These are JVM timings on synthetic data on a shared sandbox host. They are not device measurements. The Robolectric incremental persistence benchmark (`RecordingPersistenceBenchmarkTest`) runs inside `:app:testDebugUnitTest`; its earlier recorded result is in `benchmarks/results/2026-12-06-calculation.txt`.

## What was not run

- `:app:connectedDebugAndroidTest` and any device test (no device).
- Unmodified `docker compose up` (sandbox podman lacks nftables and scheduled healthchecks; the image and services ran with a host network override, see `docs/verification/container-probe.md`).
- A dependency vulnerability scan.
- Penetration and fuzz tests, soak tests, and load beyond the bounded run in `evidence/backend-load`.

## Other checks in FEAT-007

- Diagrams: five Mermaid sources rendered to SVG with `@mermaid-js/mermaid-cli` 12.2.0 and its headless Chrome (installed with npm from the public registry, the same `mmdc` invocation as `tools/render_diagrams.sh`; the SVG files in `docs/diagrams/` are that tool's output, not hand-written).
- Portal: regenerated with `python3 tools/generate_portal.py` (60 pages). A scripted check of every `href` and `src` in `portal/*.html` found 1369 internal references and 0 missing targets.
- Licence inventory: `tools/licence_inventory.py` over four resolved classpaths.
