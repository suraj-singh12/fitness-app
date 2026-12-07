# System architecture

## Product boundary

This is an independent offline-first fitness and activity tracking application, application ID `com.recoveredfitness.app`. It is not a clone, modification, impersonation or redistribution of the reference package. Reference forensic evidence is used only for lawful architectural understanding and remains outside the production source tree.

## Technology decisions

| Area | Decision | Rationale | Status |
|---|---|---|---|
| Language | Kotlin | Native Android support, concise domain modeling, coroutine interop | implemented |
| Build | Gradle multi-module with committed wrapper | Reproducible fresh-checkout builds and independently testable modules | implemented |
| UI | Programmatic Android Views | Kept dependency footprint small while mechanisms stabilized; now has functional navigation and adaptive colors | implemented interim, production visual acceptance pending |
| Compose | Deferred, not rejected | A future larger UI can migrate screen-by-screen after state contracts stabilize | documented decision |
| Persistence | SQLiteOpenHelper | Explicit transaction/migration control while schema evolves rapidly | implemented through schema v8 |
| Room | Deferred, not rejected | Useful when schema stabilizes; no unnecessary framework migration | documented decision |
| Recording | Foreground service plus pure state machine | Platform lifecycle isolation and deterministic unit tests | implemented |
| State propagation | `RecordingStateCenter` StateFlow | Service is authoritative; UI observes rather than owning conflicting recording state | implemented |
| Mapping | MapLibre Native renderer (ADR 0013) plus canvas geometry fallback | Maintained open-source rendering without proprietary SDK credentials | implemented; tile policy/offline packaging pending |
| Sensors | Android BLE transport plus pure parser | Official Bluetooth SIG format parsing is independently testable; hardware is replaceable | implemented; hardware acceptance pending |
| Health | AndroidX Health Connect official client | User-controlled export with provenance and permissions | implemented; device acceptance pending |
| Sync | Owner-controlled local reference service | Offline-first, no proprietary backend contact, no production endpoint embedded | reference implementation and tests |
| Backend protocol | JSON over HTTPS required for deployment | Local test server uses loopback HTTP only for contract tests | production deployment pending owner review |
| DI | Constructor/lazy ownership, no framework | Avoids premature abstraction at current scale | intentional |

## Module boundaries

- `core-domain`: immutable domain models, validation and shared types.
- `core-recording`: state machine, calculation policies, ingestion quality gate, analytics.
- `core-export`: GPX/TCX codecs, validation, import reconstruction and duplicate IDs.
- `core-sensors`: Bluetooth SIG heart-rate parser and measured heart-rate analytics.
- `core-sync`: upload queue, retry/backoff, owner-controlled JSON client.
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
- Reference synchronization uploads only when the user manually authenticates and requests upload. Production sync remains disabled by default.

## Security/privacy architecture

No analytics SDK, advertising identifier, account requirement, proprietary credential, or production backend endpoint exists. Location and health data are stored locally. Backup and cleartext traffic are disabled. Runtime permissions are scoped to location, notifications, BLE scan/connect and explicit Health Connect writes. See `docs/security/privacy-and-release.md`.

## Known architectural limitations

- UI remains a functional engineering implementation, not a completed production visual design system.
- MapLibre online tile behavior depends on network/provider policy; no curated offline map package is bundled.
- BLE collection is application-process scoped rather than a dedicated sensor foreground service.
- Health Connect acceptance requires physical hardware/provider installation.
- Reference server is contract-test infrastructure and lacks production hardening, persistence, rate limiting and operational controls.
