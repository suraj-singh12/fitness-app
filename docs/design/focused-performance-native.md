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
