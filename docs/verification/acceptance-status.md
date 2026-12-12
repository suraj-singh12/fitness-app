# Acceptance status

See [current software qualification and remaining gates](athlete-acceptance.md) for PR #22. The historical table below describes earlier testing.

Status words:

- **accepted**: criteria met with evidence of the kind the criteria require.
- **automated only**: covered by JVM, Robolectric or backend integration tests. Sufficient for logic, not for anything that depends on a device, sensor, provider or network environment.
- **awaiting device**: needs the procedure in `docs/testing/physical-device-acceptance.md`.
- **awaiting owner**: needs an owner decision, key, host or review.
- **not built**: not implemented.

Rule: nothing that depends on hardware is marked accepted. The original local environment had no accelerated emulator. Subsequent instrumented Android results are reported per candidate. Evidence for each row is in `FEATURE_MATRIX.md`, the tests named there, and `docs/verification/final-verification.md`.

## Product areas

See [Focused Performance native acceptance](../design/focused-performance-native.md) for evidence tied to the native candidate.

| Area | Status | Basis | Next step | Issue |
|---|---|---|---|---|
| Recording state machine, time semantics, calculations | automated only | JVM synthetic-clock and golden tests | D-03, D-07 | #2, #7 |
| Foreground service, notification, permissions, process death, reboot | awaiting device | Robolectric sticky and explicit service restart tests, workout and pause recovery with real SQLite fixtures | D-02 to D-06 | #7 |
| GPS accuracy per sport | awaiting device | none | D-07, D-08 | #2 |
| Persistence, migrations through v17, transactional save | automated only | Robolectric with real SQLite fixtures (reconstructed, not from shipped builds) | D-18 | #3 |
| Compose UI, five tabs, navigation | automated only | Robolectric Compose tests, compiled androidTest | D-01, D-09, D-20, D-22 | #3, #6 |
| Training intelligence screens (zones, power, race estimates, separate load models, grade-adjusted pace, recovery rules) | automated only | Robolectric Compose tests and JVM tests, compiled androidTest; `docs/design/frontend-audit.md` | D-23 to D-28, D-20 | #4, #6 |
| Accessibility (TalkBack, scanner, font scale, rotation) | awaiting device | contrast calculated, semantics tested | D-20 | #6 |
| MapLibre rendering, attribution, offline style | awaiting device | style and GeoJSON unit tests | D-09, D-10 | #1 |
| Tile provider, offline packs | awaiting owner | none chosen | decision | #1 |
| GPX, TCX import and export | automated only | round trip, XXE, size, diagnostics | D-11 | #5 |
| FIT subset | automated only | own vectors, no real device files | D-12, ADR 0011 review | #5 |
| BLE heart rate | awaiting device | parser and reconnect JVM tests | D-13 | #4 |
| BLE cycling speed, cadence, power, running | awaiting device | parser and Robolectric hub tests | D-14 | #4 |
| Health Connect export | awaiting device | mapping and duplicate tests | D-15 | #12 |
| Training load, insights, critical speed, drift | automated only | golden tests against an independent Python generator. Formulas need domain review (OI-124) | domain review | #2 |
| Workouts, plans, calendar, adherence | automated only | JVM and Robolectric | D-03 | #3 |
| Backend (accounts, sync, REST) | automated only | 48 integration tests on real PostgreSQL 16, including refresh races, invalid-token limits, account quotas and concurrent pushes. `scripts/backend-e2e.sh` (114 checks: restart, backup and restore, database outage, deletion, isolation, conflicts) and `scripts/backend-load.sh` (4000 requests, 0 errors) against the real distribution, evidence in `evidence/backend-*` | TLS deployment, pentest, soak test | #13 |
| Backend Docker image and compose | partly verified | The unmodified Compose stack passed with rootless Docker in Codex Cloud at the base revision after generated JAR permissions were corrected. Both health checks passed and Flyway recorded all three migrations. The V4 schema and maintenance were verified separately on PostgreSQL 16.2 | production TLS and operator acceptance | #13 |
| Android sync client, WorkManager, Keystore token vault | awaiting device | engine and HTTP transport tested against the real backend on the JVM; sign-out revocation, account switch reset, single-flight refresh and the server address policy tested on the JVM and Robolectric | D-16, D-17 | #13, #10 |
| Encrypted backup and restore | automated only | `BackupTest`, `AppBackupTest` | D-19 | #3 |
| Battery, memory, thermal, database growth | awaiting device | JVM benchmark only | D-21 | #9 |
| Security and privacy | automated only (static audit and scans) | `docs/security/security-assessment.md`, `docs/security/dependency-scan.md` (OSV rescan 2026-12-08: no issues) | device tests, owner decisions (ADR 0016, privacy policy) | #10 |
| Release signing and distribution | awaiting owner | R8 minified unsigned release APKs, `scripts/check-release-r8.sh` passes | key custody, run the minified build on a device | #8 |
| Documentation accuracy | automated only (self-review) | 2026-12-08 refresh: `traceability-matrix.md`, `evidence-index.md`, `final-verification.md` | independent review | #11 |
| Account-owned training documents | implemented, device acceptance pending | v15 owner migration, legacy review, scoped retention and removal | verify sign-in, switch, deletion and backup on device | #15, #16 |

## Reference investigation

| Item | Status |
|---|---|
| Original investigation archive (`fitness-product-investigation.zip`) | unavailable to the engineering team. Nothing was fabricated from it |
| Reference XAPK | the owner's local copy was verified by SHA-256 and studied statically in a bounded way (`docs/reference/reference-derived-understanding.md`). REA also searched saved-workout classes in the verified base APK. No code, asset or credential from it is in the repository |
| REA and Craft Anything | verified local MCP in Codex Cloud. The verified reference APK was used for focused static searches in the earlier continuation. |
| Decompilation | performed in FEAT-001 of task-pr14-completion with apktool and jadx, output outside the repository, structure only (`docs/reference/reference-reconciliation.md`) |
| Dynamic analysis, execution, network contact with the reference service | not performed |

## Bounded pre-acceptance runtime

Cloud had no accelerated Android device or emulator. The instrumentation APK compiled. Android app runtime, screenshots and a walkthrough are pending, including all five tabs and the recording, activity-analysis, training, account, sync, backup and recovery journeys. Physical GPS accuracy, real BLE, Health Connect, battery and thermal acceptance remain device gates. The private manual workflow on PR #17 can capture the five tabs and run persistence smoke after the owner enables the dispatch path. [Verification and delivery](final-verification.md)

## Environment limits

No Android device and no hardware virtualisation were available. Containers ran only under a rootless podman with overrides (`container-probe.md`). Scanners (OSV, trivy, gitleaks) were downloaded from their public releases and run (`docs/security/dependency-scan.md`). Last updated 2026-12-09. Master tracker is issue #16.
