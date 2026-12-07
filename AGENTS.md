# Agent instructions

Canonical repository: `https://github.com/suraj-singh12/fitness-app`

This is a private independent Android engineering project. Treat source, documentation, test evidence and owner data as confidential.

## Mandatory boundaries

- Never publish artifacts or documentation outside the owner-authorized repository.
- Never contact production third-party services or use real user data without explicit authorization.
- Never copy proprietary implementation, proprietary assets, extracted credentials or access-control mechanisms.
- Independent application identity is `com.recoveredfitness.app`; never impersonate another application.
- Never claim equivalence with any proprietary application.
- Never fabricate runtime, hardware, battery, accessibility or field-accuracy evidence.
- Do not select or change the project license without explicit owner authorization.
- Do not merge pull requests without explicit owner approval.

## Required reading order

1. `README.md`
2. `START_HERE.md`
3. `MASTER_PROJECT_HANDOFF.md`
4. `FEATURE_MATRIX.md` and `OUTSTANDING_ISSUES.md`
5. `docs/architecture/system-architecture.md`
6. `docs/architecture/mechanism-catalogue.md`
7. `docs/architecture/data-architecture.md`
8. `docs/algorithms/activity-calculations.md`
9. `docs/interoperability/activity-formats.md`
10. `docs/security/privacy-and-release.md`
11. `docs/testing/testing-guide.md`
12. `docs/development/build-and-development.md`

## Architectural invariants

- `RecordingService` is authoritative for active recording state; UI observes `RecordingStateCenter`.
- Active recording samples are append-only rows; do not reintroduce whole-session JSON rewrite amplification.
- Finished activity writes must be transactional and idempotent through stable IDs.
- Original observations are immutable; metadata editing must not rewrite samples.
- Database schema changes require explicit migration and fixture tests.
- Location/health data never leaves the device except explicit user-controlled export/share/sync.
- Online map tiles remain disabled by default unless the user opts in.
- FIT is an independent minimal subset (ADR 0011); do not add the Garmin SDK without owner approval of its licence.
- `reference-server/` is local contract-test infrastructure, not production deployment.

## Development workflow

- Use a focused feature/fix branch for each GitHub issue; do not commit feature work directly to `main`.
- Open an appropriately scoped pull request to `main`; owner approval is required before merge.
- Keep business rules in pure Kotlin modules and Android adaptation in `app/`.
- Preserve deterministic JVM tests. Use synthetic clocks, trajectories and sensor bytes.
- Update `FEATURE_MATRIX.md`, `OUTSTANDING_ISSUES.md`, handoff/docs and generated portal when behavior or acceptance status changes.
- Do not hide incomplete behavior behind placeholders, fake success or silent exceptions.
- Avoid unnecessary GitHub Actions and paid services.

## Verification

Use Java 17 and Android SDK platform 36.

```sh
./gradlew --no-daemon :app:assembleDebug :app:assembleRelease \
  :app:assembleDebugAndroidTest :app:testDebugUnitTest \
  :core-recording:test :core-export:test :core-sensors:test \
  :core-sync:test :core-analytics:test :core-maps:test :reference-server:build :backend:build :benchmarks:build
```

Physical-device evidence must follow `docs/testing/testing-guide.md` and record revision, APK hash, device/OS, date and limitations.
