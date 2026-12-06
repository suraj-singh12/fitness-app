# Dependency and attribution documentation

Versions are declared in Gradle files. This table is a review aid, not a substitute for license texts supplied by upstream projects.

| Dependency | Use | License/status notes |
|---|---|---|
| Android Gradle Plugin 8.13.1 | Android build | Google/Android Open Source Project tooling, Apache-2.0 |
| Kotlin 2.1.0 | Language/compiler/stdlib | Apache-2.0 |
| AndroidX Core KTX 1.16.0 | Android platform helpers | Apache-2.0 |
| kotlinx-coroutines-android 1.9.0 | structured concurrency | Apache-2.0 |
| osmdroid-android 6.1.20 | map rendering | Apache-2.0; map data/tiles are separate upstream services |
| AndroidX Health Connect client 1.1.0 | official Health Connect integration | Apache-2.0 |
| JUnit 4.13.2 | JVM tests | Eclipse Public License 1.0 |
| Robolectric 4.14.1 | local Android runtime tests | Apache-2.0 |
| AndroidX test libraries | instrumented/local test support | Apache-2.0 |

## Map data attribution

osmdroid is a rendering library. When the user explicitly enables online map tiles, tile content and availability are governed by the selected tile provider. The default renderer configuration uses the public OpenStreetMap tile source; OpenStreetMap data is © OpenStreetMap contributors and is available under the Open Database License. A production release needs a reviewed tile provider, usage-policy compliance, attribution presentation and offline-map packaging decision.

## Proprietary material boundary

No proprietary application assets, decompiled proprietary implementation, extracted credentials, private endpoints or private signing keys are intentionally included. If such material is discovered, remove it from the current tree and assess whether Git history sanitation is required before any further publication.
