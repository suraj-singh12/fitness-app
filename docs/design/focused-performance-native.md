# Focused Performance native implementation

The [owner-approved R5 design](https://github.com/suraj-singh12/fitness-app/tree/2462b970f01775b22c1ef07163cd5c883a9f9071/design/focused-performance) guides the Android presentation. The implementation branch starts at PR #17 revision `8a3d4ee30629f19059275863f53ac2b44d0b8374`. Keep the stacked base through implementation review.

## Issue #19

| Workflow | Native surface | Authoritative mechanism |
|---|---|---|
| First launch, recent activity and planned workout | Today and Workout Preview | `TodayViewModel`, local activities, scoped training documents and plan adherence |
| Choose a sport, workout or location recovery | Record | Recordable sport taxonomy, Android precise location capability and service start |
| Record, minimize, switch to map, pause or mark a lap | Record, shell and foreground notification | `RecordingService`, worker, `RecordingStateCenter`, core state machine, track rendering, durable lap rows |
| Recover and continue | Record | Durable workout checkpoint, persisted cue claims, typed pause and fresh automatic-pause observations |
| Finalize, retry or discard | Record and saved activity | Authoritative finalizer and one write transaction per session. Insufficient points leave the session intact until the user discards or records more |
| Search, filter and add an activity | Activities, Manual Entry and Import | Local store, sport and text filters, manual activity validation and import inspection |
| Open, analyze, revise or share an activity | Activity Detail | Stored route and metrics, aligned chart cursor, effort rating, metadata-only edits, export policies, routes and Health Connect |

## Acceptance

The owner reviews the integrated candidate through [#21](https://github.com/suraj-singh12/fitness-app/issues/21). Physical GPS, sensors, provider behavior, Android accessibility service behavior and field readability require device evidence.

## Issue #20

| Workflow | Native surface | Authoritative mechanism |
|---|---|---|
| Review, build or edit a workout | Training, Workout Preview and Workout Editor | Existing workout, block and step documents. Every step has a duration or distance and an optional heart-rate, pace or power range |
| Schedule and manage plans | Training and Plan Calendar | `TrainingViewModel`, `PlanCalendar`, `PlanEdits`, `PlanAdherence`, plan-scoped rule storage and `RecoveryWeeks` |
| Follow progress and set a distance goal | Training progress and Insights | Device activity and goal stores, existing totals and personal-best calculations |
| Review training load, zones and performance | Insights and Activity Detail | Existing separate Session RPE, Edwards TRIMP and Banister TRIMP, zone and performance models. Coverage failures retain their reason |
| Edit training inputs and preferences | You, Athlete Profile and Recording Preferences | Account-scoped profile and `RecordingPrefs`. Pace fields use minutes and seconds |
| Find sensor, route and Health Connect workflows | You, Devices and Routes | Bluetooth client, geometry-only saved routes and activity-specific Health Connect permissions/export |
| Import, export and back up | You, Files and Backups | Android document picker, import parser, portable export and encrypted backup with owner checks |
| Maintain optional accounts and privacy | You, Account and Sync and Privacy and Maps | Existing token vault, scope lock, consented migration, conflict retention, sign-out and deletion. Export-only location filtering and opt-in map tiles |

The #19 automated checkpoint is [a53bb6b406d94a523c5f5a85cedea16cf042c6fa](https://github.com/suraj-singh12/fitness-app/commit/a53bb6b406d94a523c5f5a85cedea16cf042c6fa). It passed 63 focused tests. Android instrumentation uses disposable installs and emulator location input. The [physical acceptance procedure](../testing/physical-device-acceptance.md) still applies to owner hardware.
