# Master project handoff

This is the current-state entry point. Read it after `README.md` and `START_HERE.md`.

## Product continuation tracker

Base: integration and PR #14 head `14ccc2a579c5b9097cb9947300d6f6ef50f45a9e`. Candidate source: `d90e882c7c4f74f80d0c3c9104bb1d9a297d403c`. [Draft PR #17](https://github.com/suraj-singh12/fitness-app/pull/17) targets `product/integration`. Workspace and cold-cache runs had 562 passes and one optional skip. Backend HTTP verification passed 114 checks. See `docs/verification/final-verification.md` and `artifact-checksums.md` for this candidate.

| Work | Reconciliation and current state |
|---|---|
| Recording and persistence | Existing service, FIFO persistence and atomic finalization retained. Reviewed source, previous regression evidence and the compiled service in REA. Foreground timing, physical reboot and sensor acceptance require Android runtime. |
| Account session and activity sync | Fixed a mixed credential/account-scope window during concurrent or interrupted replacement. Activity queues stay scoped. OI-154 document ownership, OI-155 RPE/laps in sync and OI-159 explicit legacy reconciliation remain open. |
| Training user journeys | Replaced mixed-scale trends with selectable Session RPE, Edwards and Banister trends. Added grade-adjusted pace to outdoor running activity analysis. Synthetic and Compose checks cover the modified journeys. |
| Backend and API | Preserved existing Ktor, PostgreSQL and deployment shape. Corrected the OpenAPI 3.0 schema and ran its validator. OI-126 tombstone-safe pruning and OI-160 durable document retry remain open. |
| Workouts, backup, coaching and visual quality | Existing implementation retained. OI-130 training documents in backups, OI-136 spoken cues and pause-correct lap export and OI-141 per-plan and reviewed recovery rules remain open. Visual acceptance needs a compatible Android runtime. |
| Reference | Seventeen documents read from the isolated research export. Drive egress denied. REA/Craft evidence in this milestone is from the independent APK. See `docs/reference/reference-tool-availability.md`. |

Immediate continuation: scope workouts, plans, goal and athlete profile to the account and server while preserving local-only documents. Add migration fixtures and safe handling for ambiguous pre-migration copies before enabling durable per-document retries or server pruning.

## Repository and branches

- Canonical repository: `https://github.com/suraj-singh12/fitness-app`. Default branch `main` (published sanitized baseline, tag `engineering-baseline-1`).
- Product work lives on branch `product/integration`. It is local to the engineering sandbox until the owner or the orchestrator pushes it. The orchestrator pushes it to pull request #14. The engineers have not merged anything.
- The published history is sanitized. Private pre-publication revision `b1a6bab61abea6d374978afe1d65cf958b5299f1` stays outside GitHub in the owner's archive. Do not push it.

## Exact revisions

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

Offline-first Android app (Compose, schema v14), pure Kotlin core modules, a persistent backend and a contract-test server. Capabilities are listed in `README.md` and, with evidence per item, in `FEATURE_MATRIX.md`. Mechanisms and workflows: `docs/architecture/mechanism-catalogue.md`, `docs/architecture/workflow-catalogue.md`. API: `docs/api/README.md`. Diagrams: `docs/diagrams/*.svg` (rendered from the `.mmd` sources with the official Mermaid CLI in this refresh).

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
- REA and ArtCraft-REA were not installed and could not be obtained from a documented source in the build environment. They were not used. No finding is attributed to them.
- The owner's local reference XAPK (`/projects/sandbox/.tc/ref/original.xapk`, SHA-256 `ed9211266b9969bd407ab3ed6345057c4ea2213633515ef68b425cb9978226c3`) was first studied from the archive listing, manifest and resource names. In the PR #14 completion task it was also decoded with apktool 3.0.3 and decompiled with jadx 1.5.7, for orientation only. The output is in `/projects/sandbox/.tc/ref/work`, outside the repository. Only structure was used. No code, strings or assets were copied, and nothing was executed, contacted or bypassed (`docs/reference/reference-reconciliation.md`). A Drive link to a second copy was not fetched. The archive and the decompiled output must stay outside the repository.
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

## How to resume (continuation handoff)

1. `git fetch && git checkout product/integration`. Confirm the tip matches the commit the orchestrator reported. Read `AGENTS.md`, this file, `FEATURE_MATRIX.md`, `OUTSTANDING_ISSUES.md` and `docs/verification/traceability-matrix.md`.
2. Toolchain: JDK 17 and Android SDK 36. In the project sandbox: `source /projects/sandbox/.tc/env.sh`, then run Gradle as `./gradlew --no-daemon -Duser.home=/projects/sandbox/.tc/home`. Start PostgreSQL in the same shell command as Gradle: `export BACKEND_TEST_REQUIRE_PG_TOOLS=true; eval "$(scripts/test-postgres.sh start)"`. A server started in an earlier shell call does not survive in the sandbox, and `/tmp` is not kept between calls.
3. Re-run the commands in `docs/verification/final-verification.md`. That includes the fresh clone check with an empty `GRADLE_USER_HOME`. If Maven Central answers HTTP 429, wait or use a mirror through an init script outside the repository; checksums are still enforced.
4. Engineering work that needs no owner input, in order of value: issue #15 (training documents per account, schema v15); OI-155 (RPE and laps in the sync contract); OI-126 (tombstone and session pruning); OI-130 (training documents in the backup file); OI-136 (spoken cues, lap export).
5. Device work: run `docs/testing/physical-device-acceptance.md` on an owner-controlled phone with `app-universal-debug.apk`. Record the revision, APK SHA-256, device, OS and date in `docs/verification/acceptance-status.md`. Triage defects as new issues linked from #16.
6. After any change: update the matrix, outstanding issues, traceability matrix, this handoff and the diagrams (`tools/render_diagrams.sh`; Mermaid notes must not contain semicolons). Regenerate the portal with `python3 tools/generate_portal.py`.

## Remaining owner actions

1. Run, or arrange, the physical device acceptance (#3 and the hardware issues #2, #4, #6, #7, #9, #12).
2. Decide the production backend scope, hosting and TLS (#13). Run `docker compose up` once on a normal Docker host.
3. Choose a map tile provider and an offline map strategy (#1).
4. Accept or reject ADR 0016 (no database encryption). Complete the `TODO-OWNER` items in `docs/security/privacy-policy.md` (#10).
5. Review ADR 0011, 0014 and 0015 (#5, #13). Arrange a domain review of the analytics formulas and the recovery thresholds (OI-124, OI-141).
6. Decide signing key custody and distribution, then sign the release APK (#8).
7. Choose a project licence. None is selected.
8. Arrange an independent documentation review (#11).
9. Supply the investigation archive and the REA documents if more reference study is wanted (OI-147).
10. Review and merge pull request #14. The engineers do not merge.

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
