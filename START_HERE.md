# START HERE: independent fitness application

## Current truth

The continuation candidate in PR #17 passed 562 tests with one optional fixture skipped in both the workspace and a fresh checkout. The backend passed 114 end-to-end checks. See `docs/verification/final-verification.md` for the current evidence.

This repository contains an independently implemented Kotlin/Android fitness and activity-tracking application with its own backend. It is not a clone of any reference package, does not use a reference identity, and does not claim proprietary functional equivalence.

Implemented and verified by automated tests (552 tests, 0 failures, also from a fresh clone; see `docs/verification/final-verification.md` and, per requirement, `docs/verification/traceability-matrix.md`):

- Multi-module Kotlin build with committed Gradle wrapper.
- Authoritative foreground recording service with a single ordered persistence worker (no database work on the main thread), pure state machine, quality gate, pause, auto-pause, laps, interruption recovery, twelve sports, manual entry and session RPE.
- Incremental SQLite persistence, transactional storage and explicit migrations through schema v14.
- Compose five-tab UI (Today, Activities, Record, Training, You) with sensors, routes, import, Health Connect and settings screens. The old View `MainActivity` is gone; the launcher is `ui/AppActivity`.
- Activity detail with charts and a map cursor, Insights (separate RPE, Edwards and Banister load trends, grade-adjusted running pace, personal bests, critical speed and power, zones, race estimates, drift, decoupling) with insufficiency states.
- Workouts, plans, month calendar, adherence and recovery weeks, with step guidance and cues.
- MapLibre track rendering with offline geometry fallback and opt-in online tiles.
- GPX, TCX and FIT (independent subset) import and export from the activity detail, privacy zones and start/end hiding on export, full JSON export, encrypted backup.
- BLE heart rate, cycling speed and cadence, cycling power and running speed and cadence.
- Health Connect export through official AndroidX APIs.
- Persistent backend (`backend/`: Ktor, PostgreSQL, Flyway; 114 of 114 end to end checks) and an Android sync client (outbox scoped per account and server, consent before uploading local data, WorkManager, Keystore token vault, document change feed).
- Release build minified with R8 (unsigned), Gradle dependency verification, OSV, trivy and gitleaks scans.

Not accepted: everything that needs a device or a deployment. No physical device or accelerated emulator was available. Unverified: real recording, permissions, process death and reboot recovery, GPS accuracy, BLE sensors, Health Connect provider, map rendering, accessibility, battery and thermal behaviour, Keystore and WorkManager, release signing, Docker image and production backend deployment. See `docs/verification/acceptance-status.md`.

Not built: social features, route planning, offline map packs, spoken cues, lap export, per-account training documents (issue #15). Database encryption was evaluated and not implemented (ADR 0016). The privacy policy is a draft with items for the owner.

## Build and test

Requirements: Java 17, Android SDK platform 36, `ANDROID_HOME` set.

```sh
./gradlew --no-daemon :app:assembleDebug :app:assembleRelease :app:assembleDebugAndroidTest \
  :app:testDebugUnitTest :core-domain:test :core-recording:test :core-export:test \
  :core-sensors:test :core-sync:test :core-analytics:test :core-maps:test \
  :reference-server:build :backend:build :benchmarks:build
```

Backend tests need PostgreSQL; use `scripts/test-postgres.sh` in the same shell (details in `docs/development/build-and-development.md`). Then run `scripts/check-release-r8.sh` and, for the backend end to end check, `scripts/backend-e2e.sh`. In the project sandbox, run `source /projects/sandbox/.tc/env.sh` first.

APKs: install `app/build/outputs/apk/debug/app-universal-debug.apk`; the unsigned release is `app/build/outputs/apk/release/app-universal-release-unsigned.apk`. Checksums: `docs/verification/artifact-checksums.md`. Benchmarks: `./gradlew :benchmarks:run`, results in `benchmarks/results/`.

## Where to go next

| Need | File |
|---|---|
| Exact state, revisions, how to resume | `MASTER_PROJECT_HANDOFF.md` |
| What works and how well it is proven | `FEATURE_MATRIX.md` |
| Open work | `OUTSTANDING_ISSUES.md`, `docs/verification/issue-reconciliation.md`, GitHub master tracker #16 |
| Requirement traceability and evidence | `docs/verification/traceability-matrix.md`, `docs/verification/evidence-index.md` |
| Device testing | `docs/testing/physical-device-acceptance.md` |
| Using the app | `docs/user/user-manual.md`, `docs/user/troubleshooting.md` |
| Architecture, mechanisms, workflows | `docs/architecture/` |
| API | `docs/api/README.md`, `docs/api/openapi.yaml` |
| Security and privacy | `docs/security/security-assessment.md`, `docs/security/security-privacy-audit.md` |
| Licences | `docs/development/dependency-licences.md` |

## Repository map

- `app/`: Compose UI, foreground service, database, BLE, maps, Health Connect, sync client.
- `core-domain/`, `core-recording/`, `core-analytics/`, `core-export/`, `core-sensors/`, `core-sync/`, `core-maps/`: platform-independent logic.
- `backend/`: persistent sync and account service. `reference-server/`: in-memory contract-test server.
- `benchmarks/`: deterministic benchmark harness and recorded results.
- `docs/`: architecture, algorithms, API, ADRs, diagrams, interoperability, operations, security, testing, user guides, verification.
- `tools/`: portal generator (`generate_portal.py`), diagram renderer (`render_diagrams.sh`), licence inventory, OpenAPI validator, golden fixture generators.
- `portal/`: generated offline documentation (regenerate with `python3 tools/generate_portal.py`).

## Mandatory boundary rules

Do not copy proprietary implementation, assets, credentials or access-control mechanisms. Do not contact proprietary backends or use real user data. Do not claim equivalence. Keep original observations immutable unless the user explicitly deletes an activity. The reference study is recorded in `docs/reference/reference-derived-understanding.md` and `docs/reference/reference-reconciliation.md` (apktool and jadx output kept outside the repository, structure only); REA and Craft Anything are available through local Codex Cloud stdio adapters. See `docs/reference/reference-tool-availability.md` for which APK each probe used.
