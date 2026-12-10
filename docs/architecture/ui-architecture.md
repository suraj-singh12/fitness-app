# UI architecture

Package `com.recoveredfitness.app.ui`.

| Part | Role |
|---|---|
| `AppActivity` | Launcher activity. Hosts `AppShell`, handles permission requests, document pickers and service commands. Implements `ShellHost`. |
| `AppShell` | Scaffold with the five-tab bottom bar. Creates one view model per tab and reloads them when the tab or the recording state changes. |
| `AppContainer` | Stores and settings used by the screens, created once in `RecoveredFitnessApplication`. Tests build their own with a memory token store, a no-op sync scheduler and `Dispatchers.Unconfined`. |
| View models (`ViewModels.kt`) | `TodayViewModel`, `ActivitiesViewModel`, `ActivityDetailViewModel`, `RecordViewModel`, `TrainingViewModel`, `YouViewModel`. Each exposes immutable UI state as `StateFlow` and does database work on the container's IO dispatcher. |
| Screens (`ui/screens`) | Stateless composables that take UI state and callbacks. |
| `ChartSeriesBuilder` | Turns track points and heart-rate samples into aligned series (same index per point), so a chart cursor maps to a map position. |
| `core-domain/Training.kt` | Pure workout, plan, adherence and step-guidance logic. No Android types. |
| `TrainingStore` | Workouts and plans as JSON documents in `training_docs` (schema v11, sync state v13), the same shape as the backend document endpoints. `AthleteProfileStore` holds the profile. |

## Rules

- `RecordingService` stays authoritative. The Record tab reads `RecordingStateCenter` and sends intents through `RecordActions`.
- Business rules stay out of composables. Adherence, guidance and zones come from `core-domain` and `core-analytics`.
- Original observations are never rewritten by the UI. Saving details edits name and notes only.
- The password typed for sync is passed to the transport once and cleared from the field. Only session tokens are stored, encrypted by `TokenVault`.
- Server addresses must be https, or http for loopback and private network hosts used in testing.

## Tests

`ShellComposeTest` (Compose on Robolectric), `YouViewModelTest` (sync sign-in against a mock HTTP server, profile, backup and restore), `ChartSeriesTest`, `TrainingStoreTest`, `TrainingTest` (core-domain). `ShellInstrumentedTest` compiles with `assembleDebugAndroidTest` and runs only on a device.

The test JVM heap is set to 3 GB in `app/build.gradle` because Compose with Robolectric text layout exhausts the default.

## Screens added by FEAT-008

Insights (opened from Training) and the analysis block on the activity detail read stored activities through `InsightsRepository` into `core-analytics` (`docs/algorithms/training-analytics.md`, section Insights). The month calendar is a view of the Training plan (`PlanCalendarSection`). Manual entry opens from Activities. Sensors, saved routes and file import open from You, under Devices and files, through `Tool`; the shell, not a separate activity, owns them. `SensorsAccess` and `HealthGateway` are small interfaces so these screens run in tests without Bluetooth or Health Connect. The recording notification's Discard action opens `AppActivity` with an extra; the shell then opens Record and asks the user to confirm.
