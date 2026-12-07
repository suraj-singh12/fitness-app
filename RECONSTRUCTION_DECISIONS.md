# Engineering decisions

| Decision | Rationale | Consequence/status |
|---|---|---|
| Independent identity `com.recoveredfitness.app` | Avoid impersonation and package/signature collision | intentional incompatibility with reference accounts/deep links |
| Kotlin multi-module architecture | Maintainable native Android plus pure JVM verification | implemented |
| Programmatic Views rather than immediate Compose migration | Prioritize correctness mechanisms and avoid broad UI rewrite during schema stabilization | functional UI; production design remains partial |
| SQLiteOpenHelper rather than immediate Room migration | Explicit transactions/migrations during rapid schema evolution | schema v8 implemented; Room remains future candidate |
| Incremental recording rows | Eliminate whole-session JSON write amplification | implemented/tested/benchmarked |
| Dual wall/monotonic time | Wall time for user timestamps, monotonic elapsed realtime for pause arithmetic | implemented/tested |
| Sport-specific calculation policies | One threshold is inappropriate for walk/run/ride | implemented; field calibration pending |
| Platform `LocationManager` | No proprietary SDK/credential dependency | accuracy differs from fused commercial implementations; runtime validation pending |
| MapLibre Native (ADR 0013) | Maintained open renderer without proprietary map SDK credentials | implemented; online tiles disabled by default for privacy; offline packaging pending |
| GPX/TCX first, FIT deferred | XML formats implementable now; FIT requires licensing/specification review | FIT externally blocked pending owner ADR |
| Official BLE/Health Connect APIs | Standards-based integration without proprietary backend access | implemented; hardware/provider acceptance pending |
| Owner-controlled reference sync only | Offline-first privacy and no proprietary backend contact | local contract service/tests implemented; production sync externally blocked |
| Disable backup and cleartext | Precise location/health data are sensitive | static hardening implemented |
| No analytics/social/community fakes | Backend-dependent features must not be misrepresented | social/clubs/challenges outside current scope |
