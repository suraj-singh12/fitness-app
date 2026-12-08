# Dependency licence inventory

Generated on 2026-12-07 at revision `a7878d6` by `tools/licence_inventory.py` from the resolved Gradle classpaths and the licence fields of the POM files in the Gradle cache. It lists what each upstream POM declares. It is an inventory for review and not legal advice, and it does not replace reading the upstream licence texts. Where a POM declares nothing the tool prints "not declared in POM" (none occurred in this run).

Regenerate:

```sh
source /projects/sandbox/.tc/env.sh   # or any JDK 17 environment
for spec in "app:releaseRuntimeClasspath" "backend:runtimeClasspath" "app:debugUnitTestRuntimeClasspath" "backend:testRuntimeClasspath"; do
  m=${spec%%:*}; c=${spec#*:}
  ./gradlew --no-daemon -q :$m:dependencies --configuration $c > /tmp/dep-$m-$c.txt
done
python3 tools/licence_inventory.py "$GRADLE_USER_HOME/caches/modules-2/files-2.1" \
  "App runtime (release)=/tmp/dep-app-releaseRuntimeClasspath.txt" "Backend runtime=/tmp/dep-backend-runtimeClasspath.txt" \
  "App unit-test runtime=/tmp/dep-app-debugUnitTestRuntimeClasspath.txt" "Backend test runtime=/tmp/dep-backend-testRuntimeClasspath.txt"
```

## Summary and review notes

| Licence family | Where it appears | Note |
|---|---|---|
| Apache 2.0 (most artifacts) | AndroidX, Compose, Kotlin, kotlinx, Ktor, Netty, HikariCP, Flyway community, WorkManager, Health Connect client, Guava and others | Permissive. Keep NOTICE obligations when redistributing binaries |
| BSD (2 and 3 clause) | MapLibre Native `android-sdk` and gestures (declared "BSD"; the MapLibre project documents BSD-2-Clause), PostgreSQL JDBC (BSD-2-Clause), Health Connect protobuf (BSD-3-Clause), ASM and Hamcrest (test only) | Permissive |
| MIT | slf4j, checker-qual, Robolectric (test only) | Permissive. Robolectric is MIT, not Apache as an earlier table in `dependencies.md` stated |
| Public Domain | `org.json:json` 20260814 | Declared as Public Domain by its POM. Older releases of this library carried a different JSON.org licence, so keep the version pinned or re-check on upgrade |
| Eclipse Public License 1.0 | JUnit 4 (test only) | Not shipped in the app or backend |
| CDDL + GPLv2 with classpath exception | `javax.annotation:javax.annotation-api` (unit-test classpath only) | Not shipped |
| Unicode-3.0, Bouncy Castle licence | `icu4j`, `bcprov` (unit-test classpath only, pulled by Robolectric) | Not shipped |

Not found in any classpath: the Garmin FIT SDK (ADR 0011), analytics or advertising SDKs, proprietary Strava or Google Maps SDKs.

Shipped in the app (release runtime) and not Apache 2.0: MapLibre (BSD), Health Connect protobuf (BSD-3-Clause), checker-qual (MIT), `org.json:json` (Public Domain). Shipped in the backend: PostgreSQL JDBC (BSD-2-Clause), slf4j (MIT), checker-qual (MIT), `org.json:json`, bcrypt `at.favre.lib` (Apache 2.0 as declared).

Build tooling (Android Gradle Plugin 8.13.1, Kotlin Gradle plugin 2.1.0, Compose compiler plugin) is not part of the shipped classpath and is Apache 2.0 per upstream. Map data from OpenStreetMap is ODbL and is not bundled (see `docs/development/dependencies.md`).

## Actions

1. Re-check the declared licence of `org.json:json` whenever its version changes (older releases were licensed differently).
2. Add the licence list and NOTICE text to the release process, and run a vulnerability scan alongside it (OI-114).
3. Project licence: none selected. The repository is all rights reserved until the owner decides (see `AGENTS.md`).

## App runtime (release)

| Artifact | Version | Declared licence |
|---|---|---|
| `androidx.activity:activity` | 1.9.3 | The Apache Software License, Version 2.0 |
| `androidx.activity:activity-compose` | 1.9.3 | The Apache Software License, Version 2.0 |
| `androidx.activity:activity-ktx` | 1.9.3 | The Apache Software License, Version 2.0 |
| `androidx.annotation:annotation` | 1.8.2 | The Apache Software License, Version 2.0 |
| `androidx.annotation:annotation-experimental` | 1.4.1 | The Apache Software License, Version 2.0 |
| `androidx.annotation:annotation-jvm` | 1.8.2 | The Apache Software License, Version 2.0 |
| `androidx.arch.core:core-common` | 2.2.0 | The Apache Software License, Version 2.0 |
| `androidx.arch.core:core-runtime` | 2.2.0 | The Apache Software License, Version 2.0 |
| `androidx.autofill:autofill` | 1.0.0 | The Apache Software License, Version 2.0 |
| `androidx.collection:collection` | 1.4.4 | The Apache Software License, Version 2.0 |
| `androidx.collection:collection-jvm` | 1.4.4 | The Apache Software License, Version 2.0 |
| `androidx.collection:collection-ktx` | 1.4.4 | The Apache Software License, Version 2.0 |
| `androidx.compose:compose-bom` | 2024.12.01 | The Apache Software License, Version 2.0 |
| `androidx.compose.animation:animation` | 1.7.6 | The Apache Software License, Version 2.0 |
| `androidx.compose.animation:animation-android` | 1.7.6 | The Apache Software License, Version 2.0 |
| `androidx.compose.animation:animation-core` | 1.7.6 | The Apache Software License, Version 2.0 |
| `androidx.compose.animation:animation-core-android` | 1.7.6 | The Apache Software License, Version 2.0 |
| `androidx.compose.foundation:foundation` | 1.7.6 | The Apache Software License, Version 2.0 |
| `androidx.compose.foundation:foundation-android` | 1.7.6 | The Apache Software License, Version 2.0 |
| `androidx.compose.foundation:foundation-layout` | 1.7.6 | The Apache Software License, Version 2.0 |
| `androidx.compose.foundation:foundation-layout-android` | 1.7.6 | The Apache Software License, Version 2.0 |
| `androidx.compose.material:material-icons-core` | 1.7.6 | The Apache Software License, Version 2.0 |
| `androidx.compose.material:material-icons-core-android` | 1.7.6 | The Apache Software License, Version 2.0 |
| `androidx.compose.material:material-ripple` | 1.7.6 | The Apache Software License, Version 2.0 |
| `androidx.compose.material:material-ripple-android` | 1.7.6 | The Apache Software License, Version 2.0 |
| `androidx.compose.material3:material3` | 1.3.1 | The Apache Software License, Version 2.0 |
| `androidx.compose.material3:material3-android` | 1.3.1 | The Apache Software License, Version 2.0 |
| `androidx.compose.runtime:runtime` | 1.7.6 | The Apache Software License, Version 2.0 |
| `androidx.compose.runtime:runtime-android` | 1.7.6 | The Apache Software License, Version 2.0 |
| `androidx.compose.runtime:runtime-saveable` | 1.7.6 | The Apache Software License, Version 2.0 |
| `androidx.compose.runtime:runtime-saveable-android` | 1.7.6 | The Apache Software License, Version 2.0 |
| `androidx.compose.ui:ui` | 1.7.6 | The Apache Software License, Version 2.0 |
| `androidx.compose.ui:ui-android` | 1.7.6 | The Apache Software License, Version 2.0 |
| `androidx.compose.ui:ui-geometry` | 1.7.6 | The Apache Software License, Version 2.0 |
| `androidx.compose.ui:ui-geometry-android` | 1.7.6 | The Apache Software License, Version 2.0 |
| `androidx.compose.ui:ui-graphics` | 1.7.6 | The Apache Software License, Version 2.0 |
| `androidx.compose.ui:ui-graphics-android` | 1.7.6 | The Apache Software License, Version 2.0 |
| `androidx.compose.ui:ui-text` | 1.7.6 | The Apache Software License, Version 2.0 |
| `androidx.compose.ui:ui-text-android` | 1.7.6 | The Apache Software License, Version 2.0 |
| `androidx.compose.ui:ui-tooling-preview` | 1.7.6 | The Apache Software License, Version 2.0 |
| `androidx.compose.ui:ui-tooling-preview-android` | 1.7.6 | The Apache Software License, Version 2.0 |
| `androidx.compose.ui:ui-unit` | 1.7.6 | The Apache Software License, Version 2.0 |
| `androidx.compose.ui:ui-unit-android` | 1.7.6 | The Apache Software License, Version 2.0 |
| `androidx.compose.ui:ui-util` | 1.7.6 | The Apache Software License, Version 2.0 |
| `androidx.compose.ui:ui-util-android` | 1.7.6 | The Apache Software License, Version 2.0 |
| `androidx.concurrent:concurrent-futures` | 1.1.0 | The Apache Software License, Version 2.0 |
| `androidx.concurrent:concurrent-futures-ktx` | 1.1.0 | The Apache Software License, Version 2.0 |
| `androidx.core:core` | 1.16.0 | The Apache Software License, Version 2.0 |
| `androidx.core:core-ktx` | 1.16.0 | The Apache Software License, Version 2.0 |
| `androidx.core:core-viewtree` | 1.0.0 | The Apache Software License, Version 2.0 |
| `androidx.customview:customview` | 1.0.0 | The Apache Software License, Version 2.0 |
| `androidx.customview:customview-poolingcontainer` | 1.0.0 | The Apache Software License, Version 2.0 |
| `androidx.emoji2:emoji2` | 1.3.0 | The Apache Software License, Version 2.0 |
| `androidx.fragment:fragment` | 1.8.9 | The Apache Software License, Version 2.0 |
| `androidx.graphics:graphics-path` | 1.0.1 | The Apache Software License, Version 2.0 |
| `androidx.health.connect:connect-client` | 1.1.0 | The Apache Software License, Version 2.0 |
| `androidx.health.connect:connect-client-external-protobuf` | 1.1.0 | BSD-3-Clause |
| `androidx.health.connect:connect-client-proto` | 1.1.0 | The Apache Software License, Version 2.0 |
| `androidx.interpolator:interpolator` | 1.0.0 | The Apache Software License, Version 2.0 |
| `androidx.lifecycle:lifecycle-common` | 2.8.7 | The Apache Software License, Version 2.0 |
| `androidx.lifecycle:lifecycle-common-java8` | 2.8.7 | The Apache Software License, Version 2.0 |
| `androidx.lifecycle:lifecycle-common-jvm` | 2.8.7 | The Apache Software License, Version 2.0 |
| `androidx.lifecycle:lifecycle-livedata` | 2.8.7 | The Apache Software License, Version 2.0 |
| `androidx.lifecycle:lifecycle-livedata-core` | 2.8.7 | The Apache Software License, Version 2.0 |
| `androidx.lifecycle:lifecycle-livedata-core-ktx` | 2.8.7 | The Apache Software License, Version 2.0 |
| `androidx.lifecycle:lifecycle-process` | 2.8.7 | The Apache Software License, Version 2.0 |
| `androidx.lifecycle:lifecycle-runtime` | 2.8.7 | The Apache Software License, Version 2.0 |
| `androidx.lifecycle:lifecycle-runtime-android` | 2.8.7 | The Apache Software License, Version 2.0 |
| `androidx.lifecycle:lifecycle-runtime-compose` | 2.8.7 | The Apache Software License, Version 2.0 |
| `androidx.lifecycle:lifecycle-runtime-compose-android` | 2.8.7 | The Apache Software License, Version 2.0 |
| `androidx.lifecycle:lifecycle-runtime-ktx` | 2.8.7 | The Apache Software License, Version 2.0 |
| `androidx.lifecycle:lifecycle-runtime-ktx-android` | 2.8.7 | The Apache Software License, Version 2.0 |
| `androidx.lifecycle:lifecycle-service` | 2.8.7 | The Apache Software License, Version 2.0 |
| `androidx.lifecycle:lifecycle-viewmodel` | 2.8.7 | The Apache Software License, Version 2.0 |
| `androidx.lifecycle:lifecycle-viewmodel-android` | 2.8.7 | The Apache Software License, Version 2.0 |
| `androidx.lifecycle:lifecycle-viewmodel-compose` | 2.8.7 | The Apache Software License, Version 2.0 |
| `androidx.lifecycle:lifecycle-viewmodel-compose-android` | 2.8.7 | The Apache Software License, Version 2.0 |
| `androidx.lifecycle:lifecycle-viewmodel-ktx` | 2.8.7 | The Apache Software License, Version 2.0 |
| `androidx.lifecycle:lifecycle-viewmodel-savedstate` | 2.8.7 | The Apache Software License, Version 2.0 |
| `androidx.loader:loader` | 1.0.0 | The Apache Software License, Version 2.0 |
| `androidx.profileinstaller:profileinstaller` | 1.3.1 | The Apache Software License, Version 2.0 |
| `androidx.room:room-common` | 2.6.1 | The Apache Software License, Version 2.0 |
| `androidx.room:room-ktx` | 2.6.1 | The Apache Software License, Version 2.0 |
| `androidx.room:room-runtime` | 2.6.1 | The Apache Software License, Version 2.0 |
| `androidx.savedstate:savedstate` | 1.2.1 | The Apache Software License, Version 2.0 |
| `androidx.savedstate:savedstate-ktx` | 1.2.1 | The Apache Software License, Version 2.0 |
| `androidx.sqlite:sqlite` | 2.4.0 | The Apache Software License, Version 2.0 |
| `androidx.sqlite:sqlite-framework` | 2.4.0 | The Apache Software License, Version 2.0 |
| `androidx.startup:startup-runtime` | 1.1.1 | The Apache Software License, Version 2.0 |
| `androidx.tracing:tracing` | 1.2.0 | The Apache Software License, Version 2.0 |
| `androidx.tracing:tracing-ktx` | 1.2.0 | The Apache Software License, Version 2.0 |
| `androidx.versionedparcelable:versionedparcelable` | 1.1.1 | The Apache Software License, Version 2.0 |
| `androidx.viewpager:viewpager` | 1.0.0 | The Apache Software License, Version 2.0 |
| `androidx.work:work-runtime` | 2.10.0 | The Apache Software License, Version 2.0 |
| `androidx.work:work-runtime-ktx` | 2.10.0 | The Apache Software License, Version 2.0 |
| `com.google.code.findbugs:jsr305` | 3.0.2 | The Apache Software License, Version 2.0 |
| `com.google.code.gson:gson` | 2.10.1 | Apache-2.0 |
| `com.google.errorprone:error_prone_annotations` | 2.11.0 | Apache 2.0 |
| `com.google.guava:failureaccess` | 1.0.1 | The Apache Software License, Version 2.0 |
| `com.google.guava:guava` | 33.8.0-android | Apache License, Version 2.0 |
| `com.google.guava:listenablefuture` | 9999.0-empty-to-avoid-conflict-with-guava | The Apache Software License, Version 2.0 |
| `com.google.j2objc:j2objc-annotations` | 1.3 | The Apache Software License, Version 2.0 |
| `com.jakewharton.timber:timber` | 5.0.1 | The Apache Software License, Version 2.0 |
| `com.squareup.okhttp3:okhttp` | 4.12.0 | The Apache Software License, Version 2.0 |
| `com.squareup.okio:okio` | 3.6.0 | The Apache Software License, Version 2.0 |
| `com.squareup.okio:okio-jvm` | 3.6.0 | The Apache Software License, Version 2.0 |
| `org.checkerframework:checker-qual` | 3.12.0 | The MIT License |
| `org.jetbrains:annotations` | 23.0.0 | The Apache Software License, Version 2.0 |
| `org.jetbrains.kotlin:kotlin-stdlib` | 2.2.10 | The Apache License, Version 2.0 |
| `org.jetbrains.kotlin:kotlin-stdlib-common` | 2.2.10 | The Apache License, Version 2.0 |
| `org.jetbrains.kotlin:kotlin-stdlib-jdk7` | 1.9.10 | The Apache License, Version 2.0 |
| `org.jetbrains.kotlin:kotlin-stdlib-jdk8` | 1.9.10 | The Apache License, Version 2.0 |
| `org.jetbrains.kotlinx:kotlinx-collections-immutable` | 0.3.8 | The Apache License, Version 2.0 |
| `org.jetbrains.kotlinx:kotlinx-collections-immutable-jvm` | 0.3.8 | The Apache License, Version 2.0 |
| `org.jetbrains.kotlinx:kotlinx-coroutines-android` | 1.10.2 | Apache-2.0 |
| `org.jetbrains.kotlinx:kotlinx-coroutines-bom` | 1.10.2 | Apache-2.0 |
| `org.jetbrains.kotlinx:kotlinx-coroutines-core` | 1.10.2 | Apache-2.0 |
| `org.jetbrains.kotlinx:kotlinx-coroutines-core-jvm` | 1.10.2 | Apache-2.0 |
| `org.jetbrains.kotlinx:kotlinx-coroutines-guava` | 1.10.2 | Apache-2.0 |
| `org.json:json` | 20260814 | Public Domain |
| `org.jspecify:jspecify` | 1.0.0 | The Apache License, Version 2.0 |
| `org.maplibre.gl:android-sdk` | 13.8.0 | BSD |
| `org.maplibre.gl:android-sdk-geojson` | 6.0.1 | The Apache Software License, Version 2.0 |
| `org.maplibre.gl:android-sdk-turf` | 6.0.1 | The Apache Software License, Version 2.0 |
| `org.maplibre.gl:maplibre-android-gestures` | 0.0.4 | BSD |

## Backend runtime

| Artifact | Version | Declared licence |
|---|---|---|
| `at.favre.lib:bcrypt` | 0.10.2 | Apache License, Version 2.0 |
| `at.favre.lib:bytes` | 1.5.0 | Apache License, Version 2.0 |
| `com.fasterxml.jackson:jackson-bom` | 2.22.4 | Apache License, Version 2.0 |
| `com.fasterxml.jackson.core:jackson-annotations` | 2.22.4 | The Apache Software License, Version 2.0 |
| `com.fasterxml.jackson.core:jackson-core` | 2.22.4 | The Apache Software License, Version 2.0 |
| `com.fasterxml.jackson.core:jackson-databind` | 2.22.4 | The Apache Software License, Version 2.0 |
| `com.fasterxml.jackson.dataformat:jackson-dataformat-toml` | 2.22.4 | The Apache Software License, Version 2.0 |
| `com.fasterxml.jackson.datatype:jackson-datatype-jsr310` | 2.15.2 | The Apache Software License, Version 2.0 |
| `com.typesafe:config` | 1.4.3 | Apache-2.0 |
| `com.zaxxer:HikariCP` | 5.1.0 | The Apache Software License, Version 2.0 |
| `io.ktor:ktor-events` | 2.3.12 | The Apache Software License, Version 2.0 |
| `io.ktor:ktor-events-jvm` | 2.3.12 | The Apache Software License, Version 2.0 |
| `io.ktor:ktor-http` | 2.3.12 | The Apache Software License, Version 2.0 |
| `io.ktor:ktor-http-cio` | 2.3.12 | The Apache Software License, Version 2.0 |
| `io.ktor:ktor-http-cio-jvm` | 2.3.12 | The Apache Software License, Version 2.0 |
| `io.ktor:ktor-http-jvm` | 2.3.12 | The Apache Software License, Version 2.0 |
| `io.ktor:ktor-io` | 2.3.12 | The Apache Software License, Version 2.0 |
| `io.ktor:ktor-io-jvm` | 2.3.12 | The Apache Software License, Version 2.0 |
| `io.ktor:ktor-network` | 2.3.12 | The Apache Software License, Version 2.0 |
| `io.ktor:ktor-network-jvm` | 2.3.12 | The Apache Software License, Version 2.0 |
| `io.ktor:ktor-serialization` | 2.3.12 | The Apache Software License, Version 2.0 |
| `io.ktor:ktor-serialization-jvm` | 2.3.12 | The Apache Software License, Version 2.0 |
| `io.ktor:ktor-server-core` | 2.3.12 | The Apache Software License, Version 2.0 |
| `io.ktor:ktor-server-core-jvm` | 2.3.12 | The Apache Software License, Version 2.0 |
| `io.ktor:ktor-server-host-common` | 2.3.12 | The Apache Software License, Version 2.0 |
| `io.ktor:ktor-server-host-common-jvm` | 2.3.12 | The Apache Software License, Version 2.0 |
| `io.ktor:ktor-server-netty-jvm` | 2.3.12 | The Apache Software License, Version 2.0 |
| `io.ktor:ktor-server-status-pages-jvm` | 2.3.12 | The Apache Software License, Version 2.0 |
| `io.ktor:ktor-utils` | 2.3.12 | The Apache Software License, Version 2.0 |
| `io.ktor:ktor-utils-jvm` | 2.3.12 | The Apache Software License, Version 2.0 |
| `io.ktor:ktor-websockets` | 2.3.12 | The Apache Software License, Version 2.0 |
| `io.ktor:ktor-websockets-jvm` | 2.3.12 | The Apache Software License, Version 2.0 |
| `io.netty:netty-buffer` | 4.1.141.Final | Apache License, Version 2.0 |
| `io.netty:netty-codec` | 4.1.141.Final | Apache License, Version 2.0 |
| `io.netty:netty-codec-http` | 4.1.141.Final | Apache License, Version 2.0 |
| `io.netty:netty-codec-http2` | 4.1.141.Final | Apache License, Version 2.0 |
| `io.netty:netty-common` | 4.1.141.Final | Apache License, Version 2.0 |
| `io.netty:netty-handler` | 4.1.141.Final | Apache License, Version 2.0 |
| `io.netty:netty-resolver` | 4.1.141.Final | Apache License, Version 2.0 |
| `io.netty:netty-transport` | 4.1.141.Final | Apache License, Version 2.0 |
| `io.netty:netty-transport-classes-epoll` | 4.1.141.Final | Apache License, Version 2.0 |
| `io.netty:netty-transport-classes-kqueue` | 4.1.141.Final | Apache License, Version 2.0 |
| `io.netty:netty-transport-native-epoll` | 4.1.141.Final | Apache License, Version 2.0 |
| `io.netty:netty-transport-native-kqueue` | 4.1.141.Final | Apache License, Version 2.0 |
| `io.netty:netty-transport-native-unix-common` | 4.1.141.Final | Apache License, Version 2.0 |
| `org.checkerframework:checker-qual` | 3.42.0 | The MIT License |
| `org.eclipse.jetty.alpn:alpn-api` | 1.1.3.v20160715 | Apache Software License - Version 2.0; Eclipse Public License - Version 1.0 |
| `org.flywaydb:flyway-core` | 10.22.0 | Apache License, Version 2.0 |
| `org.flywaydb:flyway-database-postgresql` | 10.22.0 | Apache License, Version 2.0 |
| `org.fusesource.jansi:jansi` | 2.4.1 | Apache License, Version 2.0 |
| `org.jetbrains:annotations` | 23.0.0 | The Apache Software License, Version 2.0 |
| `org.jetbrains.kotlin:kotlin-reflect` | 1.8.22 | The Apache License, Version 2.0 |
| `org.jetbrains.kotlin:kotlin-stdlib` | 2.1.0 | The Apache License, Version 2.0 |
| `org.jetbrains.kotlin:kotlin-stdlib-common` | 2.1.0 | The Apache License, Version 2.0 |
| `org.jetbrains.kotlin:kotlin-stdlib-jdk7` | 1.8.22 | The Apache License, Version 2.0 |
| `org.jetbrains.kotlin:kotlin-stdlib-jdk8` | 1.8.22 | The Apache License, Version 2.0 |
| `org.jetbrains.kotlinx:kotlinx-collections-immutable` | 0.3.8 | The Apache License, Version 2.0 |
| `org.jetbrains.kotlinx:kotlinx-collections-immutable-jvm` | 0.3.8 | The Apache License, Version 2.0 |
| `org.jetbrains.kotlinx:kotlinx-coroutines-bom` | 1.7.1 | The Apache Software License, Version 2.0 |
| `org.jetbrains.kotlinx:kotlinx-coroutines-core` | 1.7.1 | The Apache Software License, Version 2.0 |
| `org.jetbrains.kotlinx:kotlinx-coroutines-core-jvm` | 1.7.1 | The Apache Software License, Version 2.0 |
| `org.jetbrains.kotlinx:kotlinx-coroutines-jdk8` | 1.7.1 | The Apache Software License, Version 2.0 |
| `org.json:json` | 20260814 | Public Domain |
| `org.postgresql:postgresql` | 42.7.15 | BSD-2-Clause |
| `org.slf4j:slf4j-api` | 2.0.16 | MIT License |
| `org.slf4j:slf4j-simple` | 2.0.16 | MIT License |

## App unit-test runtime

| Artifact | Version | Declared licence |
|---|---|---|
| `androidx.activity:activity` | 1.9.3 | The Apache Software License, Version 2.0 |
| `androidx.activity:activity-compose` | 1.9.3 | The Apache Software License, Version 2.0 |
| `androidx.activity:activity-ktx` | 1.9.3 | The Apache Software License, Version 2.0 |
| `androidx.annotation:annotation` | 1.8.2 | The Apache Software License, Version 2.0 |
| `androidx.annotation:annotation-experimental` | 1.4.1 | The Apache Software License, Version 2.0 |
| `androidx.annotation:annotation-jvm` | 1.8.2 | The Apache Software License, Version 2.0 |
| `androidx.arch.core:core-common` | 2.2.0 | The Apache Software License, Version 2.0 |
| `androidx.arch.core:core-runtime` | 2.2.0 | The Apache Software License, Version 2.0 |
| `androidx.autofill:autofill` | 1.0.0 | The Apache Software License, Version 2.0 |
| `androidx.collection:collection` | 1.4.4 | The Apache Software License, Version 2.0 |
| `androidx.collection:collection-jvm` | 1.4.4 | The Apache Software License, Version 2.0 |
| `androidx.collection:collection-ktx` | 1.4.4 | The Apache Software License, Version 2.0 |
| `androidx.compose:compose-bom` | 2024.12.01 | The Apache Software License, Version 2.0 |
| `androidx.compose.animation:animation` | 1.7.6 | The Apache Software License, Version 2.0 |
| `androidx.compose.animation:animation-android` | 1.7.6 | The Apache Software License, Version 2.0 |
| `androidx.compose.animation:animation-core` | 1.7.6 | The Apache Software License, Version 2.0 |
| `androidx.compose.animation:animation-core-android` | 1.7.6 | The Apache Software License, Version 2.0 |
| `androidx.compose.foundation:foundation` | 1.7.6 | The Apache Software License, Version 2.0 |
| `androidx.compose.foundation:foundation-android` | 1.7.6 | The Apache Software License, Version 2.0 |
| `androidx.compose.foundation:foundation-layout` | 1.7.6 | The Apache Software License, Version 2.0 |
| `androidx.compose.foundation:foundation-layout-android` | 1.7.6 | The Apache Software License, Version 2.0 |
| `androidx.compose.material:material-icons-core` | 1.7.6 | The Apache Software License, Version 2.0 |
| `androidx.compose.material:material-icons-core-android` | 1.7.6 | The Apache Software License, Version 2.0 |
| `androidx.compose.material:material-ripple` | 1.7.6 | The Apache Software License, Version 2.0 |
| `androidx.compose.material:material-ripple-android` | 1.7.6 | The Apache Software License, Version 2.0 |
| `androidx.compose.material3:material3` | 1.3.1 | The Apache Software License, Version 2.0 |
| `androidx.compose.material3:material3-android` | 1.3.1 | The Apache Software License, Version 2.0 |
| `androidx.compose.runtime:runtime` | 1.7.6 | The Apache Software License, Version 2.0 |
| `androidx.compose.runtime:runtime-android` | 1.7.6 | The Apache Software License, Version 2.0 |
| `androidx.compose.runtime:runtime-saveable` | 1.7.6 | The Apache Software License, Version 2.0 |
| `androidx.compose.runtime:runtime-saveable-android` | 1.7.6 | The Apache Software License, Version 2.0 |
| `androidx.compose.ui:ui` | 1.7.6 | The Apache Software License, Version 2.0 |
| `androidx.compose.ui:ui-android` | 1.7.6 | The Apache Software License, Version 2.0 |
| `androidx.compose.ui:ui-geometry` | 1.7.6 | The Apache Software License, Version 2.0 |
| `androidx.compose.ui:ui-geometry-android` | 1.7.6 | The Apache Software License, Version 2.0 |
| `androidx.compose.ui:ui-graphics` | 1.7.6 | The Apache Software License, Version 2.0 |
| `androidx.compose.ui:ui-graphics-android` | 1.7.6 | The Apache Software License, Version 2.0 |
| `androidx.compose.ui:ui-test` | 1.7.6 | The Apache Software License, Version 2.0 |
| `androidx.compose.ui:ui-test-android` | 1.7.6 | The Apache Software License, Version 2.0 |
| `androidx.compose.ui:ui-test-junit4` | 1.7.6 | The Apache Software License, Version 2.0 |
| `androidx.compose.ui:ui-test-junit4-android` | 1.7.6 | The Apache Software License, Version 2.0 |
| `androidx.compose.ui:ui-test-manifest` | 1.7.6 | The Apache Software License, Version 2.0 |
| `androidx.compose.ui:ui-text` | 1.7.6 | The Apache Software License, Version 2.0 |
| `androidx.compose.ui:ui-text-android` | 1.7.6 | The Apache Software License, Version 2.0 |
| `androidx.compose.ui:ui-tooling-preview` | 1.7.6 | The Apache Software License, Version 2.0 |
| `androidx.compose.ui:ui-tooling-preview-android` | 1.7.6 | The Apache Software License, Version 2.0 |
| `androidx.compose.ui:ui-unit` | 1.7.6 | The Apache Software License, Version 2.0 |
| `androidx.compose.ui:ui-unit-android` | 1.7.6 | The Apache Software License, Version 2.0 |
| `androidx.compose.ui:ui-util` | 1.7.6 | The Apache Software License, Version 2.0 |
| `androidx.compose.ui:ui-util-android` | 1.7.6 | The Apache Software License, Version 2.0 |
| `androidx.concurrent:concurrent-futures` | 1.1.0 | The Apache Software License, Version 2.0 |
| `androidx.concurrent:concurrent-futures-ktx` | 1.1.0 | The Apache Software License, Version 2.0 |
| `androidx.core:core` | 1.16.0 | The Apache Software License, Version 2.0 |
| `androidx.core:core-ktx` | 1.16.0 | The Apache Software License, Version 2.0 |
| `androidx.core:core-viewtree` | 1.0.0 | The Apache Software License, Version 2.0 |
| `androidx.customview:customview` | 1.0.0 | The Apache Software License, Version 2.0 |
| `androidx.customview:customview-poolingcontainer` | 1.0.0 | The Apache Software License, Version 2.0 |
| `androidx.emoji2:emoji2` | 1.3.0 | The Apache Software License, Version 2.0 |
| `androidx.fragment:fragment` | 1.8.9 | The Apache Software License, Version 2.0 |
| `androidx.graphics:graphics-path` | 1.0.1 | The Apache Software License, Version 2.0 |
| `androidx.health.connect:connect-client` | 1.1.0 | The Apache Software License, Version 2.0 |
| `androidx.health.connect:connect-client-external-protobuf` | 1.1.0 | BSD-3-Clause |
| `androidx.health.connect:connect-client-proto` | 1.1.0 | The Apache Software License, Version 2.0 |
| `androidx.interpolator:interpolator` | 1.0.0 | The Apache Software License, Version 2.0 |
| `androidx.lifecycle:lifecycle-common` | 2.8.7 | The Apache Software License, Version 2.0 |
| `androidx.lifecycle:lifecycle-common-java8` | 2.8.7 | The Apache Software License, Version 2.0 |
| `androidx.lifecycle:lifecycle-common-jvm` | 2.8.7 | The Apache Software License, Version 2.0 |
| `androidx.lifecycle:lifecycle-livedata` | 2.8.7 | The Apache Software License, Version 2.0 |
| `androidx.lifecycle:lifecycle-livedata-core` | 2.8.7 | The Apache Software License, Version 2.0 |
| `androidx.lifecycle:lifecycle-livedata-core-ktx` | 2.8.7 | The Apache Software License, Version 2.0 |
| `androidx.lifecycle:lifecycle-process` | 2.8.7 | The Apache Software License, Version 2.0 |
| `androidx.lifecycle:lifecycle-runtime` | 2.8.7 | The Apache Software License, Version 2.0 |
| `androidx.lifecycle:lifecycle-runtime-android` | 2.8.7 | The Apache Software License, Version 2.0 |
| `androidx.lifecycle:lifecycle-runtime-compose` | 2.8.7 | The Apache Software License, Version 2.0 |
| `androidx.lifecycle:lifecycle-runtime-compose-android` | 2.8.7 | The Apache Software License, Version 2.0 |
| `androidx.lifecycle:lifecycle-runtime-ktx` | 2.8.7 | The Apache Software License, Version 2.0 |
| `androidx.lifecycle:lifecycle-runtime-ktx-android` | 2.8.7 | The Apache Software License, Version 2.0 |
| `androidx.lifecycle:lifecycle-service` | 2.8.7 | The Apache Software License, Version 2.0 |
| `androidx.lifecycle:lifecycle-viewmodel` | 2.8.7 | The Apache Software License, Version 2.0 |
| `androidx.lifecycle:lifecycle-viewmodel-android` | 2.8.7 | The Apache Software License, Version 2.0 |
| `androidx.lifecycle:lifecycle-viewmodel-compose` | 2.8.7 | The Apache Software License, Version 2.0 |
| `androidx.lifecycle:lifecycle-viewmodel-compose-android` | 2.8.7 | The Apache Software License, Version 2.0 |
| `androidx.lifecycle:lifecycle-viewmodel-ktx` | 2.8.7 | The Apache Software License, Version 2.0 |
| `androidx.lifecycle:lifecycle-viewmodel-savedstate` | 2.8.7 | The Apache Software License, Version 2.0 |
| `androidx.loader:loader` | 1.0.0 | The Apache Software License, Version 2.0 |
| `androidx.profileinstaller:profileinstaller` | 1.3.1 | The Apache Software License, Version 2.0 |
| `androidx.room:room-common` | 2.6.1 | The Apache Software License, Version 2.0 |
| `androidx.room:room-ktx` | 2.6.1 | The Apache Software License, Version 2.0 |
| `androidx.room:room-runtime` | 2.6.1 | The Apache Software License, Version 2.0 |
| `androidx.savedstate:savedstate` | 1.2.1 | The Apache Software License, Version 2.0 |
| `androidx.savedstate:savedstate-ktx` | 1.2.1 | The Apache Software License, Version 2.0 |
| `androidx.sqlite:sqlite` | 2.4.0 | The Apache Software License, Version 2.0 |
| `androidx.sqlite:sqlite-framework` | 2.4.0 | The Apache Software License, Version 2.0 |
| `androidx.startup:startup-runtime` | 1.1.1 | The Apache Software License, Version 2.0 |
| `androidx.test:annotation` | 1.0.1 | The Apache Software License, Version 2.0 |
| `androidx.test:core` | 1.6.1 | The Apache Software License, Version 2.0 |
| `androidx.test:monitor` | 1.7.2 | The Apache Software License, Version 2.0 |
| `androidx.test:runner` | 1.5.0 | The Apache Software License, Version 2.0 |
| `androidx.test.espresso:espresso-core` | 3.5.0 | The Apache Software License, Version 2.0 |
| `androidx.test.espresso:espresso-idling-resource` | 3.6.1 | The Apache Software License, Version 2.0 |
| `androidx.test.ext:junit` | 1.1.5 | The Apache Software License, Version 2.0 |
| `androidx.test.services:storage` | 1.4.2 | The Apache Software License, Version 2.0 |
| `androidx.tracing:tracing` | 1.2.0 | The Apache Software License, Version 2.0 |
| `androidx.tracing:tracing-ktx` | 1.2.0 | The Apache Software License, Version 2.0 |
| `androidx.versionedparcelable:versionedparcelable` | 1.1.1 | The Apache Software License, Version 2.0 |
| `androidx.viewpager:viewpager` | 1.0.0 | The Apache Software License, Version 2.0 |
| `androidx.work:work-runtime` | 2.10.0 | The Apache Software License, Version 2.0 |
| `androidx.work:work-runtime-ktx` | 2.10.0 | The Apache Software License, Version 2.0 |
| `androidx.work:work-testing` | 2.10.0 | The Apache Software License, Version 2.0 |
| `com.almworks.sqlite4java:sqlite4java` | 1.0.392 | The Apache Software License, Version 2.0 |
| `com.google.auto.value:auto-value-annotations` | 1.11.0 | Apache 2.0 |
| `com.google.code.findbugs:jsr305` | 3.0.2 | The Apache Software License, Version 2.0 |
| `com.google.code.gson:gson` | 2.10.1 | Apache-2.0 |
| `com.google.errorprone:error_prone_annotation` | 2.34.0 | Apache 2.0 |
| `com.google.errorprone:error_prone_annotations` | 2.28.0 | Apache 2.0 |
| `com.google.guava:failureaccess` | 1.0.2 | The Apache Software License, Version 2.0 |
| `com.google.guava:guava` | 33.3.1-jre | Apache License, Version 2.0 |
| `com.google.guava:listenablefuture` | 9999.0-empty-to-avoid-conflict-with-guava | The Apache Software License, Version 2.0 |
| `com.google.j2objc:j2objc-annotations` | 3.0.0 | Apache License, Version 2.0 |
| `com.google.testparameterinjector:test-parameter-injector` | 1.18 | The Apache Software License, Version 2.0 |
| `com.ibm.icu:icu4j` | 75.1 | Unicode-3.0 |
| `com.jakewharton.timber:timber` | 5.0.1 | The Apache Software License, Version 2.0 |
| `com.squareup:javawriter` | 2.1.1 | Apache 2.0 |
| `com.squareup.okhttp3:mockwebserver` | 4.12.0 | The Apache Software License, Version 2.0 |
| `com.squareup.okhttp3:okhttp` | 4.12.0 | The Apache Software License, Version 2.0 |
| `com.squareup.okio:okio` | 3.6.0 | The Apache Software License, Version 2.0 |
| `com.squareup.okio:okio-jvm` | 3.6.0 | The Apache Software License, Version 2.0 |
| `javax.annotation:javax.annotation-api` | 1.3.2 | CDDL + GPLv2 with classpath exception |
| `javax.inject:javax.inject` | 1 | The Apache Software License, Version 2.0 |
| `junit:junit` | 4.13.2 | Eclipse Public License 1.0 |
| `org.bouncycastle:bcprov-jdk18on` | 1.78.1 | Bouncy Castle Licence |
| `org.checkerframework:checker-qual` | 3.43.0 | The MIT License |
| `org.conscrypt:conscrypt-openjdk-uber` | 2.5.2 | Apache 2 |
| `org.hamcrest:hamcrest-core` | 1.3 | New BSD License |
| `org.hamcrest:hamcrest-integration` | 1.3 | New BSD License |
| `org.hamcrest:hamcrest-library` | 1.3 | New BSD License |
| `org.jetbrains:annotations` | 23.0.0 | The Apache Software License, Version 2.0 |
| `org.jetbrains.kotlin:kotlin-stdlib` | 2.2.10 | The Apache License, Version 2.0 |
| `org.jetbrains.kotlin:kotlin-stdlib-common` | 2.2.10 | The Apache License, Version 2.0 |
| `org.jetbrains.kotlin:kotlin-stdlib-jdk7` | 1.9.10 | The Apache License, Version 2.0 |
| `org.jetbrains.kotlin:kotlin-stdlib-jdk8` | 1.9.10 | The Apache License, Version 2.0 |
| `org.jetbrains.kotlinx:kotlinx-collections-immutable` | 0.3.8 | The Apache License, Version 2.0 |
| `org.jetbrains.kotlinx:kotlinx-collections-immutable-jvm` | 0.3.8 | The Apache License, Version 2.0 |
| `org.jetbrains.kotlinx:kotlinx-coroutines-android` | 1.10.2 | Apache-2.0 |
| `org.jetbrains.kotlinx:kotlinx-coroutines-bom` | 1.10.2 | Apache-2.0 |
| `org.jetbrains.kotlinx:kotlinx-coroutines-core` | 1.10.2 | Apache-2.0 |
| `org.jetbrains.kotlinx:kotlinx-coroutines-core-jvm` | 1.10.2 | Apache-2.0 |
| `org.jetbrains.kotlinx:kotlinx-coroutines-guava` | 1.10.2 | Apache-2.0 |
| `org.jetbrains.kotlinx:kotlinx-coroutines-test` | 1.10.2 | Apache-2.0 |
| `org.jetbrains.kotlinx:kotlinx-coroutines-test-jvm` | 1.10.2 | Apache-2.0 |
| `org.json:json` | 20260814 | Public Domain |
| `org.jspecify:jspecify` | 1.0.0 | The Apache License, Version 2.0 |
| `org.maplibre.gl:android-sdk` | 13.8.0 | BSD |
| `org.maplibre.gl:android-sdk-geojson` | 6.0.1 | The Apache Software License, Version 2.0 |
| `org.maplibre.gl:android-sdk-turf` | 6.0.1 | The Apache Software License, Version 2.0 |
| `org.maplibre.gl:maplibre-android-gestures` | 0.0.4 | BSD |
| `org.ow2.asm:asm` | 9.7.1 | BSD-3-Clause |
| `org.ow2.asm:asm-analysis` | 9.7.1 | BSD-3-Clause |
| `org.ow2.asm:asm-commons` | 9.7.1 | BSD-3-Clause |
| `org.ow2.asm:asm-tree` | 9.7.1 | BSD-3-Clause |
| `org.ow2.asm:asm-util` | 9.7.1 | BSD-3-Clause |
| `org.robolectric:annotations` | 4.14.1 | The MIT License |
| `org.robolectric:junit` | 4.14.1 | The MIT License |
| `org.robolectric:nativeruntime` | 4.14.1 | The MIT License |
| `org.robolectric:nativeruntime-dist-compat` | 1.0.16 | Apache 2.0 |
| `org.robolectric:pluginapi` | 4.14.1 | The MIT License |
| `org.robolectric:plugins-maven-dependency-resolver` | 4.14.1 | The MIT License |
| `org.robolectric:resources` | 4.14.1 | The MIT License |
| `org.robolectric:robolectric` | 4.14.1 | The MIT License |
| `org.robolectric:sandbox` | 4.14.1 | The MIT License |
| `org.robolectric:shadowapi` | 4.14.1 | The MIT License |
| `org.robolectric:shadows-framework` | 4.14.1 | The MIT License |
| `org.robolectric:utils` | 4.14.1 | The MIT License |
| `org.robolectric:utils-reflector` | 4.14.1 | The MIT License |
| `org.yaml:snakeyaml` | 2.3 | Apache License, Version 2.0 |

## Backend test runtime

| Artifact | Version | Declared licence |
|---|---|---|
| `at.favre.lib:bcrypt` | 0.10.2 | Apache License, Version 2.0 |
| `at.favre.lib:bytes` | 1.5.0 | Apache License, Version 2.0 |
| `com.fasterxml.jackson:jackson-bom` | 2.22.4 | Apache License, Version 2.0 |
| `com.fasterxml.jackson.core:jackson-annotations` | 2.22.4 | The Apache Software License, Version 2.0 |
| `com.fasterxml.jackson.core:jackson-core` | 2.22.4 | The Apache Software License, Version 2.0 |
| `com.fasterxml.jackson.core:jackson-databind` | 2.22.4 | The Apache Software License, Version 2.0 |
| `com.fasterxml.jackson.dataformat:jackson-dataformat-toml` | 2.22.4 | The Apache Software License, Version 2.0 |
| `com.fasterxml.jackson.datatype:jackson-datatype-jsr310` | 2.15.2 | The Apache Software License, Version 2.0 |
| `com.typesafe:config` | 1.4.3 | Apache-2.0 |
| `com.zaxxer:HikariCP` | 5.1.0 | The Apache Software License, Version 2.0 |
| `io.ktor:ktor-events` | 2.3.12 | The Apache Software License, Version 2.0 |
| `io.ktor:ktor-events-jvm` | 2.3.12 | The Apache Software License, Version 2.0 |
| `io.ktor:ktor-http` | 2.3.12 | The Apache Software License, Version 2.0 |
| `io.ktor:ktor-http-cio` | 2.3.12 | The Apache Software License, Version 2.0 |
| `io.ktor:ktor-http-cio-jvm` | 2.3.12 | The Apache Software License, Version 2.0 |
| `io.ktor:ktor-http-jvm` | 2.3.12 | The Apache Software License, Version 2.0 |
| `io.ktor:ktor-io` | 2.3.12 | The Apache Software License, Version 2.0 |
| `io.ktor:ktor-io-jvm` | 2.3.12 | The Apache Software License, Version 2.0 |
| `io.ktor:ktor-network` | 2.3.12 | The Apache Software License, Version 2.0 |
| `io.ktor:ktor-network-jvm` | 2.3.12 | The Apache Software License, Version 2.0 |
| `io.ktor:ktor-serialization` | 2.3.12 | The Apache Software License, Version 2.0 |
| `io.ktor:ktor-serialization-jvm` | 2.3.12 | The Apache Software License, Version 2.0 |
| `io.ktor:ktor-server-core` | 2.3.12 | The Apache Software License, Version 2.0 |
| `io.ktor:ktor-server-core-jvm` | 2.3.12 | The Apache Software License, Version 2.0 |
| `io.ktor:ktor-server-host-common` | 2.3.12 | The Apache Software License, Version 2.0 |
| `io.ktor:ktor-server-host-common-jvm` | 2.3.12 | The Apache Software License, Version 2.0 |
| `io.ktor:ktor-server-netty-jvm` | 2.3.12 | The Apache Software License, Version 2.0 |
| `io.ktor:ktor-server-status-pages-jvm` | 2.3.12 | The Apache Software License, Version 2.0 |
| `io.ktor:ktor-utils` | 2.3.12 | The Apache Software License, Version 2.0 |
| `io.ktor:ktor-utils-jvm` | 2.3.12 | The Apache Software License, Version 2.0 |
| `io.ktor:ktor-websockets` | 2.3.12 | The Apache Software License, Version 2.0 |
| `io.ktor:ktor-websockets-jvm` | 2.3.12 | The Apache Software License, Version 2.0 |
| `io.netty:netty-buffer` | 4.1.141.Final | Apache License, Version 2.0 |
| `io.netty:netty-codec` | 4.1.141.Final | Apache License, Version 2.0 |
| `io.netty:netty-codec-http` | 4.1.141.Final | Apache License, Version 2.0 |
| `io.netty:netty-codec-http2` | 4.1.141.Final | Apache License, Version 2.0 |
| `io.netty:netty-common` | 4.1.141.Final | Apache License, Version 2.0 |
| `io.netty:netty-handler` | 4.1.141.Final | Apache License, Version 2.0 |
| `io.netty:netty-resolver` | 4.1.141.Final | Apache License, Version 2.0 |
| `io.netty:netty-transport` | 4.1.141.Final | Apache License, Version 2.0 |
| `io.netty:netty-transport-classes-epoll` | 4.1.141.Final | Apache License, Version 2.0 |
| `io.netty:netty-transport-classes-kqueue` | 4.1.141.Final | Apache License, Version 2.0 |
| `io.netty:netty-transport-native-epoll` | 4.1.141.Final | Apache License, Version 2.0 |
| `io.netty:netty-transport-native-kqueue` | 4.1.141.Final | Apache License, Version 2.0 |
| `io.netty:netty-transport-native-unix-common` | 4.1.141.Final | Apache License, Version 2.0 |
| `junit:junit` | 4.13.2 | Eclipse Public License 1.0 |
| `org.checkerframework:checker-qual` | 3.42.0 | The MIT License |
| `org.eclipse.jetty.alpn:alpn-api` | 1.1.3.v20160715 | Apache Software License - Version 2.0; Eclipse Public License - Version 1.0 |
| `org.flywaydb:flyway-core` | 10.22.0 | Apache License, Version 2.0 |
| `org.flywaydb:flyway-database-postgresql` | 10.22.0 | Apache License, Version 2.0 |
| `org.fusesource.jansi:jansi` | 2.4.1 | Apache License, Version 2.0 |
| `org.hamcrest:hamcrest-core` | 1.3 | New BSD License |
| `org.jetbrains:annotations` | 23.0.0 | The Apache Software License, Version 2.0 |
| `org.jetbrains.kotlin:kotlin-reflect` | 1.8.22 | The Apache License, Version 2.0 |
| `org.jetbrains.kotlin:kotlin-stdlib` | 2.1.0 | The Apache License, Version 2.0 |
| `org.jetbrains.kotlin:kotlin-stdlib-common` | 2.1.0 | The Apache License, Version 2.0 |
| `org.jetbrains.kotlin:kotlin-stdlib-jdk7` | 1.8.22 | The Apache License, Version 2.0 |
| `org.jetbrains.kotlin:kotlin-stdlib-jdk8` | 1.8.22 | The Apache License, Version 2.0 |
| `org.jetbrains.kotlinx:kotlinx-collections-immutable` | 0.3.8 | The Apache License, Version 2.0 |
| `org.jetbrains.kotlinx:kotlinx-collections-immutable-jvm` | 0.3.8 | The Apache License, Version 2.0 |
| `org.jetbrains.kotlinx:kotlinx-coroutines-bom` | 1.7.1 | The Apache Software License, Version 2.0 |
| `org.jetbrains.kotlinx:kotlinx-coroutines-core` | 1.7.1 | The Apache Software License, Version 2.0 |
| `org.jetbrains.kotlinx:kotlinx-coroutines-core-jvm` | 1.7.1 | The Apache Software License, Version 2.0 |
| `org.jetbrains.kotlinx:kotlinx-coroutines-jdk8` | 1.7.1 | The Apache Software License, Version 2.0 |
| `org.json:json` | 20260814 | Public Domain |
| `org.postgresql:postgresql` | 42.7.15 | BSD-2-Clause |
| `org.slf4j:slf4j-api` | 2.0.16 | MIT License |
| `org.slf4j:slf4j-simple` | 2.0.16 | MIT License |


Versions of netty, PostgreSQL JDBC, Jackson, Flyway, org.json and guava were updated after the FEAT-005 vulnerability scan; the licences are unchanged for these upgrades (re-check org.json on every change, as above).
