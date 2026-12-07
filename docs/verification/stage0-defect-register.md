# Stage 0 defect register

Baseline revision: `98f079f` on branch `product/integration`. Audit method: manual code reading of the files cited below plus the existing 50 JVM tests.

## Provenance of the IDs

The original `DEFECT_REGISTER.md` and the investigation archive (`fitness-product-investigation.zip`) were not available when this register was written, and no reference application package was inspected. The IDs `D-001` to `D-025` below are therefore derived by symptom from the Stage 0 assignment text and numbered in the order the assignment lists them. They may not match the owner's original numbering. Minimum recovery action: the owner must supply the original register, the investigation archive and the reference package so the IDs can be reconciled. No reference evidence is claimed here.

Status values: `open` means the symptom is present in the baseline and is scheduled for FEAT-002. Rows are updated to `fixed` only together with a named passing test, or to `needs hardware` when only a physical device can confirm the behavior. Line numbers refer to the baseline revision.

## Register

| ID | Symptom | Code evidence | Status | Test |
|---|---|---|---|---|
| D-001 | Fresh install does not create `integration_exports`; it exists only after the v5 to v6 upgrade path, so `IntegrationExportStore` fails on new installs | `data/RecoveredFitnessDatabase.kt:20-29` (`onCreate`) versus `:48` (`onUpgrade` v6) | open | none. Needed: fresh-vs-migrated `sqlite_master` comparison |
| D-002 | Fresh-install DDL and migration DDL are written twice and can diverge | `RecoveredFitnessDatabase.kt:20-29` versus `:31-57`; `activities` columns `name/notes/edited_at` are in create DDL and again in `ALTER TABLE` at `:37-39` | open | `DatabaseMigrationTest` covers only a hand-built v1 path |
| D-003 | Deleting an activity leaves sensor samples and export markers; `sensor_samples` and `integration_exports` have no foreign key to an activity or session | `RecoveredFitnessDatabase.kt:45,48,70`; `deleteActivity` at `:167-175` deletes only `activity_points` and `activities` | open | none |
| D-004 | No index supports the activity list query (`ORDER BY started_at DESC`) | `RecoveredFitnessDatabase.kt:133`; only `activity_points_time` and `recording_samples_time` exist (`:24,69`) | open | none |
| D-005 | UI and map are rebuilt on every state update: each location fix re-renders the whole view and creates a new `OsmTrackMapView` | `MainActivity.kt:99` (collector calls `render()`), `:104`, `:167` | open | needs hardware for profiling (see OI-116) |
| D-006 | No recording segments, typed pause intervals, persisted splits or calculation provenance; pauses are a single accumulated counter plus break indices | `core-recording/.../RecordingStateMachine.kt:191-195,232`; no such tables in `RecoveredFitnessDatabase.kt` | open | none |
| D-007 | Elapsed time is derived from wall-clock timestamps, so clock changes distort it | `RecordingStateMachine.kt:199-207` (`elapsedMillisAt`) | open | `RecordingStateMachineTest` uses wall times only |
| D-008 | Reboot or process restart is not handled: a restored pause start captured with `elapsedRealtime` is compared to a post-reboot `elapsedRealtime`, giving wrong or zero pause time, and no discontinuity marker is recorded | `RecordingStateMachine.kt:226-229,238-240`; `data/RecordingCheckpointStore.kt:44-52` | open | none |
| D-009 | Elevation gain/loss accumulates across paused segments using one running reference altitude | `ActivityCalculator.kt:116-128` (ignores `breakBeforeSourceIndices`) | open | none |
| D-010 | Split timing across pauses: a pause resets `splitStartTime` but not the split's accumulated distance, so a split spanning a pause reports only post-pause duration for the full distance | `ActivityCalculator.kt:87-91,100-112` | open | none |
| D-011 | Post-pause quality rejection: speed plausibility compares the first post-pause fix with the last pre-pause fix, and if the point at a break index is rejected the break is never applied | `ActivityCalculator.kt:56-70` versus `:87` | open | none |
| D-012 | Finalizing a recording with fewer than 2 samples returns silently, then the checkpoint is cleared, so the recording is lost with no message; calculator returns an all-zero result for the same input | `recording/RecordingService.kt:129,88`; `ActivityCalculator.kt:51,72` | open | none |
| D-013 | Live metrics are recomputed from all samples on every render (O(n) per fix), and a restored sample list is copied per sample | `MainActivity.kt:171`; `RecordingStateMachine.kt:244` | open | `RecordingPersistenceBenchmarkTest` covers persistence only |
| D-014 | Sticky restart delivers a null intent; the service ignores it, does not re-enter foreground, and does not resume location updates for a restored recording | `RecordingService.kt:38-42,46-54` | needs hardware (process-kill restart); logic part open | none |
| D-015 | Location callbacks while paused still call `appendSample`, which re-writes the last point into `recording_samples` | `RecordingService.kt:108-122` (no state check before `:119`) | open | none |
| D-016 | Checkpoint recovery failures are swallowed: `load()` returns `null` on any exception and legacy migration ignores errors, so corrupt state is indistinguishable from none | `RecordingCheckpointStore.kt:40,66-68`; `RecoveredFitnessDatabase.kt:98-100`; `RecordingService.kt:159-161` (`safely`) | open | none |
| D-017 | Finalization is not one transaction: activity save and checkpoint clear are separate transactions, and only `IllegalArgumentException` is handled | `RecordingService.kt:85-90,124-133`; `RecoveredFitnessDatabase.kt:105-129` | open | `ActivityStoreTest` idempotence only; no fault injection |
| D-018 | Discard needs no confirmation in the UI or in the notification action | `MainActivity.kt:187`; `RecordingService.kt:149` | open | none |
| D-019 | BLE client connects to the first heart-rate device found, without user selection | `sensors/BleHeartRateClient.kt:43-47` | open | needs hardware |
| D-020 | No connect timeout and no bounded retry or reconnect; a disconnect just closes the GATT | `BleHeartRateClient.kt:61-64,127-131` | open | needs hardware; state logic testable in JVM |
| D-021 | Heart-rate samples are stamped with whichever session id is current at write time (null when idle, also while paused), and the last measurement stays in the UI after disconnect | `RecoveredFitnessApplication.kt:25-34`; `BleHeartRateClient.kt:38,138`; `MainActivity.kt:380` | open | none |
| D-022 | Health Connect duplicate prevention is partial: the activity id is used as client record id, but the UI does not block a second export and marks the export in a separate step after the insert | `health/HealthConnectManager.kt:37`; `MainActivity.kt:261-272` | open | needs hardware for provider behavior |
| D-023 | GPX/TCX import reads and parses the whole file on the main thread with no size limit, cancellation or diagnostics | `MainActivity.kt:60,420-433` | open | none |
| D-024 | Selected sport is read from a `Spinner` rebuilt on every render, so it always reports the first entry; the value saved before the permission request is therefore the default, not the user choice, and is lost on activity recreation | `MainActivity.kt:152-166,177,436-440` | open | none |
| D-025 | Route deletion has no confirmation | `MainActivity.kt:366` | open | none |

## Related observations

- Activity deletion in settings loops `deleteActivity` per item without one transaction (`MainActivity.kt:404`).
- `loadActivity` calls `listActivities()` and filters in memory (`RecoveredFitnessDatabase.kt:143`), which loads every summary to fetch one.
- Existing JVM test baseline on this branch: 50 tests (`core-recording` 19, `core-export` 9, `core-maps` 6, `core-sensors` 4, `core-sync` 4, `app` 8 including Robolectric on SDK 34 jars resolved by Gradle).
