# ADR 0006: Time semantics and recording segments

## Status

Accepted

## Context

The baseline derived elapsed time from wall-clock timestamps and kept a single accumulated pause counter. A clock change distorted durations. After a process restart or reboot the stored monotonic pause start was compared with a different boot's monotonic clock. Pauses, interruptions and splits could not be inspected afterwards.

## Decision

1. Durations are measured on the monotonic clock (`SystemClock.elapsedRealtime`) inside one boot. Wall-clock time is kept as an anchor for display and for the start and end of each interval. Every recording event carries both.
2. A recording is a list of segments (periods when it advanced) and typed pause intervals. Pause types are `MANUAL` (user), `AUTO` (reserved for automatic stationary pause, modelled but not produced by the service yet) and `SYSTEM` (process or device interruption). A closed segment or interval stores its duration at the moment it closes, so later clock changes cannot alter it.
3. Elapsed time is active time plus paused time. Moving time stays a calculation over sample timestamps.
4. The snapshot stores the boot id (`Settings.Global.BOOT_COUNT`) and the last anchor (wall and monotonic time of the last event or location sample).
5. On recovery, `Restore(now)` compares boot ids.
   - Same boot: the monotonic clock is valid. The time from the last anchor to now is a `SYSTEM` pause and a `PROCESS_RESTART` discontinuity is recorded.
   - Different or unknown boot: monotonic values are not compared. The gap is the wall-clock difference, clamped at zero, and a `REBOOT` discontinuity is recorded. An open manual pause is rebased so it keeps counting on the new clock.
   - Either way a break is added at the next sample index, so distance is never accumulated across the gap.
6. Original location samples are append-only and immutable. Derived data (splits, metrics, segments, pauses) is stored in separate tables with a provenance record: method version, parameters and a SHA-256 of the exact input and break indices.
7. The activity id equals the recording session id. Finalization is one transaction that writes the activity and its derived rows and removes the in-progress recording, so repeating it is harmless.

## Consequences

- A wall-clock jump during a recording does not change elapsed or pause time. It can still shift the displayed start and end time.
- Gaps measured across a reboot depend on the wall clock and may be inexact. This is recorded in the discontinuity detail rather than hidden.
- The anchor only moves on events and location samples. If a process dies after a long stretch with no fix, the whole stretch is classified as a `SYSTEM` pause. A periodic heartbeat would narrow this and is not implemented.
- Segments, pauses and discontinuities of an in-progress session are stored as JSON in `recording_sessions.timing`; finished activities store them in normalized tables.
- Changing a calculation rule requires bumping `ActivityProvenance.METHOD_VERSION`.
