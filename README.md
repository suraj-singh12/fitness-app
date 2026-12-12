# Recovered Fitness

An independently engineered, offline-first Android fitness and activity-tracking application.

The current Android candidate is on [draft PR #22](https://github.com/suraj-singh12/fitness-app/pull/22), stacked on #17. [Install the debug APK or review the running app](evidence/athlete-measurements/README.md). [Software qualification, GPS replay and outstanding acceptance gates](docs/verification/athlete-acceptance.md).

## Capabilities

- Foreground GPS activity recording with start, pause, resume, lap, stop, discard, quality filtering, optional auto-pause and interruption recovery. Twelve sports, manual activity entry and session RPE.
- Sport-aware distance, speed, pace, moving time, elevation and split calculations.
- Incremental SQLite persistence (schema v17), explicit migrations, transactional saves, activity history, editing, deletion, goals and saved routes.
- Compose five-tab UI (Today, Activities, Record, Training, You) with light and dark themes, activity charts with a map cursor, and Insights (separate RPE, Edwards and Banister load trends, grade-adjusted running pace, personal bests, critical speed and power, zones, normalized power, race estimates, drift, decoupling).
- Structured workouts, plans, a month calendar, adherence and recovery weeks, with step guidance and cues while recording.
- MapLibre map rendering with privacy-preserving offline geometry and user-controlled online-tile opt-in.
- GPX, TCX and FIT (independent subset) import and export, with sport and sub sport, laps, privacy zones and start/end hiding on export; full JSON export and passphrase-encrypted backup.
- Bluetooth Low Energy heart rate, cycling speed and cadence, cycling power and running speed and cadence.
- Health Connect exercise, distance and heart-rate export through official AndroidX APIs.
- Optional sync with an owner-controlled backend (`backend/`: Ktor, PostgreSQL) through a durable outbox scoped per account and server, a consent dialog before any existing local data is uploaded, Keystore-encrypted tokens and a document change feed.
- Pure JVM algorithm modules, Robolectric tests, backend integration tests on real PostgreSQL, prepared instrumented tests and deterministic benchmarks.

## Current acceptance status

The [current workflow matrix](docs/verification/athlete-acceptance.md) identifies the tested source, the installed Android journeys, and remaining physical-device, service and signing gates. [Issue #16](https://github.com/suraj-singh12/fitness-app/issues/16) is the master tracker. Previous candidates and their results are retained in [verification history](docs/verification/final-verification.md).

## Architecture

The project is a Kotlin multi-module Gradle build:

| Module | Responsibility |
|---|---|
| `app/` | Compose UI, foreground service, SQLite adapter, BLE transport, MapLibre rendering, sync client, Health Connect, sharing and settings |
| `core-domain/` | validated platform-independent domain models, workouts and plans |
| `core-recording/` | recording state machine, calculations, ingestion policy |
| `core-analytics/` | training load, best efforts, critical speed, drift and decoupling |
| `core-export/` | GPX/TCX/FIT codecs, import validation, full export, encrypted backup |
| `core-sensors/` | Bluetooth SIG parsers and heart-rate analytics |
| `core-sync/` | sync contract, conflict resolution, sync engine and HTTP client |
| `core-maps/` | geographic bounds, antimeridian handling, simplification, map style generation |
| `backend/` | persistent sync and account service (Ktor, PostgreSQL, Flyway) |
| `reference-server/` | in-memory contract-test server, not production infrastructure |
| `benchmarks/` | deterministic performance harness |

Architectural invariants and detailed mechanisms: `docs/architecture/system-architecture.md`, `docs/architecture/mechanism-catalogue.md`, `docs/architecture/workflow-catalogue.md`, `docs/architecture/data-architecture.md`. Diagrams are in `docs/diagrams/` (Mermaid source and SVG rendered with the official Mermaid CLI).

## Build

Requirements:

- Java 17
- Android SDK with platform 36
- `ANDROID_HOME` set to the SDK location

```sh
./gradlew --no-daemon :app:assembleDebug :app:assembleRelease :app:assembleDebugAndroidTest \
  :app:testDebugUnitTest :core-domain:test :core-recording:test :core-export:test \
  :core-sensors:test :core-sync:test :core-analytics:test :core-maps:test \
  :reference-server:build :backend:build :benchmarks:build
```

`:backend:test` needs PostgreSQL: run `scripts/test-postgres.sh start` (it fetches a pinned, checksum-verified PostgreSQL 16.2 on Linux x86_64) and `eval` its output in the same shell as Gradle (see `docs/development/build-and-development.md`). After `:app:assembleRelease`, run `scripts/check-release-r8.sh`. Dependency verification is on (`gradle/verification-metadata.xml`).

APKs are written to `app/build/outputs/apk/debug/` (universal and per-ABI). Install `app-universal-debug.apk` on a test phone. The release build (`app/build/outputs/apk/release/app-universal-release-unsigned.apk`) is minified with R8 and unsigned, so it must be signed by the owner before it can be installed, and must not be distributed. APK files are git-ignored. SHA-256 values for the last verified build are in `docs/verification/artifact-checksums.md`.

See `docs/development/build-and-development.md` for workflow and branching rules.

## Documentation

Start with:

1. `START_HERE.md`
2. `MASTER_PROJECT_HANDOFF.md` (exact revisions and how to resume)
3. `FEATURE_MATRIX.md` and `OUTSTANDING_ISSUES.md`
4. `docs/user/user-manual.md` and `docs/user/troubleshooting.md`
5. `docs/testing/testing-guide.md` and `docs/testing/physical-device-acceptance.md`
6. `docs/security/security-privacy-audit.md`
7. `docs/api/README.md`

The offline portal is generated with:

```sh
python3 tools/generate_portal.py
```

Open `portal/index.html` after generation. Markdown remains authoritative.

## Privacy and security

The application is offline-first. Location and health data are stored locally. Export, sharing and synchronization are explicit user-controlled actions. Online map tiles are disabled by default because tile requests can expose coarse viewport information. Android backup and cleartext traffic are disabled in release builds. See `docs/security/privacy-and-release.md` and `docs/security/security-privacy-audit.md`.

## Dependencies and attribution

Third-party dependencies and licence notes are documented in `docs/development/dependencies.md`, with a generated inventory in `docs/development/dependency-licences.md`. Map data, when online tiles are enabled, is provided by OpenStreetMap contributors and subject to the OpenStreetMap attribution and tile-use requirements. This repository does not bundle OpenStreetMap tile data.

## License

No open-source license has been selected. All rights are reserved unless the owner explicitly adds a license later.
