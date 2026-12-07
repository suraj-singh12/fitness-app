# Engineering decisions

| Decision | Rationale | Consequence/status |
|---|---|---|
| Independent identity `com.recoveredfitness.app` | Avoid impersonation and package/signature collision | intentional incompatibility with reference accounts/deep links |
| Kotlin multi-module architecture | Maintainable native Android plus pure JVM verification | implemented |
| Compose UI (replaced the programmatic Views in FEAT-006 and FEAT-008) | State-driven screens with testable view models once state contracts stabilized | implemented; device and accessibility acceptance pending |
| SQLiteOpenHelper rather than immediate Room migration | Explicit transactions/migrations during rapid schema evolution | schema v13 implemented; Room remains future candidate |
| Incremental recording rows | Eliminate whole-session JSON write amplification | implemented/tested/benchmarked |
| Dual wall/monotonic time | Wall time for user timestamps, monotonic elapsed realtime for pause arithmetic | implemented/tested |
| Sport-specific calculation policies | One threshold is inappropriate for walk/run/ride | implemented; field calibration pending |
| Platform `LocationManager` | No proprietary SDK/credential dependency | accuracy differs from fused commercial implementations; runtime validation pending |
| MapLibre Native (ADR 0013) | Maintained open renderer without proprietary map SDK credentials | implemented; online tiles disabled by default for privacy; offline packaging pending |
| GPX/TCX first, FIT as an independent subset (ADR 0011) | The Garmin SDK is not used; the FIT codec is written from public format knowledge | implemented against own vectors; owner review of ADR 0011 and real file tests pending |
| Official BLE/Health Connect APIs | Standards-based integration without proprietary backend access | implemented; hardware/provider acceptance pending |
| Owner-controlled sync only: contract-test `reference-server/` and the persistent `backend/` (ADR 0010, 0014) | Offline-first privacy and no proprietary backend contact | backend implemented and tested on PostgreSQL; production deployment awaits owner decision |
| Disable backup and cleartext | Precise location/health data are sensitive | static hardening implemented |
| No analytics/social/community fakes | Backend-dependent features must not be misrepresented | social/clubs/challenges outside current scope |
