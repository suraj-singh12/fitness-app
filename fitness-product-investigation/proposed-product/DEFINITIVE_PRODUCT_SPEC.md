# Definitive independent product specification — proposed

## Product direction

A premium, offline-first personal fitness and activity tracking application focused on trustworthy recording, private long-term training history and transparent training intelligence. It is not a social network and not a reference-application clone.

## Non-goals for initial product

- social feed, clubs, follower graph, public leaderboards or public heatmaps;
- messaging/social challenges;
- advertising or subscription dependency;
- expedition navigation or broad offline geographical map acquisition;
- production cloud dependency for core use;
- proprietary formula imitation or unverified “readiness” claims;
- broad shallow sport coverage before core outdoor tracking is excellent.

## Core user outcomes

1. Start recording quickly and trust that it continues reliably.
2. Understand exactly what is happening: GPS state, elapsed/moving time, distance, pace/speed, sensors and pause state.
3. Preserve every activity locally without account/network.
4. Inspect detailed maps, charts, splits, records and trends.
5. Add heart-rate context and understand training load honestly.
6. Own, export, back up and delete personal data.
7. Use the application for months/years without hidden service dependence.

## Initial sport scope

First-class initial sports: run, trail run, walk, hike, bicycle/e-bike/gravel/MTB grouped as cycling variants. Secondary manual/simple activities can be considered only after core quality: strength, workout, yoga. Swimming requires distinct data model and is not initial scope.

## Functional requirements

### P0 — trustworthy personal tracking

- Account-free first launch; no network requirement.
- Explicit sport selection with sensible default/last sport.
- Foreground recording service with authoritative command/state separation.
- GPS quality gate with visible accuracy/status and rejection diagnostics.
- Manual pause/resume with monotonic time and typed pause intervals.
- Finish → review/edit metadata → save; discard confirmation.
- Incremental crash-resistant persistence and bounded recovery behavior.
- Local activity history, detail, edit, delete and export.
- Correct distance/time/pace/elevation/split calculations.
- osmdroid baseline map rendering, online tiles opt-in and non-network geometry fallback.
- GPX/TCX import/export with validation and duplicate protection.
- Privacy-first backup/export.

### P1 — premium activity intelligence

- Interactive map with synchronized track/chart inspection.
- Time/distance charts for pace/speed/elevation/heart rate.
- Split/lap table and comparison within activity.
- Best efforts/personal records computed locally with quality flags.
- Weekly/monthly/yearly training log and sport/metric filtering.
- Athlete profile: units, resting/max HR, zone configuration, optional mass/age metadata.
- Heart-rate zones/time-in-zone using BLE HR.
- Session RPE and transparent HR load metrics.
- Weekly training load target range using transparent load units, clearly not reference-equivalent.
- Activity comparison against personal baseline/history.

### P2 — advanced training intelligence

- Fitness/fatigue descriptive trend using documented exponentially weighted load.
- Critical speed benchmark with strict maximal-effort and data-quality requirements.
- Race benchmark estimates with uncertainty ranges and assumptions.
- HR drift/aerobic-decoupling descriptive analysis.
- Manual/indoor activity entry.
- Cadence/speed cycling sensors and power meter ingestion.
- Route display/personal route library; no turn-by-turn commitment.
- Privacy redaction before sharing/exporting public copies.

### P3 — explicit future options

- Health Connect physiological read integration (HRV/resting HR/sleep/VO2) with granular consent.
- Contextual recovery indicators rather than a single deterministic score.
- Training plan generation using deterministic safety-first rules.
- Owner-controlled encrypted synchronization/backup.
- Power-duration curve and cycling power analytics after sensor support.
- AI assistance only after privacy, safety and infrastructure decisions.

## Data ownership requirements

- Raw observations immutable after save.
- Derived metrics versioned and reproducible.
- Athlete parameters versioned so historical calculations remain interpretable.
- Delete means delete or clearly documented retention; no hidden orphan health/location streams.
- Export is complete and machine-readable.
- No analytics/advertising SDKs in the initial product.

## Reliability requirements

- Recording continues when UI is destroyed.
- Recovery from process death where Android permits; truthful boundary for force-stop.
- No duplicate points or stale points during pause.
- Correct behavior under clock changes, GPS loss, permission revocation, service restart and low memory.
- Import/export and database operations are transactionally safe.
- Long-session computational complexity bounded/incremental.

## Quality gates before production acceptance

1. Real hardware runtime acceptance matrix on representative devices/Android versions.
2. Recorded field trajectories compared with known routes/accurate references.
3. Process-death/reboot/permission-loss/provider-loss tests.
4. BLE hardware interoperability tests.
5. Long-duration battery/thermal/memory tests.
6. Accessibility audit and UX testing.
7. Security/privacy audit.
8. Migration fixtures for every schema version.
9. Benchmarks proving long-session O(n) or better incremental behavior.