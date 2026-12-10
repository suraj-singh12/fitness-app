# Sport taxonomy, manual entry, session RPE and laps

## Taxonomy

`ActivityType` has twelve values. The first five (`RUN`, `RIDE`, `WALK`, `HIKE`, `OTHER`) are the original base sports and keep their stored names. The others are variants:

| Sport | Family | Indoor | Notes |
|---|---|---|---|
| `TRAIL_RUN` | `RUN` | no | recordable |
| `INDOOR_RUN` | `RUN` | yes | treadmill, manual or imported |
| `GRAVEL_RIDE`, `MOUNTAIN_BIKE`, `E_BIKE` | `RIDE` | no | recordable |
| `INDOOR_RIDE` | `RIDE` | yes | trainer, manual or imported |
| `WORKOUT` | `OTHER` | yes | gym or general session |

The family decides everything that has a rule per sport: speed plausibility and the moving threshold (`CalculationPolicy.forActivity`), auto-pause thresholds (`AutoPauseConfig.forActivity`), and the sport written to GPX, TCX and FIT. Adding a sport is one entry in the enum plus its label, and a Health Connect mapping.

Indoor sports have no GPS track, so the recorder does not offer them (`ActivityType.recordableEntries`); they come from manual entry or import. Names this build does not know (written by a newer build) read as `OTHER` through `ActivityType.parse`, so one unknown row cannot fail the activity list. The recording checkpoint store is the exception: it keeps strict parsing, because an unreadable in-progress recording must be reported instead of silently changed.

No stored value changed, so no data migration was needed for the taxonomy itself. The backend accepts the new names (`SyncService.TYPES`). Export formats write the family only, which is recorded as OI-138.

## Manual entry

`ManualActivityBuilder` (core-recording) turns typed values into a finished activity with no track and `manual = true`. Rules: duration 1 minute to 72 hours, the activity must not end more than 5 minutes in the future, distance 0 to 5000 km, climb 0 to 30000 m, effort 1 to 10, and the average speed must not exceed the plausibility limit of the sport family. Distance and climb are optional. Moving, active and elapsed time are all the typed duration. The provenance records `manual-entry/1`, so analytics that need samples can tell the activity has none. The Activities tab opens the entry screen; the form starts one hour in the past so an activity that just ended needs no time edit.

A manual activity syncs with its summary and is rebuilt on another device from that summary when its provenance is `manual-entry/*`. RPE, laps and the manual flag are not in the sync contract (OI-140).

## Session RPE

After a recording is saved, `RecordingController` announces the activity id through `RecordingStateCenter.justSaved` and the Record screen asks "How hard was it?" on a 1 to 10 scale. Skipping stores nothing; a rating is never guessed. The rating can be set, changed or cleared from the detail screen. `activities.session_rpe` has a `CHECK` constraint for 1 to 10, and `RpeScale.sessionLoad` gives the Foster session load (RPE times minutes). Setting the RPE does not change `edited_at`, which belongs to the synced name and notes.

## Laps

A lap marked on the Record screen is written to `recording_laps` at once (keyed by session and index, so a retried mark replaces instead of duplicating). When the recording is finalized, the same transaction copies the rows into `activity_laps` and removes the session, which cascades the temporary rows. Discarding a recording removes them the same way. After a process restart the view model reloads the laps and continues after the last one (`LapRecorder.restore`). Laps are measured on active time, so paused time never counts. The full export carries `sessionRpe`, `manual` and `laps` only when present, so files written for older data are byte-identical.

## Schema v12

`activities.session_rpe`, `activities.manual`, `activity_laps`, `recording_laps`. Covered by a fixture test that builds a real version 11 database with an activity and an in-progress session, upgrades it, and checks data, foreign keys and the new columns, and by the existing test that compares a fresh install with a migration from every historical version.
