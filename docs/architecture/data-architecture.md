# Data architecture

## Storage ownership

All primary user data is stored locally in the app-private SQLite database `recovered-fitness.db`. `RecoveredFitnessDatabase` is the single schema owner. Foreign-key enforcement is enabled in `onConfigure`; nested writes use explicit transactions. Business rules remain outside SQLite so they can be tested on the JVM.

## Schema version 8

### Completed activity tables

`activities`
- `id` primary key. Recording-origin activities use the stable recording session ID; imported activities use a deterministic SHA-256 content-derived ID.
- `type`, `started_at`, `ended_at`.
- calculated metrics: `elapsed_ms`, `moving_ms`, `distance_m`, elevation gain/loss, average/maximum speed.
- editable metadata: `name`, `notes`, `edited_at`.

`activity_points`
- primary key `(activity_id, sequence)` and foreign key to `activities` with cascade.
- ordered original observations: timestamp, latitude, longitude, optional altitude, horizontal accuracy, sensor speed.
- Editing metadata does not alter this observation table.

`integration_exports`
- primary key `(activity_id, target)`.
- records user-controlled export completion, currently Health Connect, to prevent repeated local exports.

### Active recording recovery tables

`recording_sessions`
- one row per active/interrupted recording session.
- state, sport, wall-clock start/end, accumulated pause duration, wall/monotonic pause-start timestamps, pause-boundary sample indices, update time.
- monotonic pause timing protects duration arithmetic from wall-clock changes; wall time remains the user-visible timestamp.

`recording_samples`
- primary key `(session_id, sequence)` and foreign key to `recording_sessions` with cascade.
- one insert per accepted location sample.
- This replaces the former whole-session JSON checkpoint and avoids write amplification.

The legacy `recording_checkpoint` table may remain in upgraded databases for evidence/migration safety, but new runtime code does not use it.

### Sensor, goals and routes

`sensor_samples`
- timestamped sensor measurements, currently heart rate in bpm, optional recording-session association and RR metadata.

`goals`
- user-configured goal rows; currently the weekly distance goal.

`routes` and `route_points`
- reusable route geometry saved from completed activities.
- route geometry intentionally has no timestamps, social data or backend dependency.

## Transactions and idempotency

- Finished activity summary and all activity points are written in one transaction.
- Activity insertion uses conflict-ignore semantics with stable IDs so retrying finalization does not duplicate a completed activity.
- Recording sample append and session-state upsert occur in one transaction; the parent session is upserted before the child sample to preserve foreign-key integrity.
- Session metadata updates use insert-ignore followed by update rather than SQLite `REPLACE`, because `REPLACE` would delete the parent row and cascade-delete samples.
- Route insertion is transactional.

## Migration policy

Schema migrations are explicit, additive where possible, and fail-closed when a defect is found. The current helper migrates legacy v1 checkpoint databases through v8. A Robolectric fixture creates a real v1 schema and verifies migration reaches the current tables. New migrations require fixture tests and must not silently drop completed activities or original observations.

## Privacy and deletion

Cloud/device backup is disabled because precise location history is sensitive. Activity deletion cascades observations. Route deletion cascades route points. Health Connect export happens only through explicit user action and is recorded locally. GPX/TCX files are created only when requested in app-specific storage and are shareable only through user-initiated FileProvider grants.
