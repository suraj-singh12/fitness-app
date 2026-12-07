# ADR 0013: MapLibre Native renderer behind a renderer interface

## Status

Accepted. Supersedes ADR 0004 for the renderer choice. The privacy rule of ADR 0004 (online tiles off by default, explicit opt-in) is unchanged.

## Evidence

- `org.maplibre.gl:android-sdk:13.8.0` resolves from Maven Central (the version list at `repo1.maven.org/maven2/org/maplibre/gl/android-sdk/` was read, 13.8.0 is the newest stable). MapLibre Native is BSD-2-Clause licensed.
- `:app:assembleDebug`, `:app:assembleRelease` and `:app:assembleDebugAndroidTest` build with it.
- The debug APK grows to about 68 MB because `libmaplibre.so` is shipped for four ABIs (arm64-v8a 13.1 MB, armeabi-v7a 9.6 MB, x86 13.4 MB, x86_64 13.7 MB). Release distribution should use ABI splits or an app bundle. No size optimisation was done.
- No device or emulator was available, so rendering was not observed. Robolectric cannot load the native library.

## Options

- osmdroid (previous choice): raster tiles only, minimal maintenance, no vector or offline pack support.
- MapLibre Native: GPU rendering, style specification, GeoJSON sources, vector tiles and offline regions possible later, active maintenance. Costs: native library size and no JVM test coverage of the view.

## Decision

- Use MapLibre Native. `core-maps` defines `TrackMapRenderer`, the style generator `MapStyles` and the GeoJSON writer `TrackGeoJson`, all pure Kotlin and unit tested. `MapLibreTrackMapView` in the app is a thin adapter.
- With online tiles off the generated style contains no URL, so the track renders on a plain background without any network traffic. With the opt-in the style adds the OpenStreetMap raster source with its attribution string, which MapLibre displays.
- `TrackMaps.create` falls back to `CanvasTrackMapView` (geometry only) when the MapLibre native library cannot be loaded. This is what happens in JVM unit tests.
- osmdroid was removed from the dependencies.

## Consequences

- The default OpenStreetMap tile URL is for development and low-volume personal use. The OSM tile usage policy does not allow heavy use, so production builds need a tile provider or own tile server chosen by the owner (OI-106).
- Offline map packs and vector basemaps are possible with MapLibre but are not implemented.
