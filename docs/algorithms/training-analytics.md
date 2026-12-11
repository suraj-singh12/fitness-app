# Training analytics algorithms

Module: `core-analytics` (ADR 0007). Method versions: `smoothing/1`, `stationary/1`, `best-effort/1`, `zones/1`, `load/1`, `trend/1`, `physiology/1`, `critical/1`, `power/1`. The orchestration layer is `insights/3` (model-specific load trends). Gated distance, elevation gain/loss and splits are defined in `activity-calculations.md` (v3 for new recordings, historical method for saved records); this document adds the golden verification for them.

All results are `Metric<T>`: `Value(value, Quality(coverage, confidence, methodVersion, notes))` or `Insufficient(reason, missing)`. Metrics are descriptive. None of them is a medical statement, a readiness score or an injury prediction. Heart rate, power, RPE and calories are never estimated when absent.

## Verification

`GoldenAnalyticsTest` loads `core-analytics/src/test/resources/golden/analytics-golden.json`, produced by `tools/golden/generate_analytics_fixtures.py` (Python standard library only, fixed random seeds, no shared code with Kotlin). The generator uses different algorithms where practical: per-second grids and brute-force window scans for best means, a 0.01 s start grid with bisection for best distance efforts, closed-form textbook formulas for load and regression. To regenerate: `python3 tools/golden/generate_analytics_fixtures.py`, then run `:core-analytics:test`. A changed fixture without a changed method version is a review flag.

Tolerances: 1e-9 for pure arithmetic, 0.02 s for best distance efforts (grid resolution), 0.01 m for distance and 0.01 s for split durations (millisecond truncation of the implementation), 1e-6 for elevation.

## Stream semantics (all stream metrics)

A sample holds its value from its timestamp until the next sample or `maxGapSec` later, whichever comes first, and never past the analysis end. Time not covered is missing and is excluded from means and sums, not interpolated and not zero-filled. Samples with null or non-finite value start no hold. Pauses are removed by passing excluded intervals (or by using active time). Defaults: `maxGapSec` 5 s for heart rate, power and speed streams, 10 s for position-derived distance. Coverage is covered seconds divided by analysis window seconds.

Confidence from coverage (heuristic, not statistical): HIGH at 0.95 or more, MEDIUM at 0.85 or more, otherwise LOW. Metrics that require a minimum coverage (default 0.8) return `Insufficient` below it.

## Smoothing

Centered moving average over `windowSec`: output at time t averages non-missing samples with |u - t| <= windowSec / 2. If none exist the output stays missing. Used before speed-derived decisions. Limitation: a time-window mean lags sharp starts and stops; no outlier rejection beyond the location gate.

## Stationary detection

Input: cumulative gated distance against active time. An interval is still if its mean speed is below `speedThresholdMps` (default 0.3) and its length is at most `maxGapSec`. Consecutive still intervals form a stationary period if it lasts at least `minDurationSec` (default 10 s). Longer intervals are unknown, break a run and are never reported. Thresholds are engineering defaults needing field calibration. Auto-pause (ADR 0006) is not yet driven by this detector.

## Quality-gated distance, elevation, splits

`DistanceSeries.fromPoints` replays fixes through `ActivityAccumulator`, so rejected fixes (accuracy, stale, implausible speed, non-monotonic) and pause breaks behave as in live recording. Golden test `activityDistanceElevationSplits` checks distance (haversine, R = 6,371,000 m), 2 m hysteresis elevation gain and loss, rejected count and interpolated 1 km split durations against the independent generator on a 700 point track with poor-accuracy fixes and a teleport.

## Rolling best efforts

Fastest time for a target distance D (`BestEfforts.fastestForDistance`): over the gated cumulative distance series with linear interpolation, the minimum t_end - t_start with d(t_end) - d(t_start) = D. Candidates start at each sample (end interpolated, earliest) and end at each sample (start interpolated, latest). A window crossing a sample gap longer than `maxGapSec` is invalid. Insufficient if the recorded distance is shorter than D or every window is invalid. Standard targets: 400 m, 1 km, 1 mile, 3 km, 5 km, 10 km, half marathon, marathon. Limitation: linear interpolation between fixes.

Best mean over duration T for a held stream (`bestMean`): maximum time-weighted mean over any window of exactly T seconds fully covered by data. The mean is piecewise linear in the start time, so only windows that begin or end on a segment boundary are evaluated. Unit follows the stream (W, bpm, m/s).

## Personal record detection

`PersonalRecords.detect(candidates, previousBest, higherIsBetter)`: a record is strictly better than the previous best (lower time, higher power). A key with no history is flagged `isFirst` so the UI can avoid presenting a first effort as an improvement. Ties are not records.

## Session RPE

load = RPE (CR10, 0 to 10) x duration in minutes. Reference: Foster et al. 2001. RPE comes from the athlete; absent RPE gives `Insufficient(missing=[rpe])`.

## Heart-rate zones and Edwards TRIMP

Zones are fractions of HRmax with upper bounds 0.5, 0.6, 0.7, 0.8, 0.9; index 0 is below 50%. Edwards TRIMP = sum over zones 1 to 5 of minutes in zone x zone number (Edwards 1993). Requires HRmax and HR coverage of at least 0.8; uncovered time contributes zero and the quality note says so. Power zones use Coggan level boundaries as fractions of FTP (0.55, 0.75, 0.90, 1.05, 1.20, 1.50). Pace zones use fractions of a user threshold speed (default 0.75, 0.85, 0.95, 1.05); those fractions are an engineering default, not a published scheme.

## Banister TRIMP (optional)

The optional `banister-segment/2` model sums minutes × HRr × a × exp(b × HRr) over valid held HR segments after pauses are removed. HRr is (HR − resting HR) / (maximum HR − resting HR), clamped to 0–1. The coefficients (a, b) are (0.64, 1.92) for the male equation and (0.86, 1.67) for the female equation. Version 2 corrects the earlier shared multiplier. The current profile supplies both heart rates and the coefficient choice. The minimum is 80% active-time coverage. Uncovered duration contributes no score. This is a segment-weighted adaptation of a model often applied to session-average HR. The numbers are arbitrary units specific to this model. [Borresen and Lambert, 2009](https://doi.org/10.2165/11317780-000000000-00000).

## Acute and chronic load trends

EWMA x_t = x_{t-1} + (L_t - x_{t-1}) x (1 - exp(-1 / tau)) with tau 7 days (acute, ATL-style) and 42 days (chronic, CTL-style) as parameters (Banister impulse-response lineage; popularised by Coggan and Allen). A day in the history map is either `Load(value)` or `Rest` (known zero). A day absent from the map is unknown history: the state is carried forward, the day is flagged `UNKNOWN`, and no zero is invented. The series starts at the first known day from `initial` (default 0), so early values are warm-up. Confidence: HIGH if known-day coverage is at least 0.9 and the span from the first known day is at least 2 tau, MEDIUM at 0.7 and 1 tau, otherwise LOW. Insufficient with no known day. Not provided: a readiness or "form" verdict.

## Monotony and strain

Over the last 7 days: monotony = mean / SD of daily load, strain = weekly load x monotony (Foster 2001 and earlier Foster work). SD uses n - 1; the original may use n, which scales monotony by sqrt(7/6) and is an unverified difference. Rest days count as zero; any unknown day gives `Insufficient` naming the days. Zero variance gives `Insufficient`.

## Heart-rate drift, aerobic efficiency, decoupling

Window: start + warmup (default 600 s) to end, at least 1200 s after warm-up, split at the time midpoint. Excluded intervals (pauses) are removed. Each half needs at least 0.8 coverage (paired coverage for efficiency and decoupling).

- Drift % = (mean HR half 2 - mean HR half 1) / mean HR half 1 x 100.
- Aerobic efficiency = mean output / mean HR over paired covered time (m/s per bpm, or W per bpm).
- Decoupling % = (EF1 - EF2) / EF1 x 100 per half (Friel, Pa:HR or Pw:HR). This uses mean output, not normalized power, and has no terrain correction, so it is only meaningful on steady efforts.

## Critical speed and critical power

Critical speed (2-parameter distance-time model): d = CS x t + D', ordinary least squares over at least 3 maximal efforts with durations within 120 to 1200 s and longest/shortest at least 1.5. CS in m/s, D' in metres. Notation is CS and D', not critical power. Refs: Monod and Scherrer 1965; Jones et al. 2019 (review of the CP concept; exact citation not verified here). Critical power uses the linear work-time form W = CP x t + W' from best mean power times duration. Fit is rejected as `Insufficient` when CS or CP is not positive or D' or W' is negative. Confidence: HIGH at R2 >= 0.995 with 4 or more efforts, MEDIUM at R2 >= 0.98, otherwise LOW. Limitations: estimates depend on the durations used, efforts must be maximal, and a good fit does not prove maximality.

## Grade-adjusted pace (GAP)

New recordings use `gap-minetti/2` with the stored method’s accepted interval distance, time, filtered height and discontinuities. Historical activities retain the `gap-minetti/1` edge calculation. Both methods estimate flat-equivalent pace in seconds per kilometre for outdoor runs and trail runs. For grade g = rise / horizontal metres, the running cost is C(g) = 155.4g⁵ − 30.4g⁴ − 43.3g³ + 46.3g² + 19.5g + 3.6 J/kg/m. Accumulate consecutive eligible moving edges in roughly 50 m windows (30 m minimum). Each accepted window contributes seconds × C(0) / C(g) of flat-equivalent time. Divide the sum by covered horizontal distance in kilometres. [Minetti et al., 2002](https://doi.org/10.1152/japplphysiol.01177.2001)

An edge breaks the window when it spans a recorded pause, has non-increasing or out-of-window time, exceeds the 10 s gap, fails the sport speed/accuracy gates or has missing elevation. Discard windows outside ±30% grade. A result needs at least 200 m of accepted windows and 80% of active time. Activity detail shows measured pace separately. GPS altitude, uneven surfaces and the original treadmill study limit interpretation. Device and field calibration remain pending.

## Insights (what the screens compute)

`Insights` (core-analytics, `insights/3`) joins stored activities to the metrics above. It is pure Kotlin; the app reads activities, heart rate and power through `InsightsRepository` and hands them over as `InsightInput`, with track and samples behind lambdas so they are read only when a metric needs them.

- **Activity load**: Training → Insights offers Session RPE, Edwards TRIMP and Banister TRIMP as separate models. Session RPE is the default. Each selection controls the recent loads and all trend calculations.
- **ATL, CTL, balance**: `LoadTrends.ewma` with tau 7 and 42 days over the last 120 days. A day has a load when every activity has sufficient data for the selected model. A day after the first activity with no activity at all is Rest (load 0). A day with any missing load, and any day before the first activity, is unknown and carries the EWMA state forward. The chart leaves those days blank and withholds today’s values when today is incomplete. The Rest rule assumes the athlete records everything, so an unrecorded workout understates load. The screen says so. Balance is chronic minus acute and is a descriptive number, not a readiness score.
- **Monotony and strain**: `LoadTrends.monotonyStrain`, insufficient when any of the last 7 days is unknown or has no variance.
- **Best efforts and personal bests**: for running, walking and hiking with a track. `distanceSeries` replays the track through the recording accumulator with pause intervals as breaks, then `BestEfforts.fastestForDistance` runs for the standard distances. The board takes the fastest time per distance over all activities. An activity gets a record mark when its time beats the best of every other activity (`PersonalRecords.detect`); a distance no other activity covers is marked as a first effort, not an improvement. Manual activities and activities without a track are skipped and counted.
- **Drift, efficiency, decoupling**: `Physiology` over the whole activity with pauses excluded and the 10 minute warm-up and 20 minute minimum from `SteadyWindow`. Output is power when it covers at least half the activity, otherwise speed derived from consecutive fixes that pass the accuracy and plausible speed gates. Insufficient when there is no heart rate, no output, too short a window, or coverage under 80% of a half. The numbers assume steady effort and are not terrain corrected.
- **Critical speed**: `CriticalModels.criticalSpeed` over the board's best efforts at 1 km, 1 mile, 3 km and 5 km whose duration is 2 to 20 minutes. Insufficient with fewer than three, durations too close, or an implausible fit. Best-effort times are taken as maximal efforts, which they may not be; the fit quality is shown. The Insights screen states beside the result that it is only as good as those efforts (tag `critical-speed-caveat`).

Evidence: `InsightsTest` (16 JVM tests with synthetic tracks and hand-computed EWMA) and `InsightsComposeTest` (Robolectric, real stores). No device run.

## Zones per activity (`zones/1`, `insights/2`)

`Insights.heartRateZones(activity, hrMax)` and `Insights.powerZones(activity, ftp)` apply the zone models above to one activity's held stream with pauses removed. Heart rate must cover at least 80% of active time and power the same, otherwise `Insufficient` with the coverage. Time not covered is not assigned to a zone. The athlete's current maximum heart rate or FTP is used, so editing the profile changes the zones of past activities. Zone limits are percentages and the screen prints the reference value.

## Normalized power and power bests (`power/1`)

Normalized power (Coggan and Allen 2010): 1 s bins (each fully covered by data), 30 s rolling mean, mean of the fourth powers, fourth root. A rolling window containing a missing bin is skipped, never filled with zero, and windows never span a pause because pauses are removed from the segments (this differs from tools that splice the pause out and join the data on both sides; the difference is a few windows at each pause). At least 1200 valid windows are required because normalized power is not defined for short efforts; below that the result is `Insufficient`. Variability index is NP divided by the time-weighted mean power. Unit watts.

Power bests are `BestEfforts.bestMean` at 5 s, 1, 3, 5, 10 and 20 min per activity, then the maximum over activities. Windows must be fully covered (a gap breaks them). Critical power is the linear work-time fit of `CriticalModels.criticalPower` over the 3, 5, 10 and 20 min bests (work = mean power x seconds), at least three of them. Validity and rejection rules are those of critical speed. Not implemented: the 3-parameter model, W' balance, and normalized-power-based intensity factor and TSS.

## Race estimates (`insights/2`)

Riegel (1981): T2 = T1 x (D2 / D1)^1.06, with T1 and D1 the athlete's longest personal best of at least 1 km. Estimates are given for 5 km, 10 km, half marathon and marathon when the distance is longer than the basis and at most 10 times it. Reasons for the limit: the exponent was fitted on trained runners over moderate distances and extrapolation is optimistic for long distances and for athletes with little endurance training. The screen shows the basis effort and says so. The exponent 1.06 is the commonly cited value; the original paper was not available to check.

## Recovery week thresholds (OI-141)

`RecoveryThresholds` defaults (3 build weeks, 70% target, 85% warning, 60 minute minimum) are coaching conventions that no owner or coach has reviewed. The training screen says so, lets the athlete change build weeks and target (stored on the device in `training_prefs`) and resets to the defaults. The week start remains Monday.

## Version labels

| Label | Where | Meaning of a change |
|---|---|---|
| `smoothing/1`, `stationary/1`, `best-effort/1` | `Smoothing`, `StationaryDetector`, `BestEfforts` | a change of method or tolerance needs a new golden fixture |
| `zones/1`, `load/1`, `trend/1` | `Zones`, `TrainingLoad`, `LoadTrends` | same |
| `physiology/1`, `critical/1`, `power/1` | `Physiology`, `CriticalModels`, `PowerMetrics` | same |
| `insights/2` | `Insights` | joins stored activities to the metrics; bump when selection rules change |

Each `Metric.Value` carries its method version in `Quality.methodVersion`. Units: seconds, metres, metres per second, watts, beats per minute, arbitrary units (AU) for load, percent for drift and decoupling.

## Missing data and pause semantics

One rule for every metric: a missing sample is excluded, never zero-filled, and the result carries its coverage. Pauses are removed before any stream metric. A day with an activity of unknown load is unknown in the trend, not rest. Tolerances are listed under Verification above.


## References

- Banister EW (1991). Modeling elite athletic performance. In: Physiological Testing of Elite Athletes.
- Edwards S (1993). The Heart Rate Monitor Book.
- Foster C et al. (2001). A new approach to monitoring exercise training. J Strength Cond Res 15(1).
- Monod H, Scherrer J (1965). The work capacity of a synergic muscular group. Ergonomics 8.
- Jones AM et al. (2019). Critical power and critical speed review. Citation to be verified by the owner.
- Friel J (2009). The Triathlete's Training Bible (aerobic decoupling).
- Coggan A, Allen H (2010). Training and Racing with a Power Meter (power levels, load trend charts, normalized power).
- Riegel PS (1981). Athletic records and human endurance. American Scientist 69(3) (race time exponent 1.06).

The scientific reference package was unavailable. Every formula above is from public literature as remembered by the implementer. Items marked unverified need an owner check before any claim of conformance.

## Indoor activities without a track

An indoor activity (treadmill, indoor ride) that has no location track but has heart rate and power covering at least half of its elapsed time gets aerobic efficiency and decoupling from power (W per bpm), with the same warm-up, window and coverage rules as above. `ActivityInsight.outputUnit` is "W per bpm". Without power, or with less coverage, both stay `Insufficient` ("this activity has no location track"). No distance efforts are produced without a track. A treadmill run without power remains without efficiency because no speed source exists.
