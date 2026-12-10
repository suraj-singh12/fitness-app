# Master project handoff

This is the current-state entry point. Read it after `README.md` and `START_HERE.md`.

## Product continuation tracker

For the native Focused Performance candidate, use [draft PR #22](https://github.com/suraj-singh12/fitness-app/pull/22) and the [offline review](evidence/focused-performance-native/README.md). PR #22 depends on the engineering work in draft PR #17. Keep both PRs open through the owner acceptance gate.

The Focused Performance native branch is stacked on PR #17 at `8a3d4ee30629f19059275863f53ac2b44d0b8374` and uses the [approved R5 design](https://github.com/suraj-singh12/fitness-app/tree/2462b970f01775b22c1ef07163cd5c883a9f9071/design/focused-performance). See [native implementation and acceptance](docs/design/focused-performance-native.md) for scope and evidence. [#21](https://github.com/suraj-singh12/fitness-app/issues/21) remains the owner acceptance gate.

The engineering baseline is [draft PR #17](https://github.com/suraj-singh12/fitness-app/pull/17), branch `codex/product-continuation`, targeting `product/integration`. [Issue #16](https://github.com/suraj-singh12/fitness-app/issues/16) is the master tracker. Verification of the earlier application revision `d90e882c7c4f74f80d0c3c9104bb1d9a297d403c` recorded 562 passes, one optional skip and 114 backend HTTP checks. The candidate report and artifact checksums identify the revisions to which evidence applies.

The earlier bounded pre-acceptance candidate was `1b5e912e2e7679e674f2821ba65175969d208f7b`. [Final verification](docs/verification/final-verification.md) records checks and [artifact checksums](docs/verification/artifact-checksums.md) records the staged files and private delivery blocker. The prior candidate `58f863f40db864a94af3e907953c7b1b876a24e3` passed 570 tests and 114 backend HTTP checks. Its staged packages and private draft release were preserved.

| Work | Current implementation |
|---|---|
| OI-154, OI-159 | Workouts, plans, the goal and profile are scoped by account and server. Migration v15 preserves ambiguous copies in a review scope. You > Sync can recover them to device-only storage while signed out. A later upload needs separate consent. Legacy activity queue payloads and deletions are never adopted or replayed. |
| OI-160 | Migration v16 stores per-document retry attempts, deadlines and terminal errors. Explicit retry or a changed payload gives that document a fresh budget. |
| OI-155 | An additive activity sync payload carries Session RPE, including clearing a rating, and marked laps. Existing content hashes and v1 readers remain usable. |
| OI-130 | Encrypted backups include device-only training documents and the active account’s training documents. Restore checks the destination owner and preserves existing documents. |
| OI-126 | PostgreSQL migration V4 and hourly maintenance compact old deletions, retain feed revisions and retired IDs, and purge inactive sessions. Stale clients cannot recreate deleted documents by replaying a create. |
| OI-136 | Foreground service owns workout cues and can use an offline English voice if enabled. TCX and FIT use wall-clock boundaries for marked laps, including pauses and the final unmarked interval. SQLite v17 preserves the active workout and cue claims. The service restores the typed pause and restarts auto-pause monitoring with fresh fixes. Real Android restart and audio acceptance are pending. |
| OI-141 | Calendar selection, recovery weeks and all four rule inputs are per plan. The literature rationale is documented. Independent coach review and device acceptance remain open. |
| Reference | The owner’s XAPK was retrieved and matched SHA-256. Local REA stdio MCP searched saved-workout classes in its base APK. See `docs/reference/reference-tool-availability.md`. |
| Product direction | Keep the five-tab Compose shell, offline-first Android, Ktor/PostgreSQL, MapLibre, opt-in sync and independent implementation. Separate training-load models and grade-adjusted pace remain available. |

## Repository and branches

- Canonical repository: `https://github.com/suraj-singh12/fitness-app`. Default branch `main` (published sanitized baseline, tag `engineering-baseline-1`).
- Current product work is on `codex/product-continuation` in draft PR #17. `product/integration` is its comparison base and is itself the head of PR #14.
- The published history is sanitized. Private pre-publication revision `b1a6bab61abea6d374978afe1d65cf958b5299f1` stays outside GitHub in the owner's archive. Do not push it.

## Historical PR #14 revisions

Pull request: [#14](https://github.com/suraj-singh12/fitness-app/pull/14) from `product/integration` into `main`, open and not merged. GitHub master tracker: [#16](https://github.com/suraj-singh12/fitness-app/issues/16).

Review fixes (PR #14 review 2026-12-08, OI-159, OI-160): the commit after `045ddd0` (`fix: address PR #14 review ...`) changed code. At that revision the workspace build passed and 556 tests passed (1 optional skipped; app 239, backend 48, core-sync 61, others unchanged); `docs/verification/final-verification.md` lists what was not rerun (fresh clone, backend e2e and load). Changes: pre-v14 sync bookkeeping is never adopted by another account, the foreground notification is posted before the worker answers, 403 and 404 get 3 backed-off attempts, sign-out text, share cleanup, R8 rule for `RecordingWorker` removed. Open: document sync has no retry budget (OI-160). The paragraph below describes `17f9f08`.

Verified code revision: `17f9f08`. The final commit of this handoff contains documentation, diagrams, the portal and verification records only. Its id is the tip of `product/integration` (`git log -1 product/integration`) and is reported to the orchestrator; it is not written here, because writing it would change the commit. Results at `17f9f08` (`docs/verification/final-verification.md`): 552 tests, 0 failures, 1 optional fixture test skipped (app 238, backend 48 on real PostgreSQL 16.2, core-sync 58, core-export 60, core-recording 51, core-analytics 44, core-sensors 23, core-domain 20, core-maps 10). The same results came from a fresh `git clone` with an empty Gradle home and dependency verification on. Also passed: assembleDebug, minified unsigned assembleRelease, assembleDebugAndroidTest, the reference-server, backend and benchmarks builds, `scripts/check-release-r8.sh`, `scripts/backend-e2e.sh` (114 of 114), and an OSV scan of the shipped runtime SBOM (no issues).

Commits of the PR #14 completion task (`.agents/tasks/task-pr14-completion/`):

| Commit | Feature |
|---|---|
| `85acff7`, `c2ff46d` | FEAT-001 baseline, reproducible PostgreSQL test tools (`scripts/fetch-postgres-tools.sh`), reference tools and reconciliation, container probe |
| `e6b44c7`, `26b29b2`, `66178e6`, `ee8a171` | FEAT-002 sync error classification, data deletion endpoint, sync scoped per account and server (schema v14, ADR 0015), consent, safe account switch |
| `dff7df0` | FEAT-003 single recording persistence worker, no database work on the main thread (OI-148) |
| `3ad2221` | FEAT-004 FIT export in the UI, sub sport, imported laps, location hiding, independent validation |
| `f62651b` | FEAT-005 security and privacy hardening, privacy zones, R8, dependency upgrades and verification, ADR 0016 |
| `c3802ad` | FEAT-006 backend e2e, load and query plan verification, sessions index V3, deployment guide |
| `64fa4b6` | FEAT-007 training intelligence on screen, configurable recovery rules, frontend audit |
| `17f9f08` | FEAT-008 fresh-checkout fix (Robolectric SDK 34 jar, verification metadata, OI-158) |
| after `17f9f08` | FEAT-008 traceability matrix, evidence index, final verification, issue reconciliation, docs, diagrams, portal |
| `045ddd0` | docs: traceability matrix, evidence index, final verification, GitHub issue reconciliation, handoff, diagrams, portal |
| after `045ddd0` | PR #14 review fixes (OI-159, OI-160) |

Earlier history (product-delivery plan, `.agents/tasks/task-product-delivery/`):

| Commit | Feature |
|---|---|
| `98f079f` | sanitized publication baseline |
| `2bbffa3` | environment baseline: Robolectric offline, emulator probe |
| `e8959f3`, `f94298c` | Stage 0 recording, persistence and sensor fixes, time semantics (ADR 0006), defect register |
| `e35e2a9`, `3b6d618` | `core-analytics`, sync contract, OpenAPI, ADRs 0007 to 0009 |
| `efa75a0` | backend module (Ktor, PostgreSQL, Flyway; ADR 0010) |
| `a90f77f`, `d74ab29`, `de04ed1`, `7ee516a`, `59786ec` | interoperability (ADR 0011, 0012), MapLibre (ADR 0013), sync engine, outbox, Keystore token vault |
| `fa0218b`, `61d6e20`, `490883d` | Compose UI, training domain, sync, backup and profile screens, reference study, design system |
| `2f0b8e6` to `a7878d6` | live sensors, auto-pause and laps, per-ABI splits, sport taxonomy, manual entry, insights, document sync (ADR 0014), calendar, remaining Compose screens |
| `fdfe366`, `c4b3926` | integration hardening and documentation |
| `e7853de`, `2b3c775` | review follow-up of 2026-12-07 and its records |

## What exists

Offline-first Android app (Compose, schema v17), pure Kotlin core modules, a persistent backend and a contract-test server. Capabilities are listed in `README.md` and, with evidence per item, in `FEATURE_MATRIX.md`. Mechanisms and workflows: `docs/architecture/mechanism-catalogue.md`, `docs/architecture/workflow-catalogue.md`. API: `docs/api/README.md`. Mermaid sources and rendered diagrams are in `docs/diagrams/`.

## Verification status and truth about evidence

- Automated: passing, see above. Each check is in one of six classes (Passed, Failed, Not executed, Environmentally blocked, Hardware-dependent, Awaiting owner) in `docs/verification/final-verification.md`. Requirement view: `docs/verification/traceability-matrix.md`. Evidence list: `docs/verification/evidence-index.md`.
- Device: none. No physical device or accelerated emulator was available (no `/dev/kvm`). Every hardware-dependent item is `awaiting device` in `docs/verification/acceptance-status.md`. Do not move an item to accepted without the evidence record in `docs/testing/physical-device-acceptance.md`.
- Containers: the backend image was built and run under rootless podman. An unmodified `docker compose up` was environmentally blocked (`docs/verification/container-probe.md`).
- Security and privacy: static assessment and OSV, trivy, gitleaks and lint scans (`docs/security/`). No penetration test.
- Performance: JVM benchmark (`benchmarks/results/2026-12-07-calculation.txt`) and backend load test (`evidence/backend-load/result.md`). No battery or thermal data.
- Artefacts: paths and checksums in `docs/verification/artifact-checksums.md`. Installable debug APK: `app/build/outputs/apk/debug/app-universal-debug.apk`. Unsigned minified release: `app/build/outputs/apk/release/app-universal-release-unsigned.apk`. APKs are git-ignored.
- GitHub: issues #1 to #13 each have a reconciled status comment and stay open. #15 (OI-154) and the master tracker #16 are new. Details: `docs/verification/issue-reconciliation.md`.

## Reference investigation: what was and was not available

- The original investigation archive (`fitness-product-investigation.zip`) and the earlier working directory were never available to the engineering team. Nothing was reconstructed from them and the Stage 0 defect IDs are derived by symptom (OI-122).
- REA 7.0.0 and Craft Anything 0.6.1 run through local stdio MCP in Codex Cloud. Native managed client registration is separate.
- The owner’s XAPK is available under the isolated Cloud reference directory. The older Kiro copy and decoded output are separate. The published research export contains 17 documents. The original complete investigation archive and separate owner-authored tool notes remain unavailable.
- All implementation is independent, built from public standards, published research and our own requirements. Provenance is in ADR 0011, 0013, 0014, `docs/algorithms/` and `docs/reference/reference-derived-understanding.md`.

If the owner wants more reference-derived detail, supply the investigation archive and extend the reference document with dated, evidence-labelled findings.

## Architectural invariants

- `RecordingService` is authoritative for active recording state. The UI observes `RecordingStateCenter`.
- Recording samples are append-only rows. Finished activity writes are transactional and idempotent through stable ids.
- Original observations are immutable. Metadata edits do not alter samples.
- Schema changes need an explicit migration and fixture or upgrade tests (current schema v17).
- Health and location data leaves the device only by explicit user action (export, share, backup, sign-in to sync).
- Online map tiles are opt-in and disabled by default.
- FIT is an independent subset (ADR 0011). The Garmin SDK is not used.
- Sync is off until sign-in. Tokens are stored encrypted by `TokenVault`.
- `reference-server/` is test infrastructure. `backend/` is the real service.
- No proprietary assets, credentials, endpoints or identity. No equivalence claims.

## How to resume (continuation handoff)

1. Fetch and verify the head of PR #17 and check out `codex/product-continuation`. Read `AGENTS.md`, this tracker and `docs/verification/final-verification.md`.
2. Reuse the existing Cloud toolchain. In this workspace source `/workspace/.fitness-app-tools/activate.sh`. Use targeted checks for new changes and one consolidated verification for a new candidate.
3. Carry forward the outstanding acceptance gates in `OUTSTANDING_ISSUES.md`. Device checks need an Android runtime. Include offline speech, audio interruption, live guidance following service death, account switching, backup pickers and a paused recording with marked laps.
4. Update PR #17 and issue #16 with the exact revision and evidence. Follow the private artifact delivery steps in the checksum record. The owner approves both merges separately.

## Remaining owner actions

1. Run, or arrange, the physical device acceptance (#3 and the hardware issues #2, #4, #6, #7, #9, #12).
2. Decide the production backend scope, hosting and TLS (#13). Run `docker compose up` once on a normal Docker host.
3. Choose a map tile provider and an offline map strategy (#1).
4. Accept or reject ADR 0016 (no database encryption). Complete the `TODO-OWNER` items in `docs/security/privacy-policy.md` (#10).
5. Review ADR 0011, 0014 and 0015 (#5, #13). Arrange a domain review of the analytics formulas and the recovery thresholds (OI-124, OI-141).
6. Decide signing key custody and distribution, then sign the release APK (#8).
7. Choose a project licence. None is selected.
8. Arrange an independent documentation review (#11).
9. Supply the original investigation archive only if further reference study is approved (OI-147).
10. Review PR #17 and its integration base in PR #14. For private Android QA, add just the PR’s acceptance workflow to the default branch and confirm included Actions minutes with paid overage disabled.

## Documentation entry points

| Topic | File |
|---|---|
| Overview, build | `README.md`, `START_HERE.md` |
| Feature truth | `FEATURE_MATRIX.md` |
| Outstanding work | `OUTSTANDING_ISSUES.md` |
| Acceptance | `docs/verification/acceptance-status.md`, `docs/verification/final-verification.md`, `docs/testing/physical-device-acceptance.md` |
| Traceability and evidence | `docs/verification/traceability-matrix.md`, `docs/verification/evidence-index.md`, `docs/verification/issue-reconciliation.md` |
| Architecture, mechanisms, workflows | `docs/architecture/` |
| Data and schema | `docs/architecture/data-architecture.md`, `docs/architecture/canonical-data-model.md` |
| Algorithms | `docs/algorithms/` |
| API and backend operations | `docs/api/`, `docs/operations/` |
| Decisions | `docs/adr/` (0001 to 0016) |
| Security and privacy | `docs/security/` |
| Users | `docs/user/` |
| Licences | `docs/development/dependency-licences.md` |
| Offline portal | `portal/index.html` (generated) |
