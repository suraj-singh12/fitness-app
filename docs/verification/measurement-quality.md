# GPS measurement qualification

The baseline is Android source `34df3d9d2dad18549fadf957109c74f5d4609678`. Commit `f9ab99c` only added handoff and review evidence. [Pre-tuning targets in issue #2](https://github.com/suraj-singh12/fitness-app/issues/2#issuecomment-7621435785). [Implementation contract](../algorithms/activity-calculations.md).

## Deterministic trace replay

The same analytic paths were run through the baseline accumulator before tuning. The candidate test constructs one-second observations in a local tangent plane at the equator. The stationary trace circles at a 2 m radius within 5 m reported horizontal uncertainty. Altitude oscillates by 2.2 m about a constant height. Both the zero provider-speed variant and position-only variant are tested.

| Trace | Reference | v2 | v3 |
|---|---:|---:|---:|
| Stationary false distance | 0 m | 240 m | 0 m |
| Stationary moving time | 0 s | 120 s | 0 s |
| Stationary false ascent | 0 m | 132 m | 0 m |
| 0.5 m/s walk, 120 s | 60 m | 60 m | 60 m |
| 1.4 m/s walk, 120 s | 168 m | 168 m | 168 m |
| 3 m/s run, 120 s | 360 m | 360 m | 360 m |
| 8 m/s ride, 120 s | 960 m | 960 m | 960 m |
| Right turn with a steady climb | 360 m / 40 m gain | 360 / 40 | 360 / 40 |
| 80 s loss and reacquisition | 80 observed m / 40 moving s | 240 / 120 | 80 / 40 |
| Same trace with an explicit pause | 80 observed m / 40 moving s | 80 / 40 | 80 / 40 |
| Isolated lateral jump on a 360 m run | 360 m | 360 m, one rejection | 360 m, one rejection |

Additional five-minute tests cover slowly changing bias and correlated position noise. The bias trace advances 5 cm/s with a 1.2 m lateral oscillation. The correlated trace adds sinusoidal east and north offsets up to 2.3 m and 2.1 m to a path with a known provider speed. These are synthetic stress tests. The replay ZIP contains all aggregate rows.

| Additional trace | Reference | v2 | v3 |
|---|---:|---:|---:|
| Slowly drifting position, with or without zero speed | 0 m / 0 moving s | 49.31 m / 0 s | 0 m / 0 s |
| Correlated stationary noise | 0 m / 0 moving s | 150.49 m / 219 s | 0 m / 0 s |
| Correlated walk | 420 m | 430.71 m (+2.55%) | 423.07 m (+0.73%) |
| Correlated ride | 2,100 m | 2,102.27 m (+0.11%) | 2,100.47 m (+0.02%) |
| 120 s stationary followed by slow walking without provider velocity | 60 m / 120 moving s | 60 m / 120 s | 60 m / 120 s |
| Run with a 100 s stop | 420 m / 200 moving s | 420 m / 200 s | 420 m / 200 s |
| Out-and-back run | 900 m | 900 m | 900 m |

An intermediate version credited 15.08 m and 43.1 moving seconds on gradual bias. It also attributed five extra moving seconds after the stop. The regression tests now check the stationary bias and restart with and without provider velocity. The estimator rebases after slow bias and tracks the beginning of a new run of moving observations.

The initial low-pass filter applied to all fast-sampled heights undercounted the 40 m climb by 2.34 m and failed the existing independent elevation golden fixture. Restricting the filter to rapid vertical excursions restored that climb and the golden fixture without changing its tolerance.

A separate 150 s stationary trace exposes a downstream false positive. The legacy grade-adjusted pace calculation interpreted the noisy chords as an approximately 500 s/km run. Version 3 produces insufficient movement for a pace estimate. Saved-chart regression coverage compares speed during acceleration with the accepted interval distance and duration.

On a 2 to 4 m/s step with alternating ±0.2 m/s provider noise, v3 entered the ±0.5 m/s band in 2 s. During seconds 32 through 55 its mean absolute error was 0.053 m/s, peak error was 0.078 m/s, and peak pace error was 4.95 s/km. Its peak-to-peak range was 0.132 m/s versus 0.4 m/s for the supplied sensor. The former recorder displayed a whole-session average, whose deviation from current speed averaged 1.180 m/s in that window. The change in metric definition matters. A stopped phase, restart and temporary provider-speed loss run in the same test. The irregular sampling test checks 80 segments, reversals and 240 invalid duplicate, backward or inaccurate observations.

Run `./gradlew :core-recording:test --tests '*MeasurementReplayTest'`. The individual trace rows are in the JUnit XML standard output. For a fresh paired comparison, build the two revision classpaths described below and run `python3 tools/measurement/replay_synthetic.py BASELINE_CLASSPATH CANDIDATE_CLASSPATH`. This compiles a single Java 17 adapter against v2 and runs the same observations through both revisions, including explicit pause boundaries. Other tests exercise pace/HR/power targets, checkpoint restore, version selection, sensor disconnection fallback, manual and automatic pauses, and late, partial or multi-boundary splits.

### Geometry and degraded reception

A second replay used the exact candidate JARs from the clean build. It reproduced every aggregate row in the first synthetic comparison. Additional geometry traces used the same Java adapter. Run `python3 replay_geometry.py BASELINE_CLASSPATH CANDIDATE_CLASSPATH` from the review archive’s `measurements` directory.

| Synthetic input | Observable reference | v2 | v3 |
|---|---:|---:|---:|
| Twelve 30 m traversals with eleven 6 m connectors, provider speed 3 m/s | 426 m / 142 s | 426 m / 142 s | 426 m / 142 s |
| Same switchbacks, no provider speed | 426 m / 142 s | 426 m / 142 s | 426 m / 142 s |
| Repeated 1, 3, 2 and 4 s intervals | 600 m / 200 s | 600 m / 200 s | 600 m / 200 s |
| Four 20 s lateral offsets of 6 m with degraded accuracy and a correct 3 m/s provider speed | 600 m | 629.67 m | 600 m |
| 40 consecutive unusable fixes at 85 m reported accuracy | 477 m / 159 s | 600 m / 200 s | 477 m / 159 s |

The last runner traveled 600 m in total. Both versions rejected the same 40 fixes. The revised result omits 41 seconds between successive valid fixes because the route through that interval is unknown. The bias trial isolates a position disturbance with reliable velocity. It says little about simultaneous position and speed bias. Switchback results concern credited distance. They cannot prove physical corner accuracy.

## Public device records

These three short FIT records are the Fenix 5 walk, run and bike samples in the pinned MIT-licensed fitdecode test corpus. They contain 17, 21 and 19 positioned observations respectively. The device's own session distances are comparison measurements, with no surveyed ground truth. Both revisions used identical ordered inputs. Only aggregates are published here.

| Sport | Device distance | v2 distance | v3 distance | v3 difference | Device / v3 ascent |
|---|---:|---:|---:|---:|---:|
| Walk | 67.85 m | 68.11 m | 68.11 m | +0.38% | 1 / 0 m |
| Run | 157.56 m | 161.13 m | 161.13 m | +2.27% | 2 / 2 m |
| Ride | 459.52 m | 460.26 m | 460.26 m | +0.16% | 0 / 0 m |

Build `:core-recording:jar` and `:core-domain:jar` at each revision. Use Java 17 and a Python environment with fitdecode. Run `python tools/measurement/replay_fit.py FIXTURES CLASSPATH` for each build. FIXTURES is the upstream `tests/files` directory. CLASSPATH contains those two built JARs plus Kotlin stdlib and kotlinx-collections-immutable-jvm from Gradle. The helper reads FIT records using the independent decoder and streams them to the selected Kotlin engine. No watch routes are copied into the repository. [Pinned fixtures](https://github.com/polyvertex/fitdecode/tree/130028b01974605e33f7d3bb59ce69dd5ef74412/tests/files)

## Longer device sessions

Five further single-sport fixtures from the same corpus exercise 2,809 to 13,348 positioned observations per file before timer filtering. The reader drops observations while the device timer is stopped and starts a new leg at the next start event. All recorded distances and available device ascent summaries are shown. These are reference differences against device processing, with no independent elevation survey.

| Fixture | Device m | v2 m | v3 m | v3 difference | Ascent m, device / v2 / v3 |
|---|---:|---:|---:|---:|---:|
| activity-small-fenix2-run.fit | 9008.22 | 8970.31 | 8970.31 | -0.42% | 64 / 143.40 / 149.00 |
| developer-types-sample.fit | 6753.99 | 6779.74 | 6779.74 | +0.38% | unavailable / 60.40 / 60.40 |
| garmin-edge-500-activity.fit | 92622.34 | 92542.55 | 92542.55 | -0.09% | 541 / 432.20 / 432.20 |
| Edge810-Vector-2013-08-16-15-35-10.fit | 41339.38 | 41383.83 | 41383.83 | +0.11% | 514 / 547.80 / 522.13 |
| 2019-02-17-062644-ELEMNT-297E-195-0.fit | 78940.55 | 79523.37 | 79451.52 | +0.65% | 185 / 173.00 / 171.00 |

The largest absolute distance difference was 0.65%. On the 78.94 km ride the difference narrowed from 583 m to 511 m. Elevation still needs field qualification. The Edge 810 ascent difference narrowed from +33.8 m to +8.1 m, while the Fenix 2 run worsened from +79.4 m to +85 m. The Edge 500 was 108.8 m below the device on both revisions. These FIT observations lack the same vertical accuracy input available through Android. The noisy synthetic plateau is only one noise model.

The review ZIP includes `measurements/replay_device_sessions.py` alongside the Java adapter. Supply the same fixture directory and Java classpath as for the three short sessions. The paired CSVs contain aggregate counts and measurements without coordinates.

## Long recording replay

Build each revision with `:benchmarks:installDist` and run `benchmarks/build/install/benchmarks/bin/benchmarks` in alternating order. The existing 100,000-point benchmark accepted all points in five paired JVM 17 runs on each revision. Median calculation time rose from 40 to 67 ms (ranges 34–50 and 63–94 ms). The median JVM heap delta during the calculation rose from 3.13 to 7.02 MB. This is 0.27 microseconds of additional computation per fix on this host. Heap delta depends on collection timing. Neither this benchmark nor the emulator measures phone energy consumption.

## Limits of the evidence

The device records have no surveyed route or separate reference clock. Consistent multipath can bias both position and provider speed. Movement confined within the reported accuracy radius, especially a short reversal with no trusted speed, can remain unresolved. The map shows accepted measured coordinates, so it can show positional jitter even when the accumulator credits no travel. The app uses provider altitude and reported vertical uncertainty where available. It does not record a raw barometric stream. Wheel calibration and phone energy use need independent measurement.

## Field acceptance

Use a disposable profile and record the APK hash, hardware, OS, sensor models and wheel circumference. Record a stationary start, a measured walk/run loop with surveyed turns, a ride and a known climb. Repeat under open sky and urban obstruction. Include a manual pause with movement, automatic stop/start, a signal outage, device lock, background service interruption, and sensor disconnect/reconnect. Compare distance against the measured course, speed against a calibrated independent instrument, and ascent against surveyed height. Record elapsed, active and moving times separately. Use matched runs with equivalent screen state, radios and sampling settings for battery and thermal comparisons. Report per-trial errors and uncertainty, including discarded trials and their reasons. Follow [the full device procedure](../testing/physical-device-acceptance.md).

| Device trial | Procedure and evidence to attach to #2 / #7 |
|---|---|
| Stillness and slow movement | Leave the phone still for 5 min. Walk a measured 100 m slowly, stop, turn back and repeat. Record false distance, false moving seconds, distance error and time to first usable pace. |
| Route and speed | Run and ride a measured loop three times per build, alternating build order. Include a marked right turn and an obstructed section. Record lap distance at each marker, acquisition/reacquisition time, missing intervals, and error against calibrated speed if available. |
| Height and battery | Traverse a surveyed climb and return to the same point. Compare gain, loss and final height. For energy, repeat a matched hour with the same phone, display, radios and thermal starting conditions. Record battery consumption and temperature on both builds. |
| Interruption and connected features | While manually paused, move the phone, lock it and interrupt the app. Reopen, check the saved lap and ID, explicitly resume and finish. Repeat with automatic pause, a connected sensor disconnect/reconnect and a disposable Health Connect permission grant/revocation. Record actual outcomes, OS and firmware. |
