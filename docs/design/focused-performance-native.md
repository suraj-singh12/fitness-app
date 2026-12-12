# Focused Performance native implementation

This is the historical baseline for revision `34df3d9`. The [current candidate](../verification/athlete-acceptance.md) implements the expanded owner mandate.

The [owner-approved R5 design](https://github.com/suraj-singh12/fitness-app/tree/2462b970f01775b22c1ef07163cd5c883a9f9071/design/focused-performance) guided this earlier Android presentation. The implementation branch starts at PR #17 revision `8a3d4ee30629f19059275863f53ac2b44d0b8374`. Keep the stacked base through implementation review.

## Issue #19

| Workflow | Native surface | Authoritative mechanism | Automated or emulator evidence |
|---|---|---|---|
| First launch, recent activity and planned workout | Today and Workout Preview | `TodayViewModel`, local activities, scoped training documents and plan adherence | Android tabs and workout handoff. `ShellComposeTest` |
| Choose a sport, workout or location recovery | Record | Recordable sport taxonomy, Android precise location capability and service start | Android Start at all three widths. Permission handling uses the platform |
| Record, minimize, switch to map, pause or mark a lap | Record, shell and foreground notification | `RecordingService`, worker, `RecordingStateCenter`, core state machine, track rendering, durable lap rows | Android recording, map, lap, pause and resume. Worker tests |
| Recover and continue | Record | Durable workout checkpoint, persisted cue claims, typed pause and fresh automatic-pause observations | `WorkoutRecoveryTest`, `RecordingServiceRestartTest` and `RecordingLifecycleTest` |
| Finalize, retry or discard | Record and saved activity | Authoritative finalizer and one write transaction per session. Insufficient points leave the session intact until the user discards or records more | Android save, durable lap and persisted times. `RecordingPersistenceFaultTest` |
| Search, filter and add an activity | Activities, Manual Entry and Import | Local store, sport and text filters, manual activity validation and import inspection | `ShellComposeTest` and `ImportViewModelTest` |
| Open, analyze, revise or share an activity | Activity Detail | Stored route and metrics, aligned chart cursor, effort rating, metadata-only edits, export policies, routes and Health Connect | Android route and detail. Local chart, metadata, privacy and export tests |

## Acceptance

The owner reviews the integrated candidate through [#21](https://github.com/suraj-singh12/fitness-app/issues/21). Physical GPS, sensors, provider behavior, Android accessibility service behavior and field readability require device evidence.

## Issue #20

| Workflow | Native surface | Authoritative mechanism | Automated or emulator evidence |
|---|---|---|---|
| Review, build or edit a workout | Training, Workout Preview and Workout Editor | Existing workout, block and step documents. Every step has a duration or distance and an optional heart-rate, pace or power range | Android editor, schedule and explicit handoff. Duration and pace parsing tests |
| Schedule and manage plans | Training and Plan Calendar | `TrainingViewModel`, `PlanCalendar`, `PlanEdits`, `PlanAdherence`, plan-scoped rule storage and `RecoveryWeeks` | Android calendar. `PlanCalendarComposeTest` and `PlanEditingViewModelTest` |
| Follow progress and set a distance goal | Training progress and Insights | Device activity and goal stores, existing totals and personal-best calculations | Android progress view and tested goal validation |
| Review training load, zones and performance | Insights and Activity Detail | Existing separate Session RPE, Edwards TRIMP and Banister TRIMP, zone and performance models. Coverage failures retain their reason | Android Insights entry. `InsightsComposeTest`, core analytics and coverage tests |
| Edit training inputs and preferences | You, Athlete Profile and Recording Preferences | Account-scoped profile and `RecordingPrefs`. Pace fields use minutes and seconds | Android profile entry. Local profile save, validation and recording preferences tests |
| Find sensor, route and Health Connect workflows | You, Devices and Routes | Bluetooth client, geometry-only saved routes and activity-specific Health Connect permissions/export | Android Tools entry. Native hardware paths remain in #21 |
| Import, export and back up | You, Files and Backups | Android document picker, import parser, portable export and encrypted backup with owner checks | Android file and backup entry. `ImportViewModelTest`, `AppBackupTest` and host-wiring tests |
| Maintain optional accounts and privacy | You, Account and Sync and Privacy and Maps | Existing token vault, scope lock, consented migration, conflict retention, sign-out and deletion. Export-only location filtering and opt-in map tiles | Android account and privacy entry. `SyncTests` and `DocumentSyncTest` |

The #19 automated checkpoint is [a53bb6b406d94a523c5f5a85cedea16cf042c6fa](https://github.com/suraj-singh12/fitness-app/commit/a53bb6b406d94a523c5f5a85cedea16cf042c6fa). It passed 63 focused tests. Android instrumentation uses disposable installs and emulator location input. The [physical acceptance procedure](../testing/physical-device-acceptance.md) still applies to owner hardware.

## Candidate and verification

| Item | Result |
|---|---|
| Source | `34df3d9d2dad18549fadf957109c74f5d4609678` |
| Integration | [Draft PR #22](https://github.com/suraj-singh12/fitness-app/pull/22), stacked on PR #17 |
| Phase #19 | [Checkpoint](https://github.com/suraj-singh12/fitness-app/commit/a53bb6b406d94a523c5f5a85cedea16cf042c6fa). 63 focused JVM and Robolectric tests passed |
| Phase #20 | [Checkpoint](https://github.com/suraj-singh12/fitness-app/commit/bbe78d21e8634ae81d09edb87777bb80d7d8d945) |
| Integrated JVM and Robolectric | 530 passed, one optional third-party file fixture skipped. App 256, core domain 20, recording 52, analytics 48, sync 61, sensors 23, export 60, maps 10 |
| Build | Debug phone, emulator and Android instrumentation packages assembled. Schema v17 retained |
| Android runner | Six tests passed on API 36. [Candidate workflow](https://github.com/suraj-singh12/fitness-app/actions/runs/48545237922) |
| Review files | [Offline review and walkthrough](../../evidence/focused-performance-native/README.md) |

The recording service remains authoritative. The saved detail uses its persisted recording durations when available and the existing sample-derived pace, moving time and splits. The offline route preview uses stored geometry and supports chart cursor selection. The interactive map remains accessible for map gestures or optional tiles.

The visual review included the five destinations at 390 dp, 360 dp in dark appearance, and 320 dp at 200% text. The refinement addressed the offline route display, status-bar contrast, enlarged recorder labels, and consistent next-workout presentation. The checked normal-text color pairs ranged from 6.24:1 to 11.92:1.

The instrumented recorder used supplied emulator fixes. SQLite recovery, session isolation, file and sync paths have local automated coverage. Hardware GPS accuracy, physical background and process recovery, BLE devices, Health Connect provider behavior, TalkBack, field readability, live account/device transfer and a release-signed build remain separate owner acceptance work in #21.
