# Feature matrix

This matrix tracks the independent engineering application only. Status categories are explicit: **implemented+automatically verified**, **implemented+runtime verified**, **implemented awaiting hardware/runtime**, **partial**, **externally blocked**, **outside scope**, or **not implemented**.

| Capability | Evidence | Status |
|---|---|---|
| Independent application identity `com.recoveredfitness.app` | Gradle manifest; debug APK builds | implemented+automatically verified |
| Portable multi-module reproducible build | committed wrapper; fresh-copy build evidence | implemented+automatically verified |
| Domain validation | finite/range checks through module tests | implemented+automatically verified |
| Recording state machine | JVM transition and interruption tests | implemented+automatically verified |
| Authoritative service-to-UI state | `RecordingStateCenter`; compile and UI source evidence | implemented awaiting runtime |
| Foreground recording service | service/notification implementation | implemented awaiting runtime |
| GPS/network provider fallback | service implementation | implemented awaiting runtime |
| Location stale/future/accuracy ingestion gate | JVM tests | implemented+automatically verified |
| Permission contextual UX | source implementation; no automated runtime proof | implemented awaiting runtime |
| Monotonic pause duration | JVM wall-clock regression test | implemented+automatically verified |
| Pause-aware geographic boundaries | JVM calculator tests | implemented+automatically verified |
| Incremental recording persistence | Robolectric tests and benchmark | implemented+automatically verified |
| Crash/interruption recovery | Robolectric plus prepared instrumented test | partial; runtime acceptance outstanding |
| Finished activity transactional/idempotent save | Robolectric tests | implemented+automatically verified |
| Database migrations through v8 | v1 fixture Robolectric test | implemented+automatically verified; broader fixtures pending |
| Activity history/detail/delete/edit | persistence tests plus functional UI | implemented+automatically verified at data layer; runtime UX outstanding |
| Distance/speed/pace/moving/active duration | synthetic JVM tests | implemented+automatically verified |
| Sport-specific plausibility/moving policies | JVM tests | implemented+automatically verified |
| Antimeridian-safe distance | implementation/test coverage | implemented+automatically verified |
| Elevation noise filtering | JVM tests | implemented+automatically verified |
| Interpolated complete/partial splits | JVM tests | implemented+automatically verified |
| Functional navigation shell | source and build evidence | implemented awaiting runtime; production visual acceptance partial |
| Adaptive light/dark colors | implementation evidence | partial; accessibility audit pending |
| osmdroid map tile rendering | dependency/integration compile evidence | implemented awaiting runtime |
| Offline track geometry fallback | geometry tests and renderer implementation | implemented+automatically verified |
| Curated offline map package | none | not implemented |
| GPX export/import | round-trip, namespace, XXE and diagnostic tests | implemented+automatically verified |
| TCX export/import | round-trip tests | implemented+automatically verified |
| Rich TCX extension preservation | documented data-loss limitation | partial |
| FIT | precise licensing/specification blocker documented | externally blocked |
| BLE heart-rate parser | byte-level JVM tests | implemented+automatically verified |
| Android BLE scan/connect/GATT transport | compile-tested implementation | implemented awaiting hardware |
| Sensor persistence/session association | schema/application collector implementation | implemented awaiting hardware |
| Heart-rate zones/average/max | JVM test; explicit non-medical reference max | implemented+automatically verified |
| Health Connect exercise/distance/HR export | official client integration and mapping test | implemented awaiting hardware/provider runtime |
| Historical statistics/personal records/trends | JVM analytics tests plus UI integration | implemented+automatically verified |
| Weekly distance goals | Robolectric persistence test and UI | implemented+automatically verified |
| Saved reusable routes | Robolectric persistence test and map UI | implemented+automatically verified at data layer |
| Offline retry queue/backoff | JVM tests | implemented+automatically verified |
| Owner-controlled reference authentication | PBKDF2/token integration test | implemented+automatically verified |
| Reference activity upload/idempotency/conflict | integration tests | implemented+automatically verified |
| Reference export/deletion methods | implementation/compile verification | partial; additional integration coverage pending |
| Production synchronization/accounts | owner deployment/security review absent | externally blocked |
| Social/clubs/challenges/community features | would require backend/community data; not faked | outside current scope |
| Route planning/navigation guidance | only saved route display exists | partial/not implemented |
| Notifications beyond recording controls | none | not implemented |
| Security/privacy hardening | backup/cleartext disabled, scoped permissions, docs | implemented+automatically verified where static |
| Dependency vulnerability/license review | dependency inventory/documentation only | partial |
| Release signing/distribution | guide only; no owner key authorized | externally blocked |
| Runtime emulator/device acceptance | bounded emulator attempt failed environmentally; no runtime evidence exists | implemented awaiting runtime |
| Long-duration battery/field accuracy | no hardware measurement | implemented awaiting hardware / not accepted |
