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
