# APK artifact checksums

Built from branch `product/integration`. The `app/` sources are those of commit `64fa4b6` (FEAT-007); commit `17f9f08` after it changes only the Robolectric test jar configuration and the dependency verification metadata, which do not enter any APK. The APK files are git-ignored and are not committed; rebuild them with the command below and compare.

Rebuild:

```sh
source /projects/sandbox/.tc/env.sh   # or any JDK 17 + Android SDK 36 environment
./gradlew --no-daemon :app:assembleDebug :app:assembleRelease :app:assembleDebugAndroidTest
scripts/check-release-r8.sh
sha256sum app/build/outputs/apk/debug/*.apk app/build/outputs/apk/release/*.apk \
  app/build/outputs/apk/androidTest/debug/*.apk
```

APKs are not reproducible byte for byte across builds (zip ordering, R8 and tool versions). Two release builds of the same source in this session gave different hashes. Record the hash of the exact file you install. Debug and androidTest APKs are signed with the shared Android debug key. Release APKs are minified with R8 and resource shrinking and are **unsigned**: they cannot be installed until the owner signs them, and must not be distributed (OI-115, issue #8).

Built on 2026-12-08 (UTC; debug 02:15Z, release 02:44Z, androidTest 01:42Z), JDK 17.0.2, AGP 8.13.1, build-tools 36, versionName `0.2.0-independent`, versionCode 1.

## Which file to install

| Purpose | Path in the build tree |
|---|---|
| Installable debug APK for any phone | `app/build/outputs/apk/debug/app-universal-debug.apk` |
| Smaller debug APK for a typical 64-bit phone | `app/build/outputs/apk/debug/app-arm64-v8a-debug.apk` |
| Unsigned minified release (sign before use) | `app/build/outputs/apk/release/app-universal-release-unsigned.apk` |
| Instrumented tests | `app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk` |

## SHA-256

| Variant | File | Bytes | SHA-256 |
|---|---|---|---|
| universal | `app-universal-debug.apk` | 85676209 | `e93afe91cde82421a29c65cb7cdc0d9308c611a80c58a4f5cfa3d48f8d8c4425` |
| arm64-v8a | `app-arm64-v8a-debug.apk` | 48864497 | `8eb6822a66a05c5e327f3d24a31c92768a8523b9f6537cda498d34070372331c` |
| armeabi-v7a | `app-armeabi-v7a-debug.apk` | 45438877 | `b57ae83532a791d154010b3adf7ef1d3035f1834aa42f5885684bc716c2b3291` |
| x86_64 | `app-x86_64-debug.apk` | 49450707 | `c13cd78a70e102d7e1b53a17a123c936445798d06734f017027ba96f5e2be648` |
| universal | `app-universal-release-unsigned.apk` | 53587393 | `4a603f8037f7855f51ce3fdc7f9996c948593e465377f7deeb6238c876390a2f` |
| arm64-v8a | `app-arm64-v8a-release-unsigned.apk` | 16775681 | `218e3b1b8aae8bff7daf23e563baf172ac7adf8f4809349c2c675e3dbce64b8a` |
| armeabi-v7a | `app-armeabi-v7a-release-unsigned.apk` | 13350061 | `6d89557e685ee500993bd505b739fba606ba4b71f133f3e933fe88b087793932` |
| x86_64 | `app-x86_64-release-unsigned.apk` | 17361891 | `5c449e1ed317b0952fb045f96e0703603ac9a303bcc64c909de3846866f345cb` |
| debug-androidTest | `app-debug-androidTest.apk` | 2260745 | `cabc9fd99b9355b731a2996a0edbc5536f6d84e4cd3e71af0b1f9ee9eed28077` |

The earlier table (2026-12-07, commit `e7853de`, release not minified, universal release 77478958 bytes) is superseded. The minified universal release is about 31% smaller than that build.
