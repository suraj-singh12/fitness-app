# System architecture

## Product boundary

This is an independent offline-first fitness and activity tracking application, application ID `com.recoveredfitness.app`. It is not a clone, modification, impersonation or redistribution of the reference package. Reference forensic evidence is used only for lawful architectural understanding and remains outside the production source tree.

## Technology decisions

| Area | Decision | Rationale | Status |
|---|---|---|---|
| Language | Kotlin | Native Android support, concise domain modeling, coroutine interop | implemented |
| Build | Gradle multi-module with committed wrapper | Reproducible fresh-checkout builds and independently testable modules | implemented |
| UI | Jetpack Compose (Material 3) five-tab shell, `ui/AppActivity` | Single-activity state-driven UI with testable view models. The View `MainActivity` was removed (FEAT-008) | implemented; device and accessibility acceptance pending |
| Persistence | SQLiteOpenHelper | Explicit transaction/migration control while schema evolves rapidly | implemented through schema v14 |
| Room | Deferred, not rejected | Useful when schema stabilizes; no unnecessary framework migration | documented decision |
| Recording | Foreground service plus pure state machine | Platform lifecycle isolation and deterministic unit tests | implemented |
| State propagation | `RecordingStateCenter` StateFlow | Service is authoritative; UI observes rather than owning conflicting recording state | implemented |
| Mapping | MapLibre Native renderer (ADR 0013) plus canvas geometry fallback | Maintained open-source rendering without proprietary SDK credentials | implemented; tile policy/offline packaging pending |
| Sensors | Android BLE transport plus pure parser | Official Bluetooth SIG format parsing is independently testable; hardware is replaceable | implemented; hardware acceptance pending |
| Health | AndroidX Health Connect official client | User-controlled export with provenance and permissions | implemented; device acceptance pending |
| Sync | Durable outbox, WorkManager worker and `SyncEngine` against the owner-controlled `backend/` (Ktor, PostgreSQL, ADR 0010, ADR 0014) | Offline-first, no proprietary backend contact, no production endpoint embedded, off until the user signs in | implemented and tested against real PostgreSQL; device and deployment acceptance pending |
| Backend protocol | JSON over HTTPS required for deployment | The platform blocks cleartext traffic in the app (`usesCleartextTraffic=false`) | production deployment pending owner review |
| DI | Constructor/lazy ownership, no framework | Avoids premature abstraction at current scale | intentional |

## Module boundaries

- `core-domain`: immutable domain models, validation, training workouts and plans.
- `core-recording`: state machine, calculation policies, ingestion quality gate, analytics.
- `core-export`: GPX, TCX and FIT codecs, validation, import reconstruction, duplicate IDs, full export and encrypted backup.
- `core-sensors`: Bluetooth SIG parsers (heart rate, cycling speed and cadence, cycling power, running) and heart-rate analytics.
- `core-sync`: sync contract DTOs, conflict resolver, engine, retry/backoff, HTTP client.
- `core-analytics`: pure training-intelligence engine (load, best efforts, critical speed, drift).
- `backend`: Ktor and PostgreSQL service implementing the sync API.
- `core-maps`: geographic bounds and simplification independent of renderer.
- `reference-server`: locally runnable owner-controlled contract-test service; not production infrastructure.
- `benchmarks`: deterministic JVM performance harness.
- `app`: Android UI, service, database, BLE transport, maps, Health Connect, permissions and integration glue.

Dependency direction is inward: app depends on pure modules; pure modules do not depend on Android.

## Runtime recording flow

1. UI sends an explicit intent with sport selection.
2. `RecordingService` validates permission/provider availability, starts foreground and owns the state machine.
3. `LocationManager` uses GPS when enabled, otherwise network provider as a degraded fallback.
4. `LocationQualityGate` rejects stale/future/inaccurate fixes before conversion.
5. The state machine accepts samples only while recording and stores them in a persistent collection optimized for long sessions.
6. Every sample and state transition is written incrementally to SQLite.
7. `RecordingStateCenter` publishes the authoritative snapshot to observers.
8. Pause/resume use wall timestamps for display and monotonic elapsed-realtime values for pause duration.
9. Stop finalizes once using the stable session ID, calculates sport-aware metrics, writes summary and observations transactionally, then clears recovery rows.
10. Discard performs a stop transition without saving a completed activity.
11. Process death leaves active rows recoverable; service recreation restores them. Android force-stop restart is not claimed.

## Data and integration flows

- History/detail read SQLite and render MapLibre geometry, metrics, splits and measured heart-rate summaries.
- Metadata editing updates only metadata columns; original observations remain unchanged.
- Routes are copied from activities into independent timeless geometry tables.
- GPX/TCX exports are generated explicitly and shared through FileProvider only by user action.
- Health Connect export writes exercise, distance and available measured heart-rate records only after explicit user consent/action.
- Sync runs only after the user signs in with a server address they provide. It is off by default. Activities, workouts, plans, the goal and the profile are pushed and pulled through the change feed.

## Security/privacy architecture

No analytics SDK, advertising identifier, account requirement, proprietary credential, or production backend endpoint exists. Location and health data are stored locally. Backup and cleartext traffic are disabled. Runtime permissions are scoped to location, notifications, BLE scan/connect and explicit Health Connect writes. See `docs/security/privacy-and-release.md`.

## Known architectural limitations

- The Compose UI has not been seen on a device: no visual, accessibility or performance acceptance.
- MapLibre online tile behavior depends on network/provider policy; no curated offline map package is bundled.
- BLE collection is application-process scoped rather than a dedicated sensor foreground service.
- Health Connect acceptance requires physical hardware/provider installation.
- `reference-server/` is contract-test infrastructure. `backend/` is persistent but has no TLS, no penetration test and an unexecuted Docker path (OI-126).
