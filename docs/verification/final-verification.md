# Final verification (FEAT-007)

Date: 2026-12-07T18:18:29Z (UTC)
Branch: `product/integration`
Code revision: `a7878d60ae54a92059df58c76dfa5081e3d29574` (`a7878d6`). The FEAT-007 working tree changed only documentation, diagrams, `tools/` scripts and `benchmarks/results/`. No file under `app/`, `backend/` or `core-*/` differed from that commit (checked with `git diff --stat a7878d6 -- app backend core-domain core-recording core-analytics core-export core-sensors core-sync core-maps reference-server benchmarks/src`, empty).
Environment: JDK 17.0.2, Gradle 8.13 wrapper with `--no-daemon`, Android SDK platform 36 and build-tools 35/36, PostgreSQL 16.2 from the `pgserver` wheel started by `scripts/test-postgres.sh` (trust auth on 127.0.0.1, port 54329) in the same shell as Gradle. 8 CPUs, Linux. No Android device, no `/dev/kvm`, no container daemon.

## Command

```sh
source /projects/sandbox/.tc/env.sh
export PG_BIN=/projects/sandbox/.tc/pgserver/pgserver/pginstall/bin
eval "$(scripts/test-postgres.sh start)"
./gradlew --no-daemon -Duser.home=/projects/sandbox/.tc/home --rerun-tasks \
  :app:assembleDebug :app:assembleRelease :app:assembleDebugAndroidTest :app:testDebugUnitTest \
  :core-domain:test :core-recording:test :core-export:test :core-sensors:test :core-sync:test \
  :core-analytics:test :core-maps:test :reference-server:build :backend:build :benchmarks:build
scripts/test-postgres.sh stop
```

## Result

Gradle: `BUILD SUCCESSFUL in 1m 46s`, `174 actionable tasks: 174 executed`, exit code 0. `--rerun-tasks` forced every task to execute, so no result came from a cache.

## Test results (from the JUnit XML in each module's `build/test-results`)

| Task | Result files | Tests | Failures | Errors | Skipped |
|---|---|---|---|---|---|
| `:app:test`DebugUnitTest | 28 | 168 | 0 | 0 | 0 |
| `:backend:test` | 5 | 32 | 0 | 0 | 0 |
| `:core-analytics:test` | 2 | 33 | 0 | 0 | 0 |
| `:core-domain:test` | 3 | 19 | 0 | 0 | 0 |
| `:core-export:test` | 3 | 30 | 0 | 0 | 0 |
| `:core-maps:test` | 3 | 10 | 0 | 0 | 0 |
| `:core-recording:test` | 9 | 51 | 0 | 0 | 0 |
| `:core-sensors:test` | 5 | 23 | 0 | 0 | 0 |
| `:core-sync:test` | 8 | 43 | 0 | 0 | 0 |

Total: 409 tests, 0 failures, 0 errors, 0 skipped. `reference-server` has no tests of its own (`:reference-server:test NO-SOURCE`); its contract is exercised by `core-sync` tests. The backend tests ran against the real PostgreSQL 16 (none skipped; they skip only when `BACKEND_TEST_PG_URL` is unset).

Earlier documentation quoted 50 tests (baseline) and 30 backend tests. Those numbers are historical.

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
- `docker build` and `docker compose up` (no container daemon).
- A dependency vulnerability scan.
- Any load, penetration or fuzz test.

## Other checks in FEAT-007

- Diagrams: five Mermaid sources rendered to SVG with `@mermaid-js/mermaid-cli` 12.2.0 and its headless Chrome (installed with npm from the public registry, the same `mmdc` invocation as `tools/render_diagrams.sh`; the SVG files in `docs/diagrams/` are that tool's output, not hand-written).
- Portal: regenerated with `python3 tools/generate_portal.py` (60 pages). A scripted check of every `href` and `src` in `portal/*.html` found 1369 internal references and 0 missing targets.
- Licence inventory: `tools/licence_inventory.py` over four resolved classpaths.
