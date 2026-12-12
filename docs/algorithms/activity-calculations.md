# Activity calculation algorithms

## Measurement contract

New GPS recordings use `activity-calc/3`. The Android adapter takes a copy of each fix and the single recording worker makes the state transitions. The worker checks coordinate ranges, chronological order, location quality and sport-specific plausibility before a point reaches production checkpoint storage. No rejected coordinates or sensor diagnostics are added to the database. The input hash covers accepted source observations and manual or recovery boundary indices. The existing timing envelope pins the method for an unfinished recording. A checkpoint without the version completes with v2. Historical summaries stay as originally saved.

Android documents elapsed realtime as boot-local and monotonic, including during deep sleep. Provider speed can use additional evidence such as satellite Doppler. The speed and vertical accuracy accessors report estimated 68th-percentile uncertainty when present. The inclusion thresholds below are local engineering choices. [Android 16 Location API source](https://github.com/aosp-mirror/platform_frameworks_base/blob/android-16.0.0_r1/core/java/android/location/Location.java)

### Position, distance and speed

| Input or decision | Rule |
|---|---|
| Freshness | Reject fixes older than 10 s or more than 2 s in the future. Android elapsed-realtime timestamps, when supplied, must advance within the boot. Validate the epoch time for storage and exchange. |
| Horizontal quality | Reject accuracy over 50 m. Mark accuracy over 20 m or missing as degraded at ingestion. Geodesic distance uses haversine on a 6,371,000 m sphere, including antimeridian handling. |
| Motion plausibility | Sport ceilings in m/s are 12 for walk/hike, 15 for run, 45 for ride and 35 otherwise. Moving thresholds are respectively 0.35, 0.5, 1.0 and 0.5. |
| Position-only motion | Keep an anchor until displacement resolves against the larger endpoint uncertainty (capped at 20 m). Once motion resolves, a positive directional dot product and sport-appropriate speed allow subsequent small steps. This limits delay on slow straight movement without averaging away a supported corner. |
| Provider velocity | Accept finite nonnegative speed. When reported, Android speed uncertainty must be within the greater of 0.6 m/s or 25% of the speed. The trajectory also checks disagreement against the endpoint displacement and time interval. With two plausible moving velocity observations, use their trapezoidal distance estimate only for a disagreement greater than 0.5 m/s and within positional uncertainty. |
| Signal loss | A gap longer than five recent sampling intervals and longer than 10 s with horizontal accuracy (60 s without it) resets position and altitude anchors. A prior observed interval is required to infer an outage. Missing time stays in elapsed and active recording time. No distance or moving time is inferred over the gap. |
| Live display | The estimate uses a time-weighted exponential response with a 1.8 s time constant. This smooths speed separately from accumulated distance. The recorder and workout guidance prefer a recent sport-compatible running footpod or cycling wheel speed within the sport limit (5 s expiry). Otherwise they use the fresh track estimate (10 s expiry). Unresolved pace is unavailable. Wheel speed depends on wheel calibration. |
| Explicit pause | Preserve the pending break until a valid point is accepted. Auto-pause uses its own transient motion evidence and existing sport hysteresis, including while auto-paused. A manual pause still requires explicit Resume. A missing observation cannot advance an auto-pause timer. |
| Height | Android altitude with reported vertical uncertainty greater than 10 m is withheld. The climb accumulator uses a 2 m deadband. Rapid altitude changes above 1 m/s at intervals below 8 s receive a 2.5 s low-pass response. Slower coherent climbs use measured height directly. Missing altitude and breaks reset the reference in v3. |
| Time and rates | Monotonic segments and typed pauses supply elapsed and active recording durations at save. Moving duration uses the resolved track and is bounded by active time. Moving averages exclude nonmoving time. The track maximum is an accepted interval estimate. No calorie or physiological estimate is generated from location alone. |
| Consumers | Live distance, workout progression, laps and saved splits share the accumulator. Saved speed charts and analytics use the validated interval velocity without live display smoothing. Grade-adjusted pace uses accepted travel and filtered heights. Best efforts select the saved method. Cartography breaks the line at discontinuities. Exchange uses stored summaries and split/lap records, with v3 cumulative distance for positioned stream records and separate GPX/TCX track sections at detected breaks. |

The anchor approach preserves the measured coordinate at a resolved turn. A fixed-window coordinate average would round the corner. A covariance-based trajectory filter would require a calibrated uncertainty and motion model for each device and sport. The public traces available here do not provide that calibration.

The algorithm does not estimate missing geometry or use a barometer. Without horizontal accuracy, small displacements carry less protection from drift. Sensor and GPS speeds can disagree, and the movement start time within an unresolved anchor interval is uncertain. When a fix drifts beyond the accuracy radius after a dwell, both the latest velocity and longer-term displacement are checked. If the latest step is below the sport threshold and net velocity is below half that threshold, the anchor resets without crediting travel. This conservative reset keeps a slow bias from accumulating as a series of walks. A restart uses the onset of consecutive moving observations when the stationary period would otherwise dilute its velocity. Sub-threshold travel cannot gain moving time by shortening the interval. Provider speed uncertainty and vertical uncertainty gate acquisition and are not retained as extra location history. Reproducibility begins at the persisted input. See the [quantitative verification](../verification/measurement-quality.md).

After a process stop, Today and Record check for an unfinished local session using only its ID. Reopening attaches the service to that session. The recovery action cannot create a replacement activity or resume a manual pause.

## Pause boundaries

Resume (and recovery after an interruption) records the next source sample index as a pause boundary. A segment crossing that boundary contributes no distance and its elapsed duration is counted as paused time. This prevents a stationary pause from creating artificial distance if coordinates drift while paused.

- The first accepted sample after a boundary is not speed-checked against the last sample before the pause, because the position may legitimately have changed while paused.
- If the sample at the boundary is rejected (for example for accuracy), the boundary stays pending and applies to the next accepted sample.
- A split that spans a pause keeps the moving time before the pause and adds the time after it. Paused time is excluded from split duration.

## Splits

Default split distance is 1 km. Boundary crossing is linearly interpolated within a segment, so split distances do not depend on sample boundaries. Multiple complete splits can occur inside one long sparse segment. The final incomplete split is marked `complete=false` and reports its partial distance and duration. Interpolation assumes constant speed within a segment; this is explainable but approximate.

## Location ingestion quality

`LocationQualityGate` rejects stale fixes older than 10 s, timestamps more than 2 s in the future, and accuracy worse than 50 m. Missing accuracy or moderate accuracy is treated as degraded rather than automatically discarded. The recording calculator applies final filtering independently, so ingestion and calculation decisions remain inspectable.

## Numerical and edge behavior

The implementation handles empty/single-point input, duplicated timestamps, out-of-order input, invalid coordinates, NaN/infinity domain rejection, missing altitude/accuracy/speed, stationary noise, antimeridian traversal, repeated coordinates, extreme sport speeds, pause boundaries and partial final splits. Floating-point speed/pace guards avoid division by zero and non-finite output.

## Provenance

Each new recording stores `activity-calc/3`, the policy parameters and a SHA-256 of the input points and break indices (`ActivityProvenance`). Bump the method version when a rule changes results.

## Verification

JVM tests include golden fixtures on a meridian track where the expected distance is analytic (`n` steps of `R * pi / 180 * delta` degrees), regression tests for pause behavior, and state machine tests with a synthetic clock. They also cover straight-line movement, stationary exclusion, monotonic rejection, sport thresholds, pause-aware distance/time, interpolated and partial splits, elevation noise, invalid input and wall-clock/monotonic pause behavior. The deterministic benchmark processes 100,000 synthetic points; current evidence is recorded in `benchmarks/results/`.
