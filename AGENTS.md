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
- FIT remains unimplemented until licensing review is recorded in an ADR.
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
  :core-sync:test :core-maps:test :reference-server:build :benchmarks:build
```

Physical-device evidence must follow `docs/testing/testing-guide.md` and record revision, APK hash, device/OS, date and limitations.

## Live Project Tracker Standard

**Before work**, read the mandatory records and [live tracker](RECOVERY_STATE.md), then [handoff](MASTER_PROJECT_HANDOFF.md), [SOP](docs/SOP.md), [system map](user-docs/SYSTEM_MAP.md) and the [owner guides](user-docs/README.md). Reconcile them with live refs, PRs, issues, the implementation and relevant evidence. Identify design intent, constraints, owners and approvals. Reopen a settled decision only with a recorded reason.

**At each meaningful milestone**, update the owning record. Date the outcome, link evidence and record the decision, rationale, remaining risk and next action. Preserve prior entries. Keep credentials and private data out of Git. Separate proposals from owner approvals, and planned, in progress, blocked and completed work. Track implementation, merge, release, deployment or installation and independent verification separately. Distinguish production from development and software checks from hardware or field acceptance.

**Before handoff**, record results, skipped checks, limitations, dependencies, responsible person and the exact next action with its acceptance criterion. The next agent must be able to resume from this repository alone. **A task is not complete until its relevant project records are current.**

After every merge to `main`, compare the landed revision to its previous tip. Review affected engineering docs, owner guides, diagrams, commands and tracker entries. Correct discrepancies through the usual review path. Confirm a clean review without creating a bookkeeping commit.
