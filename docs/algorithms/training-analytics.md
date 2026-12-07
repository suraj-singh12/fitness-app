# Training analytics algorithms

Module: `core-analytics` (ADR 0007). Method versions: `smoothing/1`, `stationary/1`, `best-effort/1`, `zones/1`, `load/1`, `trend/1`, `physiology/1`, `critical/1`. Gated distance, elevation gain/loss and splits are defined in `activity-calculations.md` (`activity-calc/2`); this document adds the golden verification for them.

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

TRIMP = sum of minutes x HRr x 0.64 x exp(b x HRr), HRr = (HR - HRrest) / (HRmax - HRrest) clamped to 0..1, b = 1.92 (male) or 1.67 (female) (Banister 1991). Requires HRrest, HRmax and the sex coefficient choice; any missing is listed. The sex-specific coefficients are as commonly cited; the primary source was not available for checking.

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

Not implemented. A validated model (for example Minetti et al. 2002 energy cost of gradient running) would be needed with its citation, and the quality of barometric or GPS grade is not yet characterised. Tracked in OUTSTANDING_ISSUES.md.

## References

- Banister EW (1991). Modeling elite athletic performance. In: Physiological Testing of Elite Athletes.
- Edwards S (1993). The Heart Rate Monitor Book.
- Foster C et al. (2001). A new approach to monitoring exercise training. J Strength Cond Res 15(1).
- Monod H, Scherrer J (1965). The work capacity of a synergic muscular group. Ergonomics 8.
- Jones AM et al. (2019). Critical power and critical speed review. Citation to be verified by the owner.
- Friel J (2009). The Triathlete's Training Bible (aerobic decoupling).
- Coggan A, Allen H (2010). Training and Racing with a Power Meter (power levels, load trend charts).

The scientific reference package was unavailable. Every formula above is from public literature as remembered by the implementer. Items marked unverified need an owner check before any claim of conformance.
