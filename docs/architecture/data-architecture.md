# Data architecture

## Storage ownership

All primary user data is stored locally in the app-private SQLite database `recovered-fitness.db`. `SchemaMigrations` is the single, versioned definition of the schema and `RecoveredFitnessDatabase` applies it. Foreign-key enforcement is enabled in `onConfigure`; nested writes use explicit transactions. Business rules remain outside SQLite so they can be tested on the JVM.

## Schema version 9

Version 9 is the Stage 0 revision. The additions below are marked (v9).

### Completed activity tables

`activities`
- `id` primary key. Recording-origin activities use the stable recording session ID; imported activities use a deterministic SHA-256 content-derived ID.
- `type`, `started_at`, `ended_at`.
- calculated metrics: `elapsed_ms`, `moving_ms`, `active_ms` (v9), `distance_m`, elevation gain/loss, average/maximum speed.
- index `activities_started_at` (v9) serves the history list ordered by start time. List queries read summary columns only, never points or samples.
- editable metadata: `name`, `notes`, `edited_at`.

`activity_points`
- primary key `(activity_id, sequence)` and foreign key to `activities` with cascade.
- ordered original observations: timestamp, latitude, longitude, optional altitude, horizontal accuracy, sensor speed.
- Editing metadata does not alter this observation table.

`activity_splits`, `activity_segments`, `activity_pause_intervals`, `activity_discontinuities`, `activity_provenance` (v9)
- all keyed by `activity_id` with a foreign key to `activities` and `ON DELETE CASCADE`.
- splits are stored (previously they were recomputed or empty), segments hold active time per advancing period, pause intervals are typed `MANUAL`, `AUTO` or `SYSTEM`, discontinuities record process restarts and reboots, provenance holds method version, parameters and an input hash. See ADR 0006.
- these tables are derived data; `activity_points` stays the immutable observation record.

`integration_exports`
- primary key `(activity_id, target)`; foreign key to `activities` with cascade (v9, through a table rebuild).
- records user-controlled export completion, currently Health Connect, to prevent repeated local exports.

### Active recording recovery tables

`recording_sessions`
- one row per active/interrupted recording session.
- state, sport, wall-clock start/end, accumulated pause duration, wall/monotonic pause-start timestamps, pause-boundary sample indices, update time.
- `timing` (v9): JSON with boot id, last anchor, segments, pause intervals and discontinuities.
- state `QUARANTINED` marks a session that could not be read at recovery. It is kept, not loaded again, and described in `recovery_diagnostics`.
- monotonic timing protects duration arithmetic from wall-clock changes; wall time remains the user-visible timestamp.

`recording_samples`
- primary key `(session_id, sequence)` and foreign key to `recording_sessions` with cascade.
- one insert per accepted location sample.
- This replaces the former whole-session JSON checkpoint and avoids write amplification.

`recording_workout` (v17)
- One optional row per active session. The recording transaction stores the workout definition and its owner scope. Subsequent workout edits cannot alter the in-flight workout.
- The interval index, active-time and distance origins, and cue claims are committed with the recording timing anchor. Recovery preserves the saved interval and restarts any unfinished sensor-warning dwell with fresh observations.
- Cue playback follows the commit. A crash between the commit and playback can omit a cue. Recovery suppresses replay of a committed cue.
- The row is deleted with its recording session on discard or successful finalization. A legacy active recording without a workout row still recovers as an ordinary recording.

The legacy `recording_checkpoint` table may remain in upgraded databases for evidence/migration safety, but new runtime code does not use it.

### Sensor, diagnostics, goals and routes

`sensor_samples`
- timestamped sensor measurements, currently heart rate in bpm, and RR metadata.
- `recording_session_id` is the session id, which is also the activity id after finalization. Heart-rate is stored only while a recording is in state RECORDING.
- A sample is written before its activity exists, so a foreign key is not possible. The trigger `activities_delete_cleanup` (v9) deletes a deleted activity's samples. Index `sensor_samples_session` (v9) serves per-session reads.

`recovery_diagnostics` (v9)
- append-only log of recovery problems: quarantined sessions, failed legacy checkpoint import, recordings dropped for too few samples, import failures, and orphan cleanup counts.

`goals`
- user-configured goal rows; currently the weekly distance goal.

`routes` and `route_points`
- reusable route geometry saved from completed activities.
- route geometry intentionally has no timestamps, social data or backend dependency.

## Transactions and idempotency

- Finalization (`ActivityStore.finalizeRecording`) writes the activity, points, splits, segments, pauses, discontinuities and provenance and deletes the in-progress recording in one transaction. A failure leaves the recording intact and the call can be repeated.
- Activity insertion uses conflict-ignore semantics with stable IDs; if the activity row already exists nothing else is written, so retrying finalization does not duplicate or alter a completed activity.
- Bulk activity deletion is one transaction (`deleteActivities`).
- Recording sample append and session-state upsert occur in one transaction; the parent session is upserted before the child sample to preserve foreign-key integrity.
- Session metadata updates use insert-ignore followed by update rather than SQLite `REPLACE`, because `REPLACE` would delete the parent row and cascade-delete samples.
- Route insertion is transactional.

## Migration policy

Schema migrations are one ordered list in `SchemaMigrations`. A fresh install runs the list from version 0, and an upgrade runs the steps after the stored version, so both paths use the same statements. `SchemaMigrationTest` builds real SQLite files for every historical version from v1 to v8, plus the exact baseline fresh-install v8 shape, migrates each with `RecoveredFitnessDatabase`, and compares `sqlite_master` and table structure with a fresh install. The historical DDL is reconstructed from the baseline upgrade code, not from shipped builds.

Version 9 adds the tables and index above, rebuilds `integration_exports` with a foreign key (creating it first for baseline v8 installs that never had it), backfills `active_ms` from `elapsed_ms` (so for activities recorded before v9, active time includes any time the recording was paused; pause intervals were not stored then and cannot be reconstructed, while new activities exclude paused time), and removes sensor samples that belong to no activity and no recording. The number removed is written to `recovery_diagnostics`. A legacy v1 checkpoint that cannot be imported stays untouched and is reported there too. New migrations require fixture tests and must not silently drop completed activities or original observations.

## Privacy and deletion

Cloud/device backup is disabled because precise location history is sensitive. Activity deletion cascades observations, derived rows, export markers and sensor samples. Route deletion cascades route points. Health Connect export happens only through explicit user action and is recorded locally. GPX/TCX files are created only when requested in app-specific storage and are shareable only through user-initiated FileProvider grants.

## Schema version 10 (FEAT-005)

`sync_outbox(seq, activity_id, change_json, attempts, next_attempt_at, last_error, state PENDING|FAILED, created_at, scope)` holds unacknowledged changes. Since v14 `scope` (hash of server address and email) separates accounts and servers, and `sync_versions(scope, activity_id, version)` and `sync_state(scope, key, value)` are keyed by it. It has no foreign key to `activities` so delete tombstones survive. `sync_versions(activity_id, version)` records the last known server or queued version used as `baseVersion` of the next change. `sync_state(key, value)` holds the change feed cursor. Completed outbox rows are deleted. `SchemaMigrationTest` checks a v9 database upgrades with its data intact and that fresh and migrated schemas stay identical.

### Schema v11 (training)

`training_docs(kind workout|plan, id, name, data JSON, version, updated_at, deleted, dirty)` stores workouts and plans in the shape the backend keeps in `user_documents`. `version` is the last server version seen (0 means never synced). `dirty=1` marks changes the server has not accepted. Deleting a document the server knows about sets `deleted=1` (a tombstone); deleting one it never saw removes the row. A plan holds its dated entries inside `data`, so a plan and its schedule change atomically. `athlete_profile` is a single row (`id=1`) with optional max and resting heart rate, FTP, threshold pace, sex and birth year. Adherence is derived from activities at read time and is not stored.

## Schema version 12 (sport taxonomy, RPE, laps)

`activities` gains `session_rpe` (1 to 10, checked by the database) and `manual` (0 or 1). `activity_laps(activity_id, idx, active_ms, distance_m)` cascades with its activity. `recording_laps(session_id, idx, active_ms, distance_m)` holds laps while a recording is in progress and cascades with `recording_sessions`; finalization copies them into `activity_laps` in the same transaction. Sport names are stored as before, with seven new values (`docs/algorithms/sport-taxonomy.md`).

## Schema version 13 (document sync state)

`goals` and `athlete_profile` gain `version` (last server version seen, 0 = never) and `dirty`, with the same meaning as in `training_docs`. Existing rows start dirty, so the first sync uploads them. The document change feed cursor is `sync_state` key `doc_cursor`. A plan document may carry `skipped` on entries and a `recoveryWeeks` list (`docs/algorithms/plan-calendar.md`). See ADR 0014 for the feed and the conflict rule.

### Sync bookkeeping reset

Schema v14 scopes the sync bookkeeping (ADR 0015, `docs/architecture/synchronization-semantics.md`). `sync_outbox.scope`, `sync_versions(scope, activity_id)` and `sync_state(scope, key)` hold one independent set per account and server; `SyncSettings.accountKey` names the current scope (SHA-256 of server address and email). `sync_membership(scope, activity_id, origin, at)` records which account holds or may receive an activity; an activity without a row is local-only and is never queued. `sync_consent_log` records each consent to upload local data (scope, time, counts, categories). Rows written before v14 get scope `''` and `LEGACY` membership if the activity exists; `SyncCoordinator` never assigns them to an account (review 2026-12-08, issue 1): the settings do not say which account created them, so giving them to whoever signs in next would move one account's queue and versions to another. An upgraded install whose session is still the one that built them keeps syncing under scope `''`. After any sign in the rows stay under `''`, unused, and their `LEGACY` memberships keep those activities out of the new account's consent offer. Cost: the old session's unsent changes are not carried over, and they are not uploaded to any account unless the user deletes and re-records them. `AccountIsolationTest` covers an upgraded install signing in as a different account. Switching accounts no longer deletes anything: it changes the current scope, and makes existing workouts, plans, the goal and the profile not dirty with version 0 so they are not uploaded without consent. `SchemaMigrationTest` upgrades a real v13 database (queued and failed entries, versions, cursors) and checks nothing is lost.

## Backend PostgreSQL schema

Backend migrations are Flyway files in `backend/src/main/resources/db/migration` (V1 baseline, V2 document change feed, V3 partial index `sessions_previous_refresh_idx` on `sessions(previous_refresh_hash)` for refresh reuse detection). The V3 index comes from a query plan review (`evidence/backend-db/explain.md`, Q10 went from a sequential scan of 30000 sessions to an index scan). The Android SQLite schema stays at v14; this does not change it.

## Schema versions 15 and 16

Workouts and plans now use `(owner,kind,id)`, goals use `(owner,id)` and profile uses `owner` as its key. The empty owner is device-only. New account documents use the current account and server scope. Existing documents from v14 go to a separate legacy namespace since historical sign-in could reset a document’s server metadata without proving ownership. The migration resets document cursors so returning accounts can pull their own server documents. An explicit signed-out recovery can move live legacy data into device-only storage while retaining conflicting rows for review. It discards ambiguous activity queues rather than replaying them.

Version 16 adds `document_retries(owner,kind,id,fingerprint,attempts,due_at,reason,failed)`. The fingerprint identifies the pending document payload and base version. Account erasure and scoped removal clear retry state. This table has no document payload.
