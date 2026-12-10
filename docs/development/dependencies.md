# Dependency and attribution documentation

Versions are declared in Gradle files. This table is a review aid, not a substitute for license texts supplied by upstream projects.

| Dependency | Use | License/status notes |
|---|---|---|
| Android Gradle Plugin 8.13.1 | Android build | Google/Android Open Source Project tooling, Apache-2.0 |
| Kotlin 2.1.0 | Language/compiler/stdlib | Apache-2.0 |
| AndroidX Core KTX 1.16.0 | Android platform helpers | Apache-2.0 |
| kotlinx-coroutines-android 1.9.0 | structured concurrency | Apache-2.0 |
| org.maplibre.gl:android-sdk 13.8.0 | map rendering | BSD-2-Clause; map data/tiles are separate upstream services |
| androidx.work:work-runtime-ktx 2.10.0 | background sync scheduling | Apache-2.0 |
| androidx.work:work-testing 2.10.0 (test) | worker tests | Apache-2.0 |
| AndroidX Health Connect client 1.1.0 | official Health Connect integration | Apache-2.0 |
| JUnit 4.13.2 | JVM tests | Eclipse Public License 1.0 |
| Robolectric 4.14.1 | local Android runtime tests | MIT |
| AndroidX test libraries | instrumented/local test support | Apache-2.0 |

## UI dependencies (FEAT-006)

| Dependency | Use | Licence |
|---|---|---|
| `androidx.compose:compose-bom` 2024.12.01 with `ui`, `foundation`, `material3`, `material-icons-core`, `ui-tooling-preview` | Compose UI | Apache 2.0 |
| `androidx.activity:activity-compose` 1.9.3, `androidx.lifecycle:lifecycle-viewmodel-compose` and `lifecycle-runtime-compose` 2.8.7 | Activity host, view models | Apache 2.0 |
| `org.jetbrains.kotlin.plugin.compose` 2.1.0 | Compose compiler plugin | Apache 2.0 |
| Test only: `androidx.compose.ui:ui-test-junit4`, `ui-test-manifest`, `com.squareup.okhttp3:mockwebserver` 4.12.0 | Compose tests on Robolectric, mock sync server | Apache 2.0 |

## Map data attribution

MapLibre Native is a rendering library. When the user explicitly enables online map tiles, tile content and availability are governed by the selected tile provider. The default renderer configuration uses the public OpenStreetMap tile source; OpenStreetMap data is © OpenStreetMap contributors and is available under the Open Database License. A production release needs a reviewed tile provider, usage-policy compliance, attribution presentation and offline-map packaging decision.

## Proprietary material boundary

No proprietary application assets, decompiled proprietary implementation, extracted credentials, private endpoints or private signing keys are intentionally included. If such material is discovered, remove it from the current tree and assess whether Git history sanitation is required before any further publication.

Full generated inventory with resolved versions and declared licences: `docs/development/dependency-licences.md`.
