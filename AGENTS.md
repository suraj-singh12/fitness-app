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
5. `docs/verification/acceptance-status.md`, `docs/verification/final-verification.md`, `docs/verification/traceability-matrix.md` and `docs/verification/evidence-index.md`
6. `docs/architecture/system-architecture.md`
7. `docs/architecture/mechanism-catalogue.md` and `docs/architecture/workflow-catalogue.md`
8. `docs/architecture/data-architecture.md`
9. `docs/algorithms/` (activity calculations, training analytics, plan calendar, sport taxonomy)
10. `docs/interoperability/activity-formats.md`
11. `docs/security/privacy-and-release.md` and `docs/security/security-privacy-audit.md`
12. `docs/testing/testing-guide.md` and `docs/testing/physical-device-acceptance.md`
13. `docs/development/build-and-development.md`

## Architectural invariants

- `RecordingService` is authoritative for active recording state; UI observes `RecordingStateCenter`.
- Active recording samples are append-only rows; do not reintroduce whole-session JSON rewrite amplification.
- Finished activity writes must be transactional and idempotent through stable IDs.
- Original observations are immutable; metadata editing must not rewrite samples.
- Database schema changes require explicit migration and fixture tests.
- Location/health data never leaves the device except explicit user-controlled export/share/sync.
- Online map tiles remain disabled by default unless the user opts in.
- FIT is an independent minimal subset (ADR 0011); do not add the Garmin SDK without owner approval of its licence.
- `reference-server/` is local contract-test infrastructure, not production deployment. `backend/` is the persistent service. The sync contract is `docs/api/openapi.yaml`.
- The launcher is the Compose `ui/AppActivity`. The View `MainActivity` no longer exists; do not reintroduce Views.
- Sync is off until the user signs in. Tokens are stored only through `TokenVault`. Never log passwords or tokens.
- Sign-out calls the server logout first; sync bookkeeping is scoped per account and server (`SyncCoordinator`, ADR 0015); signing in never uploads existing local activities without the consent dialog, and a failed sign in keeps the old session; token refresh is single-flight (`HttpSyncTransport`). The server address policy lives only in `ServerAddress` and must agree with the manifest (release is https only).
- Schema is at v17. A schema change needs a new entry in `SchemaMigrations`, a fixture or upgrade test and `docs/architecture/data-architecture.md`.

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
  :app:assembleDebugAndroidTest :app:testDebugUnitTest :core-domain:test \
  :core-recording:test :core-export:test :core-sensors:test \
  :core-sync:test :core-analytics:test :core-maps:test :reference-server:build :backend:build :benchmarks:build
```

Backend tests need PostgreSQL: run `scripts/test-postgres.sh start` (set `PG_BIN`) and `eval` its output in the same shell as Gradle. In the project sandbox run `source /projects/sandbox/.tc/env.sh` first and use `-Duser.home=/projects/sandbox/.tc/home`. Gradle dependency verification is on (`gradle/verification-metadata.xml`); after changing a dependency regenerate it as described in `docs/security/release-hardening.md`. After `:app:assembleRelease` run `scripts/check-release-r8.sh`. Run backend tests with `BACKEND_TEST_REQUIRE_PG_TOOLS=true` so a missing `pg_dump` fails instead of skipping. Before a handoff, verify from a fresh `git clone` with an empty `GRADLE_USER_HOME`: the workspace build directory can hide missing dependencies (OI-158). Report results in the six classes Passed, Failed, Not executed, Environmentally blocked, Hardware-dependent, Awaiting owner. Render diagrams with `tools/render_diagrams.sh` and regenerate the portal with `python3 tools/generate_portal.py`.

Physical-device evidence must follow `docs/testing/testing-guide.md` and record revision, APK hash, device/OS, date and limitations.

## Reference investigation boundary

The owner supplied a reference application package and named two investigation tools (REA and ArtCraft-REA). Studying a reference to understand requirements, workflows and engineering practice is allowed. Copying code, decompiled source, assets, credentials, private endpoints or protections is not. REA and Craft Anything are available via local stdio MCP in Codex Cloud. Record which artifact and SHA-256 were inspected. See `docs/reference/reference-tool-availability.md`. apktool and jadx output from the owner's XAPK lives outside the repository (`/projects/sandbox/.tc/ref/`) and must never be committed. The owner's original investigation archive was never available. A bounded static study of the owner's local XAPK is recorded in `docs/reference/reference-derived-understanding.md`; the archive itself must stay outside the repository. The current Codex Cloud continuation verified the supplied Drive XAPK and inspected its base APK with REA. Label every reference-derived statement with an evidence class (directly observed, static, public doc, inference, independent).

## Documentation duties

When behaviour or acceptance status changes, update in the same change: `FEATURE_MATRIX.md`, `OUTSTANDING_ISSUES.md`, `MASTER_PROJECT_HANDOFF.md`, the relevant `docs/` pages, the diagrams (`.mmd` and rendered `.svg`), `docs/verification/acceptance-status.md`, then regenerate the portal. Never mark a hardware-dependent item accepted without the evidence record described in `docs/testing/physical-device-acceptance.md`. Do not use em dashes in written content.
