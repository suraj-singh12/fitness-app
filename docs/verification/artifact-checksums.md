# APK artifact checksums

Built from branch `product/integration` at commit `a7878d60ae54a92059df58c76dfa5081e3d29574` (working tree carried the FEAT-007 documentation changes; APKs depend on `app/` source, which FEAT-007 did not change). The APK files are git-ignored and are not committed; rebuild them with the command below and compare.

Rebuild:

```sh
source /projects/sandbox/.tc/env.sh   # or any JDK 17 + Android SDK 36 environment
./gradlew --no-daemon :app:assembleDebug :app:assembleRelease
sha256sum app/build/outputs/apk/debug/*.apk app/build/outputs/apk/release/*.apk \
  app/build/outputs/apk/androidTest/debug/*.apk
```

APKs are not reproducible byte for byte across machines (zip ordering, tool versions), so hashes change between builds. Record the hash of the exact file you install. Debug and androidTest APKs are debug-signed by the shared Android debug key. Release APKs are unsigned and must not be distributed (OI-115, issue #8).

Built on 2026-12-07T18:18:12Z, JDK 17.0.2, AGP 8.13.1, build-tools 36, versionName 0.2.0-independent.

## SHA-256

| Variant | File | Bytes | SHA-256 |
|---|---|---|---|
| universal | `app-universal-debug.apk` | 84096989 | `c0d3f0be1f6e67e2e95a8f0e2992aff0650c37273964cd84a40bee735b5d419b` |
| arm64-v8a | `app-arm64-v8a-debug.apk` | 47285277 | `8f2e9d47244c7e3056d94a296947c464662f64b6c68a1ed297612839e5a6c712` |
| armeabi-v7a | `app-armeabi-v7a-debug.apk` | 43859657 | `311cd52b61b78f12fe644adebd29808acad5a64be01517f10ba6636ba4c01c29` |
| x86_64 | `app-x86_64-debug.apk` | 47871487 | `cb0172482b93e17b0b75e4ae332eecfaa4e12dcbcd615c6176da8998a849771c` |
| universal | `app-universal-release-unsigned.apk` | 77462574 | `7a49baa29260e01aed4fb29b96f41a25ed5ba12597a712c9ccd6d4216f2d2f5e` |
| arm64-v8a | `app-arm64-v8a-release-unsigned.apk` | 40650862 | `1156fcbc2147c0a33c137f8fd4e71e7acd5874465ec8178d772eefb4f5f9c639` |
| armeabi-v7a | `app-armeabi-v7a-release-unsigned.apk` | 37225242 | `4fbf37ae23a1bb4a3c20ea094927fe92f7ed893ccd840be3c8dc5e97f05c9a00` |
| x86_64 | `app-x86_64-release-unsigned.apk` | 41237072 | `c239dc1b8f8d4ad7ecce2ddfa586865a18f0db18f955247126e1d5d64eb981a3` |
| debug-androidTest | `app-debug-androidTest.apk` | 2237630 | `e881b268405d22ec458b5576bae030dd15c90d3b1828f874e2fbd8e2e00df4ff` |
