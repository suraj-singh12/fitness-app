# Reference screen inventory and UX analysis

This inventory is derived from manifest activities, package/class names and resources. It is **not** a runtime screenshot inventory. Screen names prove declared/implemented components, not exact visual composition, reachability or subscription gating.

## Product-relevant recording screens

| Screen/component family | Static evidence | Probable purpose | UX implication | Confidence |
|---|---|---|---|---|
| Record tab | `RecordTabFragment`, top sport/workout models | choose sport/workout and enter recording | fast repeated start; remember preferences | strongly supported |
| Recording screen | `RecordingScreenActivity`, repository/view models | live control and metrics | authoritative glanceable state; service-owned controls | strongly supported |
| Location permission dialog | `LocationPermissionDialogFragment` | permission education/request | transparent prerequisite explanation | directly verified component |
| Sensor settings | `SensorSettingsActivity`, live segment sensor settings | pair/manage sensors | scanning must expose device identity and state | strongly supported |
| Recording settings | audio cues, auto pause, auto play, navigation, route alerts, screen display, track laps | configure recording behavior | advanced controls grouped by task | directly verified components |
| Unsynced activities | `UnsyncedActivitiesActivity/Fragment` | show persisted/upload-failed activities | offline resilience and data ownership | strongly supported |
| Beacon/live tracking | preference/contact selection screens | share live location | social/safety feature, deprioritized but privacy-sensitive | strongly supported |
| Workout detail/try this run | workout detail classes | guided workouts/training sessions | useful future training intelligence surface | strongly supported |

## Product-relevant activity screens

| Screen/component family | Static evidence | Probable purpose | UX implication | Confidence |
|---|---|---|---|---|
| Activity detail/universal detail | extensive `activitydetail` package | inspect one activity | hub for metrics/map/charts/actions | strongly supported |
| Activity save/edit | `activitysave`, past activity editor | metadata capture/editing | save workflow separated from recording end | strongly supported |
| Results/workout analysis | strings and `datapeek` workout analysis classes | detailed effort/interval review | advanced analytics should be progressive disclosure | strongly supported |
| Power curve | `PowerCurveActivity` | cycling power profile | sensor-dependent premium analysis | strongly supported |
| Crop/stream correction | activities/use cases | fix erroneous data | data ownership includes correction with provenance | strongly supported |
| Media/photos/flyover | media/photos packages | visual storytelling | nonessential for offline-first core | strongly supported |

## Product-relevant progress/training screens

| Screen/component family | Static evidence | Probable purpose | UX implication | Confidence |
|---|---|---|---|---|
| Fitness dashboard | `FitnessActivity`, modular dashboard fragment | longitudinal training overview | separate current status from history | strongly supported |
| Progress analysis | `ProgressAnalysisActivity`, comparison range sheet | analyze progress over selectable ranges | explicit sport/metric/time filters | strongly supported |
| Training load | `TrainingLoadActivity`, weekly model | weekly load target/status | explain range rather than score alone | strongly supported |
| Training zones summary | `TrainingZonesSummaryActivity` | inspect/configure zones | zones need athlete parameter provenance | strongly supported |
| Best efforts | `BestEffortsActivity`, history/year selector | all-time performance history | year and trend views; explain calculation windows | strongly supported |
| Performance predictions/races | packages/activities | race goal prediction | uncertain estimates must not be overconfident | strongly supported components |
| Training plans | `TrainingPlansActivity` | structured plan browsing/tracking | server/content dependent; later feature | strongly supported |

## Supporting personal configuration

- Profile, settings, units, privacy, gear, connected services, subscription management, data controls.
- Health Connect permission activities and consent strings exist.
- Notification/backup/backup rules evidence exists.

## UX principles inferred for the independent product

These are independent proposals, not claims about reference design:

1. **Recording must be glanceable under motion.** Large elapsed/distance/pace values, high contrast, persistent pause/finish controls.
2. **Start should be fast but not careless.** One tap for repeat sport, explicit sport selection available, GPS quality visible.
3. **Pause is a first-class state.** Manual/auto distinction, elapsed vs moving time, visible resume control.
4. **Finish is a review transition.** Stop capture → validate → edit title/type/notes/RPE → save or discard.
5. **Advanced analytics should be progressive.** Core summary first; charts, zones, best efforts and training load available without overwhelming recording.
6. **Data sufficiency is part of UX.** Missing HR/power should explain what is unavailable and how to enable it.
7. **Trust requires honesty.** GPS accuracy, sensor connection, offline map state, calculation assumptions and uncertainty must be visible.
8. **Offline-first means no dead account walls.** Core recording/history/analysis/export must function without login/network.
9. **Health data requires granular consent.** Read/write permissions separated; value explanation before system prompt.
10. **Premium quality is reliability and clarity, not visual imitation.** No copying reference assets or exact proprietary presentation.