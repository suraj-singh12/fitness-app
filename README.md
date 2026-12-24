# Recovered Fitness

[Owner guides](user-docs/README.md) · [Tracker](RECOVERY_STATE.md) · [Handoff](MASTER_PROJECT_HANDOFF.md) · [SOP](docs/SOP.md)

An independently engineered, offline-first Android fitness and activity-tracking application.

This repository is an engineering baseline, not a production release. It does not claim equivalence with any proprietary fitness application and does not use a proprietary application identity, private backend, copied proprietary assets, copied proprietary implementation, or embedded third-party credentials.

## Capabilities

- Foreground GPS activity recording with start, pause, resume, stop, discard, quality filtering and interruption recovery.
- Sport-aware distance, speed, pace, moving time, elevation and split calculations.
- Incremental SQLite persistence, explicit migrations, transactional saves, activity history, editing, deletion, goals and saved routes.
- osmdroid/OpenStreetMap map rendering with privacy-preserving offline geometry and user-controlled online-tile opt-in.
- GPX and TCX import/export with validation and hardened XML parsing.
- Bluetooth Low Energy heart-rate scanning, connection, parsing and local sample persistence.
- Health Connect exercise, distance and heart-rate export through official AndroidX APIs.
- Activity analytics, weekly progress, personal records, heart-rate zone summaries, goals and routes.
- Owner-controlled reference synchronization server/client for contract testing, including authentication, retry, idempotency and conflict behavior.
- Pure JVM algorithm modules, Robolectric persistence tests, prepared instrumented tests and deterministic benchmarks.

## Current acceptance status

Build and automated verification are strong for an engineering baseline. Production acceptance is explicitly incomplete because responsive Android runtime evidence, hardware BLE validation, Health Connect provider validation, field accuracy, long-duration battery/thermal measurement, accessibility audit, release signing and production deployment review remain outstanding.

No runtime video is currently claimed. Prior runtime verification was environmentally blocked by an unaccelerated nested emulator that never completed Android boot; only a sanitized summary is retained in `evidence/runtime/README.md`.

## Architecture

The project is a Kotlin multi-module Gradle build:

| Module | Responsibility |
|---|---|
| `app/` | Android UI, foreground service, SQLite adapter, BLE transport, osmdroid rendering, Health Connect, sharing and settings |
| `core-domain/` | validated platform-independent domain models |
| `core-recording/` | recording state machine, calculations, ingestion policy and analytics |
| `core-export/` | GPX/TCX codecs and import validation |
| `core-sensors/` | Bluetooth SIG heart-rate parser and heart-rate analytics |
| `core-sync/` | synchronization contracts, retry queue and reference client |
| `core-maps/` | geographic bounds, antimeridian handling and simplification |
| `reference-server/` | local owner-controlled contract-test server, not production infrastructure |
| `benchmarks/` | deterministic performance harness |

Architectural invariants and detailed mechanisms are documented in `docs/architecture/system-architecture.md`, `docs/architecture/mechanism-catalogue.md` and `docs/architecture/data-architecture.md`.

## Build

Requirements:

- Java 17
- Android SDK with platform 36
- `ANDROID_HOME` set to the SDK location

```sh
./gradlew --no-daemon :app:assembleDebug \
  :app:assembleRelease :app:assembleDebugAndroidTest \
  :app:testDebugUnitTest :core-recording:test :core-export:test \
  :core-sensors:test :core-sync:test :core-maps:test \
  :reference-server:build :benchmarks:build
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`. The release build is unsigned and must not be distributed.

See `docs/development/build-and-development.md` for workflow and branching rules.

## Documentation

Start with:

1. `START_HERE.md`
2. `MASTER_PROJECT_HANDOFF.md`
3. `FEATURE_MATRIX.md`
4. `OUTSTANDING_ISSUES.md`
5. `docs/testing/testing-guide.md`

The offline portal is generated with:

```sh
python3 tools/generate_portal.py
```

Open `portal/index.html` after generation. Markdown remains authoritative.

## Privacy and security

The application is offline-first. Location and health data are stored locally. Export, sharing and synchronization are explicit user-controlled actions. Online map tiles are disabled by default because tile requests can expose coarse viewport information. Backup and cleartext traffic are disabled. See `docs/security/privacy-and-release.md`.

## Dependencies and attribution

Third-party dependencies and license notes are documented in `docs/development/dependencies.md`. Map data, when online tiles are enabled, is provided by OpenStreetMap contributors and subject to the OpenStreetMap attribution and tile-use requirements. This repository does not bundle OpenStreetMap tile data.

## License

No open-source license has been selected. All rights are reserved unless the owner explicitly adds a license later.
