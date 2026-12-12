# Feature matrix

## Current athlete workflows

| Capability | Implementation and qualification |
|---|---|
| Athlete dashboard, history, recording, workouts and profile | Five native destinations. History search, sport and sort filters, workout editor and plan, live/pause/map controls, and activity analysis have task-specific entry points. [Workflow evidence](docs/verification/athlete-acceptance.md). |
| Distance, movement, climb and speed | Versioned accepted-observation stream with optional BLE speed for live presentation and workout guidance. Historical and restored activities keep their method. [Measured results and field gates](docs/verification/measurement-quality.md). |

This matrix tracks the independent engineering application only. Status categories are explicit: **implemented+automatically verified**, **implemented+runtime verified**, **implemented awaiting hardware/runtime**, **partial**, **externally blocked**, **outside scope**, or **not implemented**.

Requirement-level traceability: `docs/verification/traceability-matrix.md`. Latest consolidated results: `docs/verification/final-verification.md`.

## Evidence classes

Rows in the second table use these labels. They are the same labels as `docs/reference/reference-derived-understanding.md`.

| Label | Meaning |
|---|---|
| directly observed | read from the reference package metadata (manifest, resource names, archive listing) in a bounded static study. Nothing was run |
| static | concluded from those names and counts, or from our own source, without running anything |
| public doc | taken from Android documentation, Bluetooth specifications, file format documentation or published research |
| inference | our own reasoning, unchecked against the reference |
| independent | what this repository does, built from our own requirements |

The first table below ("Implementation status") records only our implementation and its evidence. It makes no claim of parity. "Evidence" in it means tests, not reference observations. Hardware-dependent items are never marked accepted (`docs/verification/acceptance-status.md`).

## Implementation status

[Focused Performance native acceptance](docs/design/focused-performance-native.md) maps the five destinations to existing capabilities and records candidate-specific evidence.

| Capability | Evidence | Status |
|---|---|---|
| Independent application identity `com.recoveredfitness.app` | Gradle manifest; debug APK builds | implemented+automatically verified |
| Portable multi-module reproducible build | committed wrapper with checksum, dependency verification metadata; fresh `git clone` with an empty Gradle home builds and passes 552 tests at `17f9f08` (`docs/verification/final-verification.md`, OI-158) | implemented+automatically verified |
| Domain validation | finite/range checks through module tests | implemented+automatically verified |
| Recording state machine | JVM transition and interruption tests | implemented+automatically verified |
| Authoritative service-to-UI state | `RecordingStateCenter`; compile and UI source evidence | implemented awaiting runtime |
| Recording writes off the main thread (OI-148): one ordered persistence worker for checkpoints, finalization, discard and recovery; bounded sample backlog; service stays foreground until finalization completes | Robolectric tests `RecordingOffMainThreadTest`, `RecordingPersistenceFaultTest`, JVM `RecordingWorkerTest`. No device latency measurement | implemented+automatically verified, device latency awaiting hardware |
| Foreground recording service | service/notification implementation | implemented awaiting runtime |
| GPS/network provider fallback | service implementation | implemented awaiting runtime |
| Location stale/future/accuracy ingestion gate | JVM tests | implemented+automatically verified |
| Permission contextual UX | source implementation; sport choice kept across the permission prompt (Robolectric test) | implemented awaiting runtime |
| Confirmation before discard recording and delete route | Robolectric view tests | implemented+automatically verified |
| GPX/TCX import off the main thread with size limit and cancel | reader tested; threading by code review | implemented+automatically verified in part |
| Monotonic elapsed time, recording segments, typed pause intervals (manual, auto, system) | JVM synthetic-clock tests (`RecordingTimeSemanticsTest`); ADR 0006. Auto pause is produced by `AutoPauseDetector` when the user enables it (`AutoPauseAndLapTest`) | implemented+automatically verified |
| Restart and reboot handling with discontinuity markers | JVM and Robolectric tests with a synthetic clock; real reboot not run | implemented+automatically verified in logic; awaiting hardware |
| Pause-aware geographic boundaries | JVM calculator tests | implemented+automatically verified |
| Incremental recording persistence | Robolectric tests and benchmark | implemented+automatically verified |
| Crash/interruption recovery | Robolectric lifecycle and service restart tests; corrupt state is quarantined and reported; prepared instrumented test compiled, not run | partial; real process-kill acceptance outstanding |
| Finished activity transactional/idempotent save, including fault injection | Robolectric tests (`ActivityStoreStage0Test`, `RecordingLifecycleTest`) | implemented+automatically verified |
| Activity deletion cascades to points, splits, timing, provenance, exports and sensor samples | Robolectric test | implemented+automatically verified |
| Persisted splits and calculation provenance | Robolectric round trip | implemented+automatically verified |
| Database migrations through v14, one list for fresh install and upgrade | real SQLite fixtures for v1 to v8 plus baseline fresh v8, upgrade tests for v9 to v14 (v14: `SchemaMigrationTest` upgrades a real v13 database), `sqlite_master` comparison | implemented+automatically verified; fixtures are reconstructed, not from shipped builds |
| Activity history/detail/delete/edit | persistence tests plus functional UI | implemented+automatically verified at data layer; runtime UX outstanding |
| Distance/speed/pace/moving/active duration | synthetic JVM tests | implemented+automatically verified |
| Sport-specific plausibility/moving policies | JVM tests | implemented+automatically verified |
| Antimeridian-safe distance | implementation/test coverage | implemented+automatically verified |
| Elevation noise filtering | JVM tests | implemented+automatically verified |
| Interpolated complete/partial splits, pause-aware | JVM tests and golden fixtures | implemented+automatically verified |
| Incremental O(1) live metrics | JVM equivalence test against batch calculation | implemented+automatically verified; no device profiling |
| Functional navigation shell | source and build evidence | implemented awaiting runtime; production visual acceptance partial |
| Adaptive light/dark colors | implementation evidence | partial; accessibility audit pending |
| MapLibre Native track map behind `TrackMapRenderer` (ADR 0013; osmdroid removed) | `MapStylesTest` (style and GeoJSON, offline style has no URL), APK builds with the native library; view not rendered on a device | implemented awaiting runtime; production tile provider undecided (OI-106) |
| Offline track geometry fallback | geometry tests and renderer implementation | implemented+automatically verified |
| Curated offline map package | none | not implemented |
| GPX export/import | round-trip, namespace, XXE and diagnostic tests | implemented+automatically verified |
| TCX export/import | round-trip tests | implemented+automatically verified |
| Rich GPX/TCX (heart rate, cadence, power, TCX laps), streaming bounded import with cancellation | `ExchangeRoundTripTest` | implemented+automatically verified; GPX has no laps, TCX needs lap calories (see activity-formats.md) |
| FIT subset import/export, independent implementation after licence review (ADR 0011) | `ExchangeRoundTripTest` (round trip, CRC check value, big endian, compressed timestamps, unknown messages, corruption) | implemented+automatically verified; import agreed with fitdecode on 35 third-party device files, exports read by fitdecode and fitparse (`docs/interoperability/independent-validation.md`); not opened in Garmin Connect or a device |
| FIT export and share from the activity detail screen, GPX/TCX/FIT export with heart rate, cadence, power, laps from stored data | `ActivityExportFlowTest`, `ToolsComposeTest` | implemented+automatically verified; share sheet and file provider not run on a device |
| Sport and sub sport kept in FIT (`sub_sport`) and GPX (`type`); TCX limitation shown in the UI | `ExchangeRobustnessTest`, `ActivityExportFlowTest` | implemented+automatically verified; TCX cannot hold variants |
| Imported laps stored with the activity | `ActivityExportFlowTest`, `ExchangeRobustnessTest` | implemented+automatically verified |
| Hide first and last 200 m of the route on export and share | `ExchangeRobustnessTest`, `ActivityExportFlowTest` | implemented+automatically verified; per export option, distance from the privacy settings |
| Privacy zones (home, work) and trim distance for export and share | `ExchangeRobustnessTest`, `ActivityExportFlowTest` (`PrivacySettings`) | implemented+automatically verified; form in You > Location privacy for exports not run on a device (OI-144) |
| Import hardening: truncation at every length, random corruption, bad CRC, huge file limit, cancellation, billion laughs, duplicate import | `ExchangeRobustnessTest` | implemented+automatically verified |
| Independent validation (third-party files, fitdecode, fitparse, gpxpy, GPX and TCX XSDs) | `tools/interop_validate.py`, `independent-validation.md` | executed in the sandbox; not part of CI because the fixtures are not committed |
| BLE cycling speed/cadence (CSC), cycling power and running speed/cadence parsers with rollover handling | `CyclingSensorsTest` | implemented+automatically verified; the Android BLE client subscribes and stores samples (`LiveSensorHubTest`, `LiveSensorStoreTest`); not verified with real sensors (OI-129) |
| Full machine-readable export and passphrase-encrypted backup/restore (ADR 0012) | `BackupTest`, `AppBackupTest` (byte identical re-export after restore into an empty database) | implemented+automatically verified; screens in You include encrypted, owner-scoped training documents, `YouViewModelTest` covers backup and restore through the view model, pickers not run on a device (OI-130) |
| Account and server scoped sync (ADR 0015, schema v14): separate queue, versions and cursors per account and server, consent dialog before local activities or documents are uploaded, switching that keeps the old session until the new sign in succeeds, logout retention choice, synchronized-data and account deletion (`DELETE /api/v1/sync/data`, `DELETE /api/v1/account`), error classification with bounded backoff, jitter, retry budget, terminal failures and Retry in You > Sync | `AccountIsolationTest` (app, MockWebServer), backend `AccountIsolationTest` (real PostgreSQL), `ErrorClassificationTest`, `SchemaMigrationTest` v14 | implemented+automatically verified; no device run |
| Android sync client: durable SQLite outbox (schema v10), WorkManager worker, Keystore token vault, remote change applier, `SyncEngine` with backoff, token refresh, tombstones | `SyncEngineTest`, `SyncTests`, `TokenVaultTest`, `HttpSessionTransportTest`, `ServerAddressTest`, `SyncClientIntegrationTest` (real engine and HTTP transport against the backend and PostgreSQL) | implemented+automatically verified; sign-in, server address policy, server logout on sign-out, sync reset on account or server change and status in You (`YouViewModelTest` against a mock server), single-flight token refresh; Keystore not run on a device (OI-127, OI-131) |
| BLE heart-rate parser | byte-level JVM tests | implemented+automatically verified |
| Android BLE scan, user selection by address, connect timeout, bounded reconnect | compile-tested implementation; retry logic JVM tested (`ReconnectPolicyTest`) | implemented awaiting hardware |
| Sensor persistence/session association | heart-rate stored only while recording, keyed to the session id; JVM/Robolectric test of the binding | implemented+automatically verified in logic; awaiting hardware |
| Heart-rate zones/average/max | JVM test; explicit non-medical reference max | implemented+automatically verified |
| Health Connect exercise/distance/HR export | official client integration and mapping test; local duplicate prevention tested | implemented awaiting hardware/provider runtime |
| Historical statistics/personal records/trends | JVM analytics tests plus UI integration | implemented+automatically verified |
| Weekly distance goals | Robolectric persistence test and UI | implemented+automatically verified |
| Saved reusable routes | Robolectric persistence test and map UI | implemented+automatically verified at data layer |
| Offline retry queue/backoff (legacy in-memory `UploadQueue`) | JVM tests | implemented+automatically verified; superseded by the durable sync outbox |
| Owner-controlled reference authentication | PBKDF2/token integration test | implemented+automatically verified |
| Reference activity upload/idempotency/conflict | integration tests | implemented+automatically verified |
| Reference export/deletion methods | implementation/compile verification | partial; additional integration coverage pending |
| Production synchronization/accounts | backend e2e passed (114 checks); owner hosting, TLS and security review absent | awaiting owner (deployment) |
| Social/clubs/challenges/community features | would require backend/community data; not faked | outside current scope |
| Route planning/navigation guidance | only saved route display exists | partial/not implemented |
| Notifications beyond recording controls | none | not implemented |
| Security/privacy hardening | backup/extraction/cleartext disabled, scoped permissions, OSV/lint/trivy/gitleaks scans, dependency upgrades, checksum-verified Gradle build, R8 release build, ADR 0016 (no DB encryption), privacy policy draft | implemented+automatically verified where static; minified build and Keystore not run on a device (OI-143) |
| Dependency vulnerability/license review | licence inventory; OSV, trivy, gitleaks and lint results (`docs/security/dependency-scan.md`); OSV rescan of the shipped SBOM 2026-12-08: no issues | implemented+automatically verified (manual, no CI gate, OI-114) |
| Release signing/distribution | guide only; no owner key authorized | externally blocked |
| Runtime emulator/device acceptance | Hosted API 36 installation, upgrade, recording, training and UI journeys. See [candidate matrix](docs/verification/athlete-acceptance.md) for scope. | implemented and verified on emulator, awaiting physical qualification |
| Long-duration battery/field accuracy | no hardware measurement | implemented awaiting hardware / not accepted |
| Shared pure-Kotlin analytics module `core-analytics` (ADR 0007) | Golden tests against an independent Python generator (`tools/golden`) | implemented+automatically verified; used by the Insights, Analysis and Training screens |
| Sport taxonomy (trail run, gravel, mountain bike, e-bike, indoor run and ride, workout), manual activity entry, session RPE at finish and on the detail screen, laps saved with the activity | `ManualActivityAndTaxonomyTest`, `ManualRpeLapStoreTest`, `ManualEntryFormTest`, schema v12 fixture test, `ShellComposeTest`; `docs/algorithms/sport-taxonomy.md` | implemented+automatically verified; device acceptance pending. Session RPE and marked laps sync (OI-140) |
| Insights screens: training load (ATL, CTL, balance, monotony, strain), personal bests, critical speed, per-activity best efforts with record marks, drift, decoupling and efficiency, each with an explicit insufficiency state | `InsightsTest` (core-analytics), `InsightsComposeTest`; `docs/algorithms/training-analytics.md` section Insights | implemented+automatically verified; not run on a device; formulas still need domain review (OI-124) |
| Sync of workouts, plans, goal and profile through a document change feed with tombstones, conditional writes and copy-on-conflict | backend `DocumentFeedTest`, `DocumentClientIntegrationTest` (real PostgreSQL, two devices), `DocumentSyncEngineTest`, `DocumentSyncTest`; ADR 0014 | implemented+automatically verified; not run from a device (OI-135) |
| Training intelligence completeness (FEAT-007): time in HR and power zones per activity, normalized power, power bests, critical power, race estimates (Riegel), interactive load chart with readout and recent loads, week comparison, configurable and disclosed recovery rules, frontend audit | `TrainingIntelligenceTest` (core-analytics), `TrainingIntelligenceComposeTest` and small-screen test (Robolectric), `PlanCalendarTest`; `docs/design/frontend-audit.md`, `docs/algorithms/training-analytics.md` | implemented+automatically verified; not run on a device (D-23 to D-28); week start still Monday (OI-141) |
| Month calendar of plan and activities, missed-session move and skip, skipped status, recovery weeks with suggestion and warning | `PlanCalendarTest`, `PlanCalendarComposeTest`, `PlanEditingViewModelTest`; `docs/algorithms/plan-calendar.md` | implemented+automatically verified; rules and recovery weeks are configurable per plan, with a published rationale and independent coach review pending (OI-141); not run on a device |
| Training load (separate sRPE, Edwards and Banister TRIMP models), zones, ATL/CTL-style trends with missing-history vs rest, monotony and strain | `GoldenAnalyticsTest`; `docs/algorithms/training-analytics.md` | implemented+automatically verified; formulas need domain review (OI-124) |
| Grade-adjusted pace for outdoor runs and trail runs | `GradeAdjustedPaceTest`; Activity detail → Analysis | implemented; field validation pending (OI-124) |
| Rolling best efforts, PR detection, HR drift, aerobic efficiency and decoupling, critical speed and critical power | `GoldenAnalyticsTest` | implemented+automatically verified; best efforts, drift, decoupling, efficiency and critical speed are on screen (FEAT-008); critical power is on screen (`insights/2`); separate Session RPE, Edwards and Banister trends are available in Insights |
| Versioned sync contract (OpenAPI 3, DTOs, conflict resolver, tombstones) ADR 0008 and 0009 | `SyncContractTest`, `ContractExamplesTest`, `tools/validate_openapi.py` | implemented+automatically verified; implemented by `backend/`; app client is `SyncEngine` and `SyncCoordinator` (FEAT-005) |
| Persistent backend `backend/` (Ktor, PostgreSQL, Flyway; ADR 0010): auth with refresh rotation and revocation, account delete, sync push/changes, activities REST, profile, goals, workouts, plans, rate and size limits, health, backup and restore scripts | `backend` integration tests against real PostgreSQL 16 (48 tests including restart persistence, isolation, conflict, tombstones, migrations V1 to V3, backup and restore with real `pg_dump`); `scripts/backend-e2e.sh` 114 checks; load and query-plan evidence in `evidence/`; `docs/operations/` | implemented+automatically verified; image built and run, unmodified compose start environmentally blocked here; no TLS deployment or penetration test; app sync client is `SyncEngine` and `SyncCoordinator` |
| Compose design system, light and dark themes, five-tab shell (Today, Activities, Record, Training, You) | `ShellComposeTest` (Robolectric, 13 tests), compiled `ShellInstrumentedTest`, `docs/design/design-system.md` (contrast calculated) | implemented+automatically verified (Robolectric only); no visual or device evidence (OI-105) |
| Activity detail with charts (elevation, speed, heart rate), touch or step cursor, cursor marked on the map | `ChartSeriesTest`, `ShellComposeTest` (cursor semantics) | implemented+automatically verified; MapLibre marker not seen on a device |
| Workouts (warm-up, repeated intervals, cool-down, optional target), plans, schedule, adherence, step guidance during recording | `TrainingTest` (core-domain), `TrainingStoreTest` (schema v11), `ShellComposeTest` | implemented+automatically verified; workouts and plans sync through the document feed (OI-135); account/server ownership and explicit legacy recovery (OI-154, OI-159) |
| Athlete profile and HR, power and pace zones | `YouViewModelTest`, `TrainingStoreTest` | implemented+automatically verified |
| Sensors, routes, file import, Health Connect, notification discard confirmation, delete all, totals, in Compose (the View `MainActivity` is removed) | `ToolsComposeTest`, `ImportViewModelTest`, `ShellComposeTest` | implemented+automatically verified; Bluetooth, Health Connect, file picker and share sheet not run on a device (OI-134) |
| Live cadence and power on the recording screen, laps, auto-pause, keep-screen-on, target check and cues | `ShellComposeTest`, `WorkoutCuesTest`, `AutoPauseAndLapTest`, `WorkoutRecoveryTest`, `RecordingServiceRestartTest` | implemented+automatically verified, including durable workout and pause recovery. Device evidence is pending. Laps are saved with the activity, FIT and TCX export use pause-correct boundaries, and the foreground service supports optional offline speech (OI-136) |
| Internal HTML design prototype with synthetic data | `docs/design/prototype.html` | prototype only; not the app |

## Reference-informed capability coverage

The reference product was studied statically for orientation. Seventeen published investigation documents are accessible. The complete investigation archive and reference runtime evidence remain unavailable. REA and Craft Anything ran on the independent APK in Codex Cloud. Parity means "we have a capability that serves the same user need in our scope". It does not mean equivalence, and it is never claimed for behaviour, accuracy or quality.

| Capability area | Reference evidence class | What we know about the reference | Our implementation | Our evidence class | Gap |
|---|---|---|---|---|---|
| Record, view, analyse core | directly observed, static | feature-named component groups centred on recording, activity detail, analysis | Recording service, detail with charts and analysis, insights | independent | no device run |
| Social, clubs, chats, challenges, competitions, subscriptions | directly observed (names only) | a large layer around the core | not built, outside scope (OI-117) | inference | by decision |
| Five-destination navigation with record in the middle | directly observed, public doc (Material guidance) | bottom bar | five tabs Today, Activities, Record, Training, You | independent | visuals unseen |
| Recording screen states (GPS state, auto-pause, laps, recovery message, spoken cues) | directly observed (resource names), inference | the states exist | GPS state, auto-pause, laps, recovery banner, sound and vibration cues. Optional offline spoken cues | independent | OI-136 |
| Activity type taxonomy | directly observed (about 55 types) | flat list with variants | 12 sports | independent | water, winter, racket, gym not built |
| Permissions footprint | directly observed | many, partly for social and commercial features | minimal set (see audit) | independent | none |
| Trend views, best efforts, personal records, goals | directly observed (names), public doc (models) | present | training load with an interactive chart, best efforts, critical speed and power, race estimates, personal bests, weekly goal | independent | domain review of formulas (OI-124) |
| Structured workouts and plans | directly observed (workout and plan names) | present | workouts, plans, calendar, adherence, recovery weeks | independent | coach review of thresholds (OI-141) |
| Sensors | public doc (Bluetooth SIG) | n/a | heart rate, CSC, power, RSC | independent | no real sensor |
| Health integration | public doc (Health Connect) | reads many record types | writes exercise, distance, heart rate | independent | no provider run |
| Sync and accounts | inference | server side not observable | own backend and client | independent | deployment |
| Maps and route features | directly observed (names), public doc | map destination exists | MapLibre track map, saved routes | independent | no route planning, no heatmaps, no offline packs |
| Grade-adjusted pace | directly observed (names only) | present | outdoor run analysis from the published Minetti curve | independent | field validation pending |
| Segments, photos, widgets, strength training, gear | directly observed (names only) | present | outside current implementation | inference | product scope |
