# Mechanism catalogue

This catalogue maps implemented mechanisms to triggers, inputs, rules, state, failure behavior and verification. “Implemented” means source exists and automated or stated evidence exists; it does not imply production acceptance.

| Mechanism | Trigger | Inputs/preconditions | Processing sequence and rules | State/data outputs | Errors/recovery | Source and tests |
|---|---|---|---|---|---|---|
| Recording control | Explicit UI or notification intent | action, sport, permission, active state | Service delegates transition to pure state machine; invalid transitions fail closed | authoritative snapshot, session row | invalid command stops safely; duplicate commands serialized on main thread | `RecordingService`, `RecordingStateMachine`; JVM tests |
| Authoritative state observation | Any service transition/sample | recording snapshot | Service publishes immutable snapshot to `RecordingStateCenter` StateFlow | UI enabled/disabled state and live metrics | UI does not own contradictory state | `RecordingStateCenter`, `ui/RecordViewModel` |
| Location acquisition | start recording | fine location permission, provider availability | GPS preferred, network fallback, 1 s request interval | Android location callbacks | missing permission/provider stops service; no hardware claim | `RecordingService` |
| Location quality ingestion | location callback | timestamp, age, future skew, accuracy | stale >10s/future >2s/accuracy >50m rejected; degraded accepted | accepted sample append or rejection | rejected samples are not persisted | `LocationQualityGate`; JVM tests |
| Sample persistence | accepted sample/state transition | snapshot and point | transaction upserts parent session then inserts one ordered sample row | incremental durable recording state | no whole-session rewrite; foreign keys enforced | `RecordingCheckpointStore`; Robolectric tests/benchmark |
| Interruption recovery | service creation with active rows | session/sample rows | loads latest active/paused session and ordered samples; marks recoverable | restored state machine | malformed data returns no recovery state rather than crashing | `RecordingCheckpointStore`; instrumented test prepared |
| Pause timing | pause/resume/stop | wall time and monotonic elapsed realtime | wall time displayed; monotonic delta accumulated for pause duration | pause totals and break indices | wall-clock regression cannot corrupt duration when monotonic supplied | state-machine regression test |
| Pause geographic boundary | first post-resume sample | source sample index | segment crossing boundary is excluded from distance and counted as pause | pause-aware metrics | prevents drift during pause becoming distance | calculator tests |
| Activity finalization | stop action | active/paused session, >=2 samples | sport policy calculation, stable session ID, transactional summary+points insert | completed activity, cleared recovery rows | fewer than 2 samples discarded; stable IDs prevent duplicate completion | `RecordingService`, `ActivityStore` |
| Activity editing | user save metadata | existing ID, name/notes | updates metadata and edited timestamp only | edited summary | original observations immutable | `ActivityStore` test |
| Deletion | explicit confirmation | activity/route ID | delete parent; cascade or explicit child removal | local rows removed | user confirmation; no remote deletion implied | UI/store |
| Distance/metrics | stop or import | ordered observations | validation, haversine, antimeridian normalization, moving/active time, elevation, speed | metrics object | invalid/nonmonotonic/implausible points rejected | `ActivityCalculator`; extensive JVM tests |
| Split generation | metrics calculation | accepted segments and break indices | constant-speed interpolation to exact 1 km boundaries; final partial marked incomplete | split list | sparse input approximation documented | calculator tests |
| Map rendering | record/detail/route screen | track points | MapLibre `MapView` with GeoJSON track source and camera bounds (`MapLibreTrackMapView`); `core-maps` generates the style and GeoJSON | interactive map | empty track renders without a polyline; online tiles require explicit opt-in and otherwise geometry remains local/offline | `TrackMapRenderer`, `MapStyles`, `TrackGeometry` |
| Track simplification | future/large track rendering | points, tolerance | Ramer-Douglas-Peucker in lon/lat space | simplified geometry | <=2 points unchanged | `TrackGeometry`; JVM tests |
| GPX export | explicit export/share | activity | XML escaping, GPX 1.1 track serialization | app-private GPX file | explicit user action only | `GpxCodec`; round-trip tests |
| GPX import | SAF file selection | XML <=30MB | hardened XML parser, namespace-tolerant track/route point extraction, timestamp validation, recalculation, deterministic content ID | imported activity or precise failure/warnings | DTD/entities disabled; invalid/missing timestamps reported | `GpxCodec`, `ActivityImportService`; security/namespace tests |
| TCX export/import | export or SAF selection | activity/XML <=30MB | position/time/altitude serialization/parsing | TCX file or imported activity | unsupported extensions documented as data-loss limitation | `TcxCodec`; round-trip tests |
| FIT import (app) and FIT writer (library only, no export button in the UI) (independent subset, ADR 0011) | user import in You, Import | `.fit` file | independent reader and writer of definition and data messages, CRC-16 check, compressed timestamps, unknown messages skipped | activity with sensor samples. The writer in `core-export` is covered by round-trip tests | corrupt or oversized input gives a precise error, no partial save | `core-export` FIT codec; `ExchangeRoundTripTest`; no real device files tested |
| BLE scan/connect | user scan action | Bluetooth enabled, scan/connect permissions | scan filtered by public Heart Rate Service 0x180D, connect GATT, discover services | connection state flow | unavailable adapter/scanner/service surfaces failure; no hardware compatibility claim | `BleHeartRateClient` |
| Heart-rate parsing | BLE notification | characteristic bytes | Bluetooth SIG flag-aware uint8/uint16, energy, RR parsing | measurement model | malformed/truncated input rejected | parser JVM tests |
| Sensor persistence | application-level measurement flow | measurement, active session ID | stores timestamped bpm and RR metadata linked to recording session when present | sensor_samples rows | process-lifetime limitation documented | `RecoveredFitnessApplication`, `SensorSampleStore` |
| Heart-rate analysis | detail/progress render | measured samples | configurable reference max (default 190) time-in-zone, average, max | measured summary | explicitly not medical/proprietary estimate | `HeartRateAnalytics`; JVM test |
| Health Connect export | explicit user export | provider available, exercise/distance/HR write permissions | official client inserts exercise, distance and measured heart-rate records with phone provenance/client ID | Health Connect records + local export marker | unavailable/revoked permissions fail visibly; repeated local export prevented | `HealthConnectManager`; mapping test; hardware acceptance pending |
| Offline retry queue | enqueue/process | activity, service result | exponential backoff 30s x 2^attempt capped, max attempts | pending/uploaded/failed task | offline/retryable requeue; nonretryable fail | `UploadQueue`; JVM tests |
| Reference auth | manual test action | local endpoint,user,password | PBKDF2 password hash, random bearer token | in-memory token | invalid credentials 401; no embedded credential | reference server integration tests |
| Reference upload | manual upload | bearer token, activity JSON | client activity ID idempotency; changed content conflicts | accepted remote ID/rejection | network errors offline; 4xx nonretryable | `HttpActivitySyncService`; integration tests |
| Reference deletion/export | client method | bearer token/remote ID | owner-scoped deletion and full activity listing | deletion/export JSON | unauthorized/not found errors | reference server/client methods |
| Weekly goal | user saves positive km goal | goal input | local goal row and trailing 7-day distance calculation | visible progress | invalid input rejected with message | `GoalStore`, Robolectric test |
| Saved routes | user saves activity track | activity points | copies timeless geometry into route tables | reusable route map | no backend/social dependency | `RouteStore`, Robolectric test |

## FEAT-005 additions

| Mechanism | Trigger | Behaviour | Code |
|---|---|---|---|
| Durable sync | activity saved, edited or deleted while sync is enabled; user enables sync | change appended to `sync_outbox`, unique WorkManager job (network required, exponential backoff) pushes batches, refreshes the token once on 401 (single-flight for the whole process, so the worker and a manual sync never present the same refresh token twice), pulls the change feed and applies it | `SyncCoordinator`, `SqliteSyncOutbox`, `SyncWorker`, core-sync `SyncEngine`, `HttpSyncTransport` |
| Token storage | sign-in or refresh | tokens encrypted with a Keystore AES-GCM key | `TokenVault` |
| Sign-out and account switch | user signs out, or signs in as another account or server | best-effort server logout, tokens cleared, sync off; a different account or server resets the sync bookkeeping before local data is queued | `YouViewModel`, `SyncCoordinator.resetSyncState`, `HttpSyncTransport.logout` |
| BLE cycling sensors | notification bytes | CSC, cycling power and RSC parsing, rollover-safe rates | core-sensors `CyclingSensors.kt` |
| Import | user picks a file | format detection, bounded streaming parse, deterministic id, sensor samples stored with the activity | `ActivityImportService.importStream` |
| Backup | You, Your data (pick a file) | deterministic JSON export, optional PBKDF2/AES-GCM container, idempotent restore | `FullExport`, `BackupCrypto`, `AppDataExporter` |

## FEAT-006 to FEAT-008 additions

| Mechanism | Trigger | Behaviour | Code and tests |
|---|---|---|---|
| Compose shell | launch | `AppActivity` hosts `AppShell` with five tabs. View models expose immutable state flows and reload when the tab or the recording state changes | `ui/AppShell.kt`, `ShellComposeTest` |
| Workout guidance | a workout is followed on Record | pure step logic picks the current and next step, checks the target range, and the UI plays a sound and vibration cue at each change while visible | `core-domain/Training.kt`, `WorkoutCuesTest`, `TrainingTest` |
| Auto-pause | setting on, recording | stationary detector produces a pause typed AUTO. Resume ends only an AUTO pause | `AutoPauseAndLapTest` |
| Manual laps | Lap button | lap stored in `recording_laps` when marked and copied to `activity_laps` on save | `ManualRpeLapStoreTest` |
| Manual activity entry | Activities, Add manually | validated form creates an activity without a track, flagged manual | `ManualActivityAndTaxonomyTest`, `ManualEntryFormTest` |
| Session RPE | after finishing or on the detail screen | rating stored on the activity and used for session load | `ManualRpeLapStoreTest` |
| Insights | Training, Insights and Activity detail, Analysis | repository reads activities into `core-analytics`: ATL, CTL, balance, monotony, strain, best efforts, critical speed, drift, decoupling, efficiency, each with an insufficiency state | `InsightsTest`, `InsightsComposeTest` |
| Plan calendar | Training | month view of planned sessions and activities, move or skip a missed session, recovery week suggestion | `PlanCalendarTest`, `PlanEditingViewModelTest` |
| Live sensors | scan and connect in You, Sensors | one GATT descriptor write at a time for heart rate, CSC, power and RSC. Readings stored only while recording, keyed to the session | `LiveSensorHubTest`, `LiveSensorStoreTest`, `ReconnectPolicyTest` |
| Document sync | sync run | after activities, workouts, plans, goal and profile are pushed and pulled through the document change feed with revisions and tombstones. Conflicting edits keep a copy | `DocumentSyncEngineTest`, `DocumentSyncTest`, ADR 0014 |
| Backend accounts and tokens | register, login, refresh | bcrypt hash, 256-bit opaque tokens stored as SHA-256 digests, refresh rotation with reuse detection, a 10 second reuse grace period, per-address, per-user and invalid-token rate limits, per-account activity and stream-point quotas | `backend` integration tests on PostgreSQL |
| Import and Health Connect in Compose | You, Import; activity detail | file picker, bounded streaming import with cancel; Health Connect export with permission rationale entry point | `ImportViewModelTest`, `ToolsComposeTest` |
