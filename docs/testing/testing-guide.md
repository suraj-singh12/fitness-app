# Testing guide

## Automated layers

1. Pure JVM tests: state machines, calculations, codecs, sensor parsing, analytics, retry queue, reference-server integration.
2. Robolectric tests: SQLite schema, migration, incremental recovery, idempotent activity saves, editing, routes/goals.
3. Instrumented Android tests: `InstrumentedPersistenceTest` verifies incremental recovery on a real Android runtime.
4. Runtime exploratory evidence: emulator/device video and screenshots when a responsive runtime exists.
5. Benchmarks: deterministic JVM calculation/GPX and Robolectric incremental-persistence measurements.

## Commands

```sh
./gradlew --no-daemon :app:assembleDebug :app:assembleDebugAndroidTest \
  :app:testDebugUnitTest :core-recording:test :core-export:test \
  :core-sensors:test :core-sync:test :core-maps:test \
  :reference-server:build :benchmarks:build
./gradlew --no-daemon :benchmarks:run
```

### Backend tests and PostgreSQL client tools

`:backend:test` needs a real PostgreSQL (`BACKEND_TEST_PG_URL`, see `docs/operations/backend-development.md`). `BackupRestoreTest` also needs `pg_dump`, `pg_restore`, `psql` and `createdb`, found through `BACKEND_TEST_PG_BIN`, `PG_DUMP` or `PATH`. Without them it is reported as skipped with an `ENVIRONMENTALLY BLOCKED` message and must be recorded as environmentally blocked, not passed. Set `BACKEND_TEST_REQUIRE_PG_TOOLS=true` to make that condition a failure. A reproducible pinned bundle comes from `scripts/fetch-postgres-tools.sh`; `scripts/test-postgres.sh start` uses it by default.

```sh
eval "$(scripts/test-postgres.sh start)"
BACKEND_TEST_REQUIRE_PG_TOOLS=true ./gradlew --no-daemon :backend:test
scripts/test-postgres.sh stop
```

Connected tests require a responsive compatible device:

```sh
./gradlew --no-daemon :app:connectedDebugAndroidTest
```

## Physical-device acceptance checklist

Do not claim production acceptance until an owner-controlled device records evidence for:

- install and first launch;
- permission grant/denial/revocation behavior;
- GPS readiness with provider disabled/enabled;
- start, pause, resume, stop-save and discard;
- live map and metrics;
- process death and recovery without claiming force-stop restart;
- at least one outdoor recorded walk/run/ride with measured reference distance;
- activity detail, metadata edit, delete, route save;
- GPX/TCX export/share and reimport duplicate handling;
- BLE heart-rate sensor scan/connect/disconnect and privacy behavior;
- Health Connect availability, permission grant/revocation, exercise/distance/heart-rate export;
- upgrade migration from prior installed schema;
- long-session battery, memory and database growth;
- offline behavior and airplane-mode map behavior;
- accessibility scan, font scaling, dark/light themes and rotation.

## Evidence rules

Record exact build revision, APK SHA-256, device model/OS, date, test account/environment and limitations. Never present mockups, synthetic tests or compilation as runtime proof.

## Local JVM baseline and emulator probe

Recorded on the `product/integration` baseline, Java 17:

- `:app:testDebugUnitTest` uses Robolectric 4.14.1. `app/build.gradle` resolves the `android-all-instrumented` jars for SDK 34 and 35 through Gradle (configuration `robolectricAndroidAll`) into `app/build/robolectric-deps` and runs Robolectric offline against that directory. This avoids Robolectric's own resolver writing to `~/.m2`, which fails when the Maven home is read-only.
- Test counts: core-recording 19, core-export 9, core-maps 6, core-sensors 4, core-sync 4, app 8; 50 in total, 0 failures. `core-domain` and `reference-server` have no tests at this revision.
- Emulator probe (bounded): `/dev/kvm` does not exist and `/proc/cpuinfo` shows no `vmx` or `svm` flags, so hardware-accelerated emulation is unavailable in this environment. Software (TCG) emulation was not retried, per OI-102. Connected tests (`:app:connectedDebugAndroidTest`) were therefore not run and no runtime evidence exists from this environment.

## Stage 0 test map

The register `docs/verification/stage0-defect-register.md` names the test for each defect. The new suites are:

- `core-recording`: `Stage0CalculationDefectsTest` (golden fixtures, pause rules, incremental equals batch), `RecordingTimeSemanticsTest` (synthetic clock, restart and reboot).
- `core-sensors`: `ReconnectPolicyTest`.
- `app` (Robolectric): `SchemaMigrationTest` (real SQLite files for v1 to v8, later versions by upgrade tests), `ActivityStoreStage0Test` (cascade, index, fault injection), `RecordingLifecycleTest`, `RecordingServiceRestartTest`, `HealthExportCoordinatorTest`, `BoundedTextReaderTest`, `ToolsComposeTest`, `ImportViewModelTest`, `ShellComposeTest`, `InsightsComposeTest`, `PlanCalendarComposeTest`, `DocumentSyncTest`.

None of these run on a device. Items the register marks "needs hardware" still require the physical-device procedure above.
