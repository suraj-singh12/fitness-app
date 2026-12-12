# Final verification

See [the current PR #22 verification record](athlete-acceptance.md) and [paired GPS replay](measurement-quality.md). Earlier candidates follow in chronological context.

The [Focused Performance native candidate report](../design/focused-performance-native.md) records the later Android implementation and evidence for issues #19 and #20.

## Bounded pre-acceptance candidate, 9 December 2026

Source revision `1b5e912e2e7679e674f2821ba65175969d208f7b`, [draft PR #17](https://github.com/suraj-singh12/fitness-app/pull/17). Reused the warm Gradle and Android SDK installation and the prior candidate’s unaffected module, HTTP, release, and reference evidence.

### Consolidated checks

| Check | Result |
|---|---|
| App JVM and Robolectric | 253 passed, including SQLite v17, guided recovery, write faults and typed pause restart |
| Core domain and recording | 20 domain and 52 recording tests passed. The final build reused these results from unchanged inputs |
| Targeted backend integration | 8 passed on PostgreSQL 16.2 against unchanged backend sources and test inputs |
| Debug and instrumentation APKs | Built and signatures verified |
| Backend distribution | Built and ZIP integrity verified |
| Actions definition | YAML and embedded Bash syntax validated. Remote dispatch remains blocked |

The 333 relevant tests had no failures or skips. Earlier release, lint and HTTP checks remain recorded with their original source revision.

### V4 retention and pruning

The maintenance and document-feed integration tests cover a stale create after compaction, retained deletion history and revisions, per-batch limits, revocation age, and expiry for sessions with both tokens expired. A session is retained when only its access token has expired. PostgreSQL 16.2 synthetic checks used 20 accounts, 20,000 rows in each active and retired collection, and 20,000 sessions. The backend distribution applied Flyway V1 through V4 and reported readiness before the probe.

| Operation | Local plan and execution |
|---|---|
| Activity feed | Account/revision index scans on live and retired tables, 0.076 ms |
| Document feed | Account/revision bitmap index scans and sorts on live and retired tables, 0.928 ms for the sampled account |
| Activity and document retired-ID lookups | Primary-key lookups, 0.040 and 0.092 ms |
| Maintenance selectors capped at 250 | Age indexes for activity and document tombstones, and bitmap scans of both session age indexes, 0.175 to 0.202 ms per selector |
| Scoped feed and retired-ID read load | 4,000 SQL reads in 0.842 seconds, serial warm-cache execution in one local PostgreSQL session |

The local timings measure SQL execution on synthetic data. The prior candidate’s separate 114-check HTTP run remains the reference for unaffected backend flows.

### Android and artifact delivery

ADB listed no devices, and Cloud had no `/dev/kvm`. The Android instrumentation APK was built. Runtime execution, five-tab screenshots, and the journey walkthrough remain pending. The manual private workflow is available on PR #17. Its protected dispatch path, required owner settings, and the artifact hashes are recorded in [artifact checksums](artifact-checksums.md).

## Previous candidate verified on 9 December 2026

Source revision `58f863f40db864a94af3e907953c7b1b876a24e3`, [draft PR #17](https://github.com/suraj-singh12/fitness-app/pull/17) into `product/integration`. Java 17, Gradle 8.13, SDK 36 and PostgreSQL 16.2. Verification started in a fresh clone with an empty Gradle dependency cache and dependency verification enabled. An Android retry compile fix and fixture updates were picked up in focused reruns. The backend fixture rerun used the existing Gradle cache with a fresh PostgreSQL instance. Its backend production inputs match the cold build.

| Check | Result |
|---|---|
| JVM, Robolectric and PostgreSQL | 570 passed, 0 failed, 1 optional external interchange fixture skipped. |
| Android builds | Debug, minified unsigned release and instrumentation APKs compiled. Debug and instrumentation signatures verified. |
| Static checks | Debug and release lint, R8 guard, OpenAPI 3.0.3 and all four request/response fixtures passed. Gitleaks found no secrets in the candidate commits. |
| Backend HTTP | 114 passed. Includes real PostgreSQL restart, backup and restore, outage recovery and deletion. |
| Distribution | Backend ZIP unpacked and returned readiness `UP`. Flyway applied V1 through V4. The JVM maintenance regression checks compact tombstones, stale replay protection and inactive sessions. |
| Reference | Downloaded XAPK matched the owner’s SHA-256. Bounded local REA MCP searches addressed workout storage and cue settings. |
| Android runtime | Hardware-dependent. No compatible Android runtime was available. No live speech, instrumentation execution, device screenshots, field GPS, BLE, battery or physical acceptance evidence is claimed. |
| Distribution access | The [existing private draft release](https://github.com/suraj-singh12/fitness-app/releases/tag/untagged-b22445b781cd8dbaff7d) targets this revision. GitHub returned HTTP 401 on the asset upload endpoint, including a checksum-only request with the authorized credential. The verified files are staged in the private Cloud workspace at `/workspace/fitness-delivery/58f863f/`. |

| Module | Tests | Skipped |
|---|---:|---:|
| `app` | 248 | 0 |
| `backend` | 49 | 0 |
| `core-analytics` | 48 | 0 |
| `core-domain` | 20 | 0 |
| `core-export` | 61 | 1 |
| `core-maps` | 10 | 0 |
| `core-recording` | 51 | 0 |
| `core-sensors` | 23 | 0 |
| `core-sync` | 61 | 0 |

## Codex Cloud product continuation

Candidate source revision: `d90e882c7c4f74f80d0c3c9104bb1d9a297d403c`. Review: PR #17 into `product/integration`. Status below was recorded on 8 December 2026 for this candidate. The original PR #14 evidence remains below.

| Check | Outcome |
|---|---|
| Workspace consolidated build | Passed. Debug, minified unsigned release and Android instrumentation APKs. Backend and reference-server distributions, benchmarks, debug and release lint, and R8 checks. |
| Fresh checkout | Passed. A fresh clone with an empty `GRADLE_USER_HOME` rebuilt the same targets and reran all 187 Gradle tasks with dependency verification enabled. |
| JVM, Robolectric, PostgreSQL | 562 passed, zero failed, 1 optional third-party interchange fixture skipped. Each run discovered 563 tests. App 242, backend 48 on PostgreSQL 16.2 with `pg_dump` and `pg_restore` required, core-analytics 48, core-domain 20, core-export 60 including the skip, core-maps 10, core-recording 51, core-sensors 23, core-sync 61. |
| Backend HTTP end-to-end | 114 passed. Includes backup and restore, outage recovery, account isolation and deletion. The staged backend ZIP was unpacked and started successfully against a fresh PostgreSQL cluster. Readiness returned `UP`, and Flyway recorded three migrations. |
| API contract | Passed OpenAPI 3.0.3 validation and all four request/response fixtures. The earlier schema error was corrected. |
| Security | Gitleaks scanned the continuation code commits and found zero leaks. Dependency declarations and Gradle verification metadata were unchanged from the base. |
| Artifact integrity | All four staged files passed ZIP and SHA-256 checks. Debug and instrumentation signatures verified. The R8 APK is unsigned. See `artifact-checksums.md`. |
| Android runtime | Environmentally blocked. Instrumentation execution, device screenshots, BLE, Health Connect, map rendering and GPS field acceptance await a compatible Android runner. |
| Reference and distribution | Cloud denied the reference Drive download. Local MCP evidence describes the independent APK. GitHub created a private draft release and denied the asset uploads under the current Cloud egress policy. |

Reproduce in the enrolled Cloud environment with `/workspace/.fitness-app-tools/verify.sh`. The workspace copy of this run is `continuation-final.log`; the fresh-checkout copy is `continuation-cold.log`. The backend HTTP result is recorded at `evidence/backend-e2e/summary.md`.

Date: 2026-12-08, 02:10Z to 02:45Z (UTC).
Branch: `product/integration`. Pull request: [#14](https://github.com/suraj-singh12/fitness-app/pull/14).
Code revision verified: `17f9f08` (`fix: resolve both Robolectric android-all jars on a fresh checkout ...`). The commit after it contains only documentation, diagrams, the portal and these verification records. Its id is recorded in `MASTER_PROJECT_HANDOFF.md`.
Environment: Linux x86_64, 8 CPUs, JDK 17.0.2, Gradle 8.13 wrapper with `--no-daemon`, AGP 8.13.1, Android SDK platform 36, build-tools 35 and 36. PostgreSQL 16.2 from the pinned bundle in `scripts/fetch-postgres-tools.sh`, started by `scripts/test-postgres.sh` in the same shell as Gradle, with `BACKEND_TEST_REQUIRE_PG_TOOLS=true` so the backend backup test fails instead of skipping when `pg_dump` is missing. No Android device and no `/dev/kvm`.

This report puts every check in exactly one of six classes: Passed, Failed, Not executed, Environmentally blocked, Hardware-dependent, Awaiting owner acceptance.

## Re-verification after the review fixes (task-pr14-completion, review 2026-12-08-025230)

Code revision: the commit named `fix: address PR #14 review ...` on `product/integration` (parent `045ddd0`; its id is in `MASTER_PROJECT_HANDOFF.md`). Same commands and environment as below. The results in the sections that follow describe revision `17f9f08` and are kept as history; this section supersedes their counts.

| Check | Result |
|---|---|
| Workspace build: `assembleDebug`, `assembleRelease`, `assembleDebugAndroidTest`, `:reference-server:build`, `:backend:build`, `:benchmarks:build`, with `cleanTest` first | Passed. `BUILD SUCCESSFUL`, exit 0 |
| Workspace tests | Passed. 556 tests, 0 failures, 0 errors, 1 skipped (the optional interop fixture test): app 239, backend 48 (PostgreSQL 16.2, `BACKEND_TEST_REQUIRE_PG_TOOLS=true`, 0 skipped), core-analytics 44, core-domain 20, core-export 60 (1 skipped), core-maps 10, core-recording 51, core-sensors 23, core-sync 61 |
| New tests | `AccountIsolationTest` upgraded v13 install signs in as another account (confirmed to fail with the old `adoptLegacyScope`, run with it restored: 1 of 21 failed); `ErrorClassificationTest` gateway 403/404 retried then parked, a cleared gateway refusal is delivered, 409 immediate; `DocumentSyncEngineTest` version-0 edit against an existing server copy |
| `scripts/check-release-r8.sh` | Passed. 6 of 6 lines ok (5 required names kept, `TokenVault` obfuscated). It no longer lists `RecordingWorker` (OI-159); the earlier "7 of 7" counted a class whose keep rule matched nothing |
| Fresh `git clone` with an empty Gradle home | Not executed for this revision. The change touches no dependency, build script or verification metadata (only `proguard-rules.pro`, which was exercised by `assembleRelease`). The last fresh-clone proof is at `17f9f08` below |
| `scripts/backend-e2e.sh`, `backend-load.sh`, `backend-explain.sh` | Not rerun. Backend code is unchanged. Note on the load results: they were measured at `f62651b` before the V3 index (`c3802ad`), so the load figures do not include the index. The index is evidenced by the Q10 plan in `evidence/backend-db/explain.md` only |
| Foreground start deadline, stop continuation, share cleanup on a device | Hardware-dependent. Covered by Robolectric tests only (`RecordingOffMainThreadTest`, `RecordingPersistenceFaultTest`, `RecordingServiceRestartTest`); no device run |

## Commands

Workspace run:

```sh
source /projects/sandbox/.tc/env.sh
export BACKEND_TEST_REQUIRE_PG_TOOLS=true
eval "$(scripts/test-postgres.sh start)"
./gradlew --no-daemon -Duser.home=/projects/sandbox/.tc/home --continue cleanTest \
  :app:assembleDebug :app:assembleRelease :app:assembleDebugAndroidTest :app:testDebugUnitTest \
  :core-domain:test :core-recording:test :core-export:test :core-sensors:test :core-sync:test \
  :core-analytics:test :core-maps:test :reference-server:test :reference-server:build :backend:build :benchmarks:build
scripts/test-postgres.sh stop
./gradlew --no-daemon -Duser.home=/projects/sandbox/.tc/home :app:testDebugUnitTest --rerun
scripts/check-release-r8.sh
scripts/backend-e2e.sh
```

Fresh checkout run: `git clone` of the local repository into `/projects/sandbox/.tc/fresh10/repo` (outside the repository), `GRADLE_USER_HOME` set to a new empty directory, dependency verification on (`gradle/verification-metadata.xml`, wrapper `distributionSha256Sum`). Then the same test and build tasks as above, with PostgreSQL started in the same shell.

## Passed

| Check | Result |
|---|---|
| Workspace build: `assembleDebug`, `assembleRelease` (R8 minified, resource shrinking, lint vital), `assembleDebugAndroidTest`, `:reference-server:build`, `:backend:build`, `:benchmarks:build` | `BUILD SUCCESSFUL`, exit 0 |
| Workspace tests (JUnit XML in each module's `build/test-results`) | 552 tests, 0 failures, 0 errors, 1 skipped (table below) |
| Fresh clone at `17f9f08`, empty Gradle home, dependency verification on | `BUILD SUCCESSFUL in 4m 25s`, 173 tasks executed, 552 tests, 0 failures, 1 skipped |
| `scripts/check-release-r8.sh` on the release mapping | 7 of 7 checks ok (service, worker and WorkManager names kept, `TokenVault` obfuscated) |
| `scripts/backend-e2e.sh` (real distribution, PostgreSQL with fsync on) | 114 passed, 0 failed (`evidence/backend-e2e/summary.md`) |
| `:backend:test` against PostgreSQL 16.2 with real `pg_dump` and `pg_restore` | 48 tests, 0 skipped |
| OSV scan (osv-scanner 2.7.1) of the shipped runtime SBOM (`:app` release, `:backend`, `:reference-server`, `:benchmarks` runtime classpaths, 187 packages) | No issues found. The SBOM was generated in FEAT-005 (2026-12-08 01:38Z). Runtime dependencies have not changed since; `17f9f08` changed only a test-only configuration |
| Diagrams re-rendered with the Mermaid CLI (`tools/render_diagrams.sh`) after their sources were updated for the persistence worker and scoped sync | 4 sources changed, all rendered |
| Portal regenerated (`python3 tools/generate_portal.py`) | written to `portal/` |

| Module | Result files | Tests | Failures | Errors | Skipped |
|---|---|---|---|---|---|
| `:app:testDebugUnitTest` | 36 | 238 | 0 | 0 | 0 |
| `:backend:test` | 7 | 48 | 0 | 0 | 0 |
| `:core-analytics:test` | 3 | 44 | 0 | 0 | 0 |
| `:core-domain:test` | 3 | 20 | 0 | 0 | 0 |
| `:core-export:test` | 5 | 60 | 0 | 0 | 1 |
| `:core-maps:test` | 3 | 10 | 0 | 0 | 0 |
| `:core-recording:test` | 9 | 51 | 0 | 0 | 0 |
| `:core-sensors:test` | 5 | 23 | 0 | 0 | 0 |
| `:core-sync:test` | 10 | 58 | 0 | 0 | 0 |
| `:reference-server:test` | 0 | NO-SOURCE (its contract is exercised by `core-sync` tests) | | | |

The skipped test is `ExchangeRobustnessTest` "third party fit gpx and tcx files decode when provided". It runs only when `INTEROP_FIXTURES_DIR` points to external fixture files, which are not committed. Those files were checked separately in FEAT-004 (`docs/interoperability/independent-validation.md`). The skip is optional input, not an environment block.

Earlier totals (50 at the baseline, 409 and 447 on 2026-12-07, 480 and 529 during this task) are historical.

## Failed

| Check | Result |
|---|---|
| None at the verified revision | |

Found and fixed during this verification. The first fresh clone (at `64fa4b6`) failed, so the workspace results alone did not prove the build reproducible:

1. Dependency verification rejected three build-script artifacts that had no checksums (`guava-parent-33.3.1-jre.pom`, `junit-bom-5.10.2.module`, `kotlinx-coroutines-bom-1.6.4.pom`).
2. After that, 212 Robolectric tests failed with `Path is not a file: .../android-all-instrumented-14-robolectric-10818077-i7.jar`. `app/build.gradle` declared both android-all jars in one configuration, and Gradle conflict resolution kept only the newer one. The workspace passed only because an old copy of the SDK 34 jar was left in `app/build/`.

Fix in `17f9f08`: one configuration per jar, and verification metadata regenerated from an empty Gradle home as described in `docs/security/release-hardening.md`. The SHA-256 of the newly recorded SDK 34 jar matches the copy Maven Central served earlier. Recorded as OI-158 (resolved).

## Not executed

| Check | Reason |
|---|---|
| `docs/testing/physical-device-acceptance.md` (D-01 to D-22) | No device. Listed under Hardware-dependent |
| Instrumented tests (`app-debug-androidTest.apk`) | Compiled only. Needs a device or an accelerated emulator |
| `scripts/backend-load.sh` and `scripts/backend-explain.sh` | Not rerun. The 2026-12-08 results in `evidence/backend-load/result.md` and `evidence/backend-db/explain.md` (FEAT-006) still apply, because backend code has not changed since `c3802ad` |
| trivy and gitleaks | Not rerun. FEAT-005 results in `docs/security/dependency-scan.md`. The only later dependency change is test-only |
| CI service | None is configured (AGENTS.md: avoid unnecessary GitHub Actions) |

## Environmentally blocked

| Check | Exact blocker |
|---|---|
| Android emulator | No `/dev/kvm` and no vmx or svm CPU flags. A software emulator never finished boot earlier (OI-102). Not retried |
| Unmodified `docker compose up` for the backend | Docker CLI is podman without nftables for bridge networks, healthchecks are not scheduled, and cgroups are read-only on rebuild. The image did build and run, and the compose services ran with a host network override (`docs/verification/container-probe.md`) |
| Maven Central from this host (transient) | `repo.maven.apache.org` and `repo1.maven.org` answered HTTP 429 during the fresh clone. That run used the Google Cloud mirror of Maven Central through an init script outside the repository (`maven-central.storage-download.googleapis.com`). The mirror serves the same artifacts, and Gradle checked every one against the committed SHA-256 values. The repository itself still declares only `google()`, `mavenCentral()` and the plugin portal |

## Hardware-dependent

These items have no device evidence. None is accepted. Evidence must follow `docs/testing/physical-device-acceptance.md`.

- Foreground recording, notification, permissions, process death, reboot, and ANR or latency during finalization (#7, OI-118, OI-148)
- GPS accuracy per sport (#2, OI-110)
- BLE heart rate, cycling speed and cadence, power, and running sensors (#4, OI-103, OI-129)
- Health Connect provider, permissions and export (#12, OI-104)
- MapLibre rendering, attribution and map cursor (#1, OI-131)
- Visual UI, TalkBack, font scale, rotation and tablet (#6, OI-105)
- Keystore token vault, WorkManager under Doze, and sync from a device (#13, OI-127, OI-131)
- Minified release build at run time (#8, OI-143)
- Share sheet, document pickers, and import of our exports into other apps (#5, OI-134, OI-157)
- Battery, memory, thermal and database growth (#9, OI-111)

## Awaiting owner acceptance

- Production backend scope, hosting and TLS (#13)
- Map tile provider and offline packs (#1, OI-106)
- ADR 0016 (no database encryption) and the legal items in `docs/security/privacy-policy.md` (#10, OI-143, OI-144)
- Review of ADR 0011, 0014 and 0015 (#5, #13)
- Release signing key custody and distribution (#8, OI-115)
- Project licence (none selected)
- Domain review of analytics formulas and coaching thresholds (OI-124, OI-141)
- Independent documentation review (#11)
- Scope decisions: social features, route planning, more sports, grade-adjusted pace (OI-117, OI-125)
- Original investigation archive, only if further reference work is approved (OI-147)
- Review and merge of pull request #14

## Artefacts

Paths and SHA-256 values: `docs/verification/artifact-checksums.md`. The installable debug APK is `app/build/outputs/apk/debug/app-universal-debug.apk`. The unsigned release APK is `app/build/outputs/apk/release/app-universal-release-unsigned.apk`. APKs are git-ignored and not committed.
