# Master project handoff

## Canonical repository and baseline

Canonical development repository: `https://github.com/suraj-singh12/fitness-app`

Default branch: `main`

Baseline tag: `engineering-baseline-1` — engineering baseline only, not a production release.

The published repository uses a sanitized publication history because earlier private engineering history contained reference-derived proprietary carousel assets and package-path material that must not be published. Content baseline before sanitation was private revision `b1a6bab61abea6d374978afe1d65cf958b5299f1`. The private unsanitized repository/bundle remains outside GitHub in the owner's private archive; do not push it.

## Verified implementation baseline

Before sanitization, a fresh clone of private revision `b1a6bab61abea6d374978afe1d65cf958b5299f1` completed the full build with 50 automated tests and 0 failures/errors. Sanitization removed reference forensic material and machine-specific raw runtime logs; it did not intentionally change application source behavior. Re-run the full verification command on the published baseline before new feature work.

## What exists

A multi-module offline-first fitness application with foreground recording, incremental crash-recovery persistence, sport-aware metrics, MapLibre rendering, GPX/TCX/FIT-subset interoperability, durable sync client, encrypted backup, BLE heart-rate implementation, Health Connect export integration, analytics, goals, saved routes, owner-controlled reference sync, privacy hardening, tests, benchmarks, documentation portal and engineering handoff documentation.

## Runtime truth

No application runtime video exists. A prior emulator attempt failed environmentally because the nested Apple VM had no hardware acceleration and Android never completed boot. Physical-device or accelerated-emulator acceptance remains mandatory.

## Recommended development sequence

1. Comprehensive Android runtime acceptance and defect triage.
2. Recording lifecycle/reliability verification on physical hardware.
3. GPS field accuracy and long-duration battery/thermal/database measurement.
4. Production UI/UX and accessibility hardening.
5. Map renderer evaluation, offline packaging and attribution/tile-policy review.
6. BLE hardware and Health Connect provider acceptance.
7. Interoperability expansion and FIT licensing decision.
8. Backend authentication/synchronization production design.
9. Security/privacy/dependency review.
10. Release signing/deployment readiness only after the above evidence exists.

## Architectural invariants

- `RecordingService` is authoritative for active recording state.
- UI observes `RecordingStateCenter` rather than owning contradictory recording state.
- Recording samples are append-only rows; no whole-session rewrite amplification.
- Finished activity writes are transactional and idempotent through stable IDs.
- Original observations are immutable; metadata edits do not alter samples.
- Schema changes require explicit migrations and fixture tests.
- Health/location data leaves the device only through explicit user action.
- Online map tiles are opt-in and disabled by default.
- FIT remains unimplemented until licensing review.
- Reference sync is local contract-test infrastructure, not production deployment.

## Required workflow

Use one focused branch per GitHub issue and one scoped pull request back to `main`. Do not commit uncontrolled feature work directly to `main`. Do not merge without explicit owner approval. Update docs, feature matrix, issue register and generated portal with behavior changes. Avoid unnecessary CI runs and paid services.

## Documentation entry points

- Overview/build: `README.md` and `START_HERE.md`
- Feature truth: `FEATURE_MATRIX.md`
- Outstanding work: `OUTSTANDING_ISSUES.md`
- Architecture: `docs/architecture/system-architecture.md`
- Mechanisms/workflows: `docs/architecture/mechanism-catalogue.md`
- Data/schema: `docs/architecture/data-architecture.md`
- Algorithms: `docs/algorithms/activity-calculations.md`
- Security/privacy/release: `docs/security/privacy-and-release.md`
- Testing/acceptance: `docs/testing/testing-guide.md`
- Dependencies/licensing: `docs/development/dependencies.md`
- Offline portal: `portal/index.html` after running `python3 tools/generate_portal.py`

## Stage 1 and Stage 5 contracts and analytics (FEAT-003)

`core-analytics` holds the pure training-intelligence engine (ADR 0007, `docs/algorithms/training-analytics.md`). The sync contract (OpenAPI in `docs/api/openapi.yaml`, DTOs and `ConflictResolver` in `core-sync`, ADR 0008 and 0009, `docs/architecture/canonical-data-model.md`) is ready for the backend. Neither is wired into the app yet (OI-123). Regenerate golden fixtures with `python3 tools/golden/generate_analytics_fixtures.py`; validate the API with `PYTHONPATH=<dir with openapi-spec-validator, jsonschema, pyyaml> python3 tools/validate_openapi.py`.

## Premium frontend, training domain (FEAT-006)

The launcher is now `ui/AppActivity`, a Compose shell with five tabs (Today, Activities, Record, Training, You). See `docs/architecture/ui-architecture.md` and `docs/design/design-system.md`. The old View `MainActivity` is removed: sensors, saved routes and file import are Compose screens opened from You, Health Connect export is on the activity detail, and the notification discard opens `AppActivity` (OI-134 closed apart from device checks). Schema v11 adds `training_docs` (workouts and plans, backend-shaped JSON, dirty flags) and `athlete_profile`. Pure workout, plan, adherence and step guidance logic is in `core-domain/Training.kt`. Sync of workouts and plans is not implemented (OI-135). The reference study is in `docs/reference/reference-derived-understanding.md`; the owner's archive was never copied into the repository. UI evidence is Robolectric and compiled androidTest only (OI-105). Open: OI-134 to OI-139.
