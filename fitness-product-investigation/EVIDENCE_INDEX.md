# Evidence index

## Supplied artifact and preservation

| Evidence | Location | Status |
|---|---|---|
| original XAPK | `/Users/devin/repos/recovered-application-work/original-artifacts/original.xapk` | preserved; SHA-256 `ed9211266b9969bd407ab3ed6345057c4ea2213633515ef68b425cb9978226c3` |
| constituent inventory | `evidence/xapk-constituent-inventory.json` | preserved |
| static base evidence | `analysis/rea/base-package-evidence.json` | preserved |
| JADX output | `analysis/jadx-base` | preserved; proprietary; private workspace only |
| apktool resources | `analysis/apktool-base` | preserved; proprietary; private workspace only |
| corrupt split | `config.armeabi_v7a.apk` | corrupt in supplied artifact; scoped limitation |

## Independent repository evidence

| Evidence | Location/revision |
|---|---|
| canonical private GitHub repository | `https://github.com/suraj-singh12/fitness-app` |
| baseline commit | `98f079f1aeba60679e51408e835b2c8a56d55d44` |
| baseline tag | `engineering-baseline-1` |
| fresh verification | 50 automated tests, 0 failures/errors in prior publication audit |
| publication report | `/Users/devin/repos/recovered-application-work/deliverables/github-publication-report.md` |

## Key source evidence used in this audit

- `app/src/main/java/com/recoveredfitness/app/data/RecoveredFitnessDatabase.kt`
- `app/src/main/java/com/recoveredfitness/app/data/RecordingCheckpointStore.kt`
- `app/src/main/java/com/recoveredfitness/app/recording/RecordingService.kt`
- `core-recording/src/main/java/com/recoveredfitness/core/recording/RecordingStateMachine.kt`
- `core-recording/src/main/java/com/recoveredfitness/core/recording/ActivityCalculator.kt`
- `app/src/main/java/com/recoveredfitness/app/MainActivity.kt`
- `app/src/main/java/com/recoveredfitness/app/sensors/BleHeartRateClient.kt`
- `app/src/main/java/com/recoveredfitness/app/RecoveredFitnessApplication.kt`

## Key reference evidence used

- `analysis/jadx-base/sources/com/strava/recording/data/RecordingState.java`
- `analysis/jadx-base/sources/com/strava/recording/StravaActivityService.java`
- `analysis/jadx-base/sources/com/strava/recordingui/data/models/RecordingData.java`
- `analysis/jadx-base/sources/com/strava/trainingload/data/models/WeeklyTrainingLoad.java`
- `analysis/jadx-base/sources/com/strava/fitness/progress/ProgressTrainingLogMetric.java`
- `analysis/jadx-base/sources/com/strava/fitness/progress/ProgressZoneType.java`
- `analysis/apktool-base/res/values/strings.xml`
- private `docs/reference/component-summary.md` and permission/activity inventories

## Evidence limitations

No new runtime observation was performed. No actual reference screenshots are included. Static resource/class evidence does not prove runtime behavior or proprietary formulas. Scientific references are public independent sources; they do not establish reference implementation equivalence.