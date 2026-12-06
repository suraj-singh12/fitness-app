# START HERE — independent fitness application

## Current truth

This repository contains an independently implemented Kotlin/Android fitness and activity-tracking application. It is not a clone of the reference package, does not use the reference identity, and does not claim proprietary functional equivalence.

Implemented now:

- Multi-module Kotlin architecture with committed Gradle wrapper and reproducible debug build.
- Authoritative foreground recording service, pure recording state machine, GPS/network location acquisition, quality filtering, pause/resume/discard controls and interruption recovery.
- Incremental SQLite recording persistence, transactional activity storage, explicit migrations through schema v8, metadata editing, deletion, goals and saved routes.
- Sport-aware distance, speed, pace, moving/active time, elevation, noise rejection, antimeridian-safe haversine, interpolated/partial splits and deterministic benchmarks.
- Functional navigation shell covering dashboard, recording, history, detail, files/sync, progress, routes, sensors and settings with adaptive light/dark coloring.
- osmdroid/OpenStreetMap track rendering, camera fitting and geometry fallback.
- GPX import/export with validation, diagnostics, deterministic duplicate IDs and sharing; TCX import/export.
- Android BLE heart-rate transport, Bluetooth SIG parser, sensor persistence and measured heart-rate zone summaries.
- User-controlled Health Connect exercise/distance/heart-rate export using official AndroidX APIs.
- Owner-controlled local reference synchronization server, PBKDF2 authentication, bearer tokens, idempotent upload, conflict detection, export/delete methods and offline retry queue.
- JVM, Robolectric and prepared instrumented tests plus deterministic calculation/import/persistence benchmarks.

Not production accepted: visual design polish, accessibility/device audits, hardware BLE/Health Connect validation, curated offline map packaging, FIT support, production backend deployment, long-duration field accuracy and release signing.

## Build and test

Requirements: Java 17, Android SDK platform 36, and `ANDROID_HOME` pointing to the SDK.

```sh
./gradlew --no-daemon :app:assembleDebug \
  :app:testDebugUnitTest :core-recording:test :core-export:test \
  :core-sensors:test :core-sync:test :core-maps:test \
  :reference-server:build :benchmarks:build
```

Debug APK: `app/build/outputs/apk/debug/app-debug.apk`.
Benchmark evidence: `benchmarks/results/`.
Instrumented test artifact: `:app:assembleDebugAndroidTest`; execution requires a compatible responsive Android runtime.

## Repository map

- `app/`: Android UI, foreground service, database, BLE, maps, Health Connect, SAF/share integration.
- `core-domain/`: platform-independent validated domain models.
- `core-recording/`: recording state, calculations, ingestion policy, analytics.
- `core-export/`: GPX/TCX codecs and import validation.
- `core-sensors/`: heart-rate parsing and analytics.
- `core-sync/`: sync contracts, retry queue, reference-service client.
- `core-maps/`: bounds and simplification.
- `reference-server/`: locally runnable owner-controlled contract-test server.
- `benchmarks/`: deterministic benchmark harness and recorded results.
- `docs/`: architecture, algorithms, interoperability, security, testing and verification.
- `tools/generate_portal.py`: reproducible offline documentation portal generator.

## Mandatory boundary rules

Do not copy proprietary implementation, assets, credentials or access-control mechanisms. Do not contact proprietary backends or use real user data. Do not claim equivalence. Keep original observations immutable unless the user explicitly deletes an activity.
