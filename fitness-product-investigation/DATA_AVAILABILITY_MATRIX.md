# Data availability and intelligence feasibility matrix

This matrix is an independent engineering assessment. “Feasible” means technically computable if data quality and consent requirements are met; it does not mean clinically validated.

| Metric/intelligence | Phone GPS only | Phone GPS + HR strap | Cycling speed/cadence/power sensors | Health Connect / wearables | Minimum inputs | Feasibility/limits | Priority |
|---|---|---|---|---|---|---|---|
| Distance/route | yes | yes | yes, often better with wheel speed | imported activities possible | GPS or distance sensor | high; GPS quality-dependent | P0 |
| elapsed/moving time | yes | yes | yes | yes | monotonic timeline + pause intervals | high after time-model fixes | P0 |
| pace/speed | yes | yes | yes | yes | distance + moving time | high; GPS uncertainty for short windows | P0 |
| elevation gain/loss | coarse | coarse | coarse | device dependent | altitude/DEM/barometer | medium; noisy without barometer/DEM | P0/P1 |
| splits/laps | yes | yes | yes | imported possible | position/distance + active time | high after correctness fixes | P0 |
| route replay/map intensity | yes | yes | yes | yes | track + optional metric streams | high locally | P1 |
| heart-rate zones | no | yes | yes if HR added | yes if HR stored | HR + HRmax/rest/config | high; parameter uncertainty | P1 |
| HR time series/drift | no | yes | yes if HR added | yes | continuous time-aligned HR | high descriptive; confounded | P1/P2 |
| TRIMP/HR training load | no | yes | yes if HR added | yes | HR + duration + athlete parameters | high computational feasibility; validation needed | P1 |
| session RPE load | yes | yes | yes | yes | duration + user RPE | high; subjective | P1 |
| training consistency/history | yes | yes | yes | yes | activity dates/type/duration/distance | high | P1 |
| fitness/fatigue trend | poor without load | good with HR/RPE | good with load | enhanced with regular data | repeated load values | medium; model uncertainty and missingness | P2 |
| acute/chronic workload trend | poor | yes | yes | yes | repeated session load | descriptive only; no injury claims | P2 |
| best efforts distance/time | yes | yes | yes | yes | high-quality GPS/distance | high; quality gating needed | P1 |
| best power/power curve | no | no | yes with power meter | possible import | power stream | high once power ingestion exists | P2 |
| pace zones | yes | yes | yes | yes | pace history + athlete settings | high but threshold setting uncertain | P1/P2 |
| critical speed from GPS | limited | limited | enhanced by power/distance sensor | possible | maximal effort time trials | medium; terrain/GPS confounds | P2 |
| critical power | no | no | yes with power meter | possible import | maximal power efforts | high computational feasibility; strict validation | P2 |
| race prediction | limited | better | better | better | best efforts or critical speed/power | uncertain; present benchmark ranges not false precision | P2 |
| cadence analysis | no | no | yes with cadence sensor | device dependent | cadence stream | high once BLE profile implemented | P2 |
| running dynamics | no | no | running pod/watch required | wearable dependent | vertical/ground-contact data | low until sensors/integration exist | P3 |
| HRV recovery context | no | strap if RR + deliberate measurement possible | no | yes where available | repeated resting RMSSD baseline | medium; noisy and consent-sensitive | P3 |
| sleep/recovery context | no | no | no | yes if user grants | sleep duration/timing baseline | descriptive context only | P3 |
| VO2 max context | no | possible rough outdoor estimate but weak | possible with power | yes if wearable supplies | validated protocol/data | low/medium; prefer imported or transparent estimate with uncertainty | P3 |
| calories | rough | better with HR | better with power | yes | mass/sex/age plus intensity or power | medium; large error | P2 |
| weather/heat adaptation | no | no | no | external data if explicitly permitted | location/time + weather source | optional; privacy/network decision | P3 |
| training readiness score | no | partial only | partial only | enhanced | HRV/sleep/restingHR/load/subjective baseline | do **not** implement as a single score initially | P3 |
| AI workout recommendations | rules possible | rules possible | rules possible | context-aware possible | goals/history/load/constraints | safe deterministic rules first; cloud AI later owner decision | P2/P3 |

## Non-negotiable data-sufficiency behavior

- Show “insufficient data” and the exact missing input when a metric cannot be computed.
- Distinguish measured, estimated, imported and user-entered values.
- Preserve raw observations and calculation version.
- Do not convert absent HR/power/sleep into zeros.
- Use confidence/quality flags rather than false precision.