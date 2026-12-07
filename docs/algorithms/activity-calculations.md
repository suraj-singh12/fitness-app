# Activity calculation algorithms

## Inputs and validation

`ActivityCalculator` consumes ordered `GeoPoint` observations containing epoch timestamp, latitude, longitude and optional altitude, horizontal accuracy and sensor speed. Domain construction rejects non-finite values, impossible coordinates, negative accuracy/speed and negative timestamps. Calculation additionally rejects duplicate or non-increasing timestamps, accuracy worse than the sport policy limit, and movement implying implausible speed since the last accepted sample.

## Sport policy

Policies are independent engineering parameters, not proprietary reproductions:

| Sport | Maximum plausible speed | Moving threshold |
|---|---:|---:|
| Walk/hike | 12 m/s | 0.35 m/s |
| Run | 15 m/s | 0.50 m/s |
| Ride | 45 m/s | 1.00 m/s |
| Other | 35 m/s | 0.50 m/s |

One global threshold is deliberately not used for all sports. These values are conservative implementation choices and require field calibration before production acceptance.

## Geographic distance

Distance uses the haversine spherical-earth approximation with radius 6,371,000 m. Longitude differences are normalized across the antimeridian using `((b-a)+540)%360-180`. This avoids artificial large jumps at ±180°. Spherical error is small for consumer activity distances but is not ellipsoidal geodesy.

## Incremental evaluation

`ActivityAccumulator` implements all rules below one point at a time. `ActivityCalculator.calculate` feeds it a whole list, and the recording state machine feeds it each accepted sample, so live and final numbers come from the same code. Adding a point costs O(1) apart from emitting completed splits. A test compares the live result with the batch result on a 3,000 point noisy track with pauses.

## Time during recording

Elapsed, active and paused recording time come from monotonic segments and typed pause intervals, not from sample timestamps (ADR 0006). The metrics below are calculated from sample timestamps.

## Duration, speed and pace

- Elapsed duration: last accepted timestamp minus first accepted timestamp.
- Pause duration: supplied pause-boundary indices remove elapsed time across explicit pause/resume breaks.
- Active duration: elapsed minus pause duration, clamped at zero.
- Moving duration: non-pause segment time whose segment speed meets the sport moving threshold.
- Average speed: distance divided by elapsed time when positive.
- Average moving speed: distance divided by moving time when positive.
- Pace: inverse moving speed in seconds per kilometre; unavailable when speed is zero.
- Maximum speed: maximum finite accepted segment speed.

Segment speed is not sensor speed. Sensor speed is preserved as an observation but calculations remain explainable from position/time.

## Elevation

Gain/loss uses a 2 m noise band. The reference altitude restarts at a pause boundary, so an altitude change while paused or across an interruption is not counted. Altitude movement smaller than the band does not update the reference altitude. This suppresses small GPS/barometric oscillations but can undercount rolling terrain. Missing altitude contributes neither gain nor loss.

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

Each finalized activity stores `activity-calc/2`, the policy parameters and a SHA-256 of the input points and break indices (`ActivityProvenance`). Bump the method version when a rule changes results.

## Verification

JVM tests include golden fixtures on a meridian track where the expected distance is analytic (`n` steps of `R * pi / 180 * delta` degrees), regression tests for pause behavior, and state machine tests with a synthetic clock. They also cover straight-line movement, stationary exclusion, monotonic rejection, sport thresholds, pause-aware distance/time, interpolated and partial splits, elevation noise, invalid input and wall-clock/monotonic pause behavior. The deterministic benchmark processes 100,000 synthetic points; current evidence is recorded in `benchmarks/results/`.
