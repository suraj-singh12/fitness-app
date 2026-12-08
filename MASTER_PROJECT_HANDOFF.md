# Master project handoff

This is the current-state entry point. Read it after `README.md` and `START_HERE.md`.

## Repository and branches

- Canonical repository: `https://github.com/suraj-singh12/fitness-app`. Default branch `main` (published sanitized baseline, tag `engineering-baseline-1`).
- Product work lives on branch `product/integration`. It is local to the engineering sandbox until the owner or the orchestrator pushes it. Nothing from FEAT-001 to FEAT-008 has been pushed or merged by the engineers.
- The published history is sanitized. Private pre-publication revision `b1a6bab61abea6d374978afe1d65cf958b5299f1` stays outside GitHub in the owner's archive. Do not push it.

## Exact revisions

Verified code revision: `e7853de` (the review follow-up, which fixed the 2026-12-07 review findings; see `OUTSTANDING_ISSUES.md`, section Review follow-up). The commits after it change only documentation, diagrams, generated portal and verification records. List them with `git log e7853de..HEAD --oneline`. The earlier FEAT-007 verification was at `a7878d6`. Full verification of that code is recorded in `docs/verification/final-verification.md`: 447 tests, 0 failures (app 179, backend 45 on real PostgreSQL 16, core-recording 51, core-sync 49, core-analytics 35, core-export 36, core-sensors 23, core-domain 19, core-maps 10), plus assembleDebug, assembleRelease (unsigned), assembleDebugAndroidTest, reference-server and benchmarks builds.

| Commit | Feature |
|---|---|
| `98f079f` | sanitized publication baseline |
| `2bbffa3` | FEAT-001 environment baseline: Robolectric offline, emulator probe |
| `e8959f3`, `f94298c` | FEAT-002 Stage 0 recording, persistence and sensor fixes, time semantics (ADR 0006), defect register |
| `e35e2a9`, `3b6d618` | FEAT-003 `core-analytics`, sync contract, OpenAPI, ADRs 0007 to 0009 |
| `efa75a0` | FEAT-004 backend module (Ktor, PostgreSQL, Flyway; ADR 0010) |
| `a90f77f`, `d74ab29`, `de04ed1`, `7ee516a`, `59786ec` | FEAT-005 interoperability (FIT subset ADR 0011, backup ADR 0012), MapLibre (ADR 0013), sync engine, outbox, Keystore token vault |
| `fa0218b`, `61d6e20`, `490883d` | FEAT-006 Compose UI, training domain, sync, backup and profile screens, reference study, design system |
| `2f0b8e6`, `5880a44`, `f0d54a8`, `066700a`, `7e32c9f`, `e552843`, `089f53d`, `85717cd`, `45d966c`, `a7878d6` | FEAT-008 live sensors, auto-pause and laps, per-ABI splits, sport taxonomy, manual entry, insights, document sync (ADR 0014, schema v14), calendar, remaining Compose screens |
| after `a7878d6` | FEAT-007 integration hardening and documentation |
| `e7853de` | Review follow-up (2026-12-07): server logout on sign-out, sync reset on account or server change, single-flight refresh with server grace period, one server-address policy, invalid-token and quota limits, parser-independent DOCTYPE guard, backup iteration ceiling, indoor power decoupling, controller serialization |
| after `e7853de` | verification records, handoff and portal refresh for the review follow-up |

Feature numbering FEAT-001 to FEAT-008 is the orchestrator's task plan (`.agents/tasks/task-product-delivery/`).

## What exists

Offline-first Android app (Compose, schema v14), pure Kotlin core modules, a persistent backend and a contract-test server. Capabilities are listed in `README.md` and, with evidence per item, in `FEATURE_MATRIX.md`. Mechanisms and workflows: `docs/architecture/mechanism-catalogue.md`, `docs/architecture/workflow-catalogue.md`. API: `docs/api/README.md`. Diagrams: `docs/diagrams/*.svg` (rendered from the `.mmd` sources with the official Mermaid CLI in this refresh).

## Verification status and truth about evidence

- Automated: passing, see above.
- Device: none. No physical device, accelerated emulator or container daemon was available. Every hardware-dependent item is `awaiting device` in `docs/verification/acceptance-status.md`. Do not move an item to accepted without the evidence record in `docs/testing/physical-device-acceptance.md`.
- Security and privacy: static self-audit only (`docs/security/security-privacy-audit.md`). No vulnerability scan or penetration test. A bounded backend load test and an end to end run exist (`evidence/backend-load`, `evidence/backend-e2e`).
- Performance: JVM benchmark only (`benchmarks/results/2026-12-07-calculation.txt`).
- Artefacts: checksums in `docs/verification/artifact-checksums.md`. APKs are git-ignored. Release APKs are unsigned.
- GitHub issues #1 to #13 are open and reconciled in `docs/verification/issue-reconciliation.md`, with proposed `gh api` commands and a master issue body. The engineers did not modify any issue.

## Reference investigation: what was and was not available

- The original investigation archive (`fitness-product-investigation.zip`) and the earlier working directory were never available to the engineering team. Nothing was reconstructed from them and the Stage 0 defect IDs are derived by symptom (OI-122).
- REA and ArtCraft-REA were not installed and could not be obtained from a documented source in the build environment. They were not used. No finding is attributed to them.
- The owner's local reference XAPK (`original.xapk`, SHA-256 `ed9211266b9969bd407ab3ed6345057c4ea2213633515ef68b425cb9978226c3` as recorded in the study) was studied statically and only for orientation: archive listing, manifest and resource names. No decompilation, execution, network contact or bypass. The unpacked files were deleted. A later Drive link to a second copy was not fetched. The archive is outside the repository and must stay outside.
- All implementation is independent, built from public standards, published research and our own requirements. Provenance is in ADR 0011, 0013, 0014, `docs/algorithms/` and `docs/reference/reference-derived-understanding.md`.

If the owner wants more reference-derived detail, supply the investigation archive and extend the reference document with dated, evidence-labelled findings.

## Architectural invariants

- `RecordingService` is authoritative for active recording state. The UI observes `RecordingStateCenter`.
- Recording samples are append-only rows. Finished activity writes are transactional and idempotent through stable ids.
- Original observations are immutable. Metadata edits do not alter samples.
- Schema changes need an explicit migration and fixture or upgrade tests (current schema v14).
- Health and location data leaves the device only by explicit user action (export, share, backup, sign-in to sync).
- Online map tiles are opt-in and disabled by default.
- FIT is an independent subset (ADR 0011). The Garmin SDK is not used.
- Sync is off until sign-in. Tokens are stored encrypted by `TokenVault`.
- `reference-server/` is test infrastructure. `backend/` is the real service.
- No proprietary assets, credentials, endpoints or identity. No equivalence claims.

## How to resume

1. `git checkout product/integration` (or the branch the owner chose). Read `AGENTS.md`, this file, `FEATURE_MATRIX.md`, `OUTSTANDING_ISSUES.md`.
2. Set up the toolchain (JDK 17, Android SDK 36). In the project sandbox: `source /projects/sandbox/.tc/env.sh`; run Gradle with `./gradlew --no-daemon -Duser.home=/projects/sandbox/.tc/home`.
3. Re-run the verification command from `docs/verification/final-verification.md`. Backend tests need `scripts/test-postgres.sh start` and its exported variables in the same shell command.
4. Highest value next step: run `docs/testing/physical-device-acceptance.md` on an owner-controlled phone and record results in `docs/verification/acceptance-status.md`. Triage defects as new issues.
5. Then, in order: owner decisions listed in the master issue body in `docs/verification/issue-reconciliation.md` (backend scope and hosting, tile provider, database encryption, privacy policy, release signing, project licence), the dependency vulnerability scan, the Docker run for the backend, and the open items in `OUTSTANDING_ISSUES.md`.
6. After any change: update the matrix, issues, handoff, diagrams (`tools/render_diagrams.sh`), and regenerate the portal (`python3 tools/generate_portal.py`).

## Documentation entry points

| Topic | File |
|---|---|
| Overview, build | `README.md`, `START_HERE.md` |
| Feature truth | `FEATURE_MATRIX.md` |
| Outstanding work | `OUTSTANDING_ISSUES.md` |
| Acceptance | `docs/verification/acceptance-status.md`, `docs/testing/physical-device-acceptance.md` |
| Architecture, mechanisms, workflows | `docs/architecture/` |
| Data and schema | `docs/architecture/data-architecture.md`, `docs/architecture/canonical-data-model.md` |
| Algorithms | `docs/algorithms/` |
| API and backend operations | `docs/api/`, `docs/operations/` |
| Decisions | `docs/adr/` (0001 to 0014) |
| Security and privacy | `docs/security/` |
| Users | `docs/user/` |
| Licences | `docs/development/dependency-licences.md` |
| Offline portal | `portal/index.html` (generated) |
