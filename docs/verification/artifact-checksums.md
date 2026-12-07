# APK artifact checksums

Built from branch `product/integration` with the `app/` source of commit `e7853de` (the review follow-up; later commits change only documentation, `docs/`, the portal and verification records). The APK files are git-ignored and are not committed; rebuild them with the command below and compare.

Rebuild:

```sh
source /projects/sandbox/.tc/env.sh   # or any JDK 17 + Android SDK 36 environment
./gradlew --no-daemon :app:assembleDebug :app:assembleRelease
sha256sum app/build/outputs/apk/debug/*.apk app/build/outputs/apk/release/*.apk \
  app/build/outputs/apk/androidTest/debug/*.apk
```

APKs are not reproducible byte for byte across machines (zip ordering, tool versions), so hashes change between builds. Record the hash of the exact file you install. Debug and androidTest APKs are debug-signed by the shared Android debug key. Release APKs are unsigned and must not be distributed (OI-115, issue #8).

Built on 2026-12-07T18:39Z, JDK 17.0.2, AGP 8.13.1, build-tools 36, versionName 0.2.0-independent.

## SHA-256

| Variant | File | Bytes | SHA-256 |
|---|---|---|---|
| universal | `app-universal-debug.apk` | 84938211 | `3808549ea5f26be172dde80b19a3267aacf33853721c3d183cb4372837022120` |
| arm64-v8a | `app-arm64-v8a-debug.apk` | 48126499 | `9bf9dfcc8c17712c9b138954a1c822043516872f93d5d5ec48a7a33a19784dd9` |
| armeabi-v7a | `app-armeabi-v7a-debug.apk` | 44700879 | `1790221e6b59d08ff02b3908d59f09a16783804815f345e3fba2e4d8b2a1f092` |
| x86_64 | `app-x86_64-debug.apk` | 48712709 | `e06ed07d0e9436f9e80b605335249a9fdc26ef08f8dfd2e828fdc4bc7b7f7924` |
| universal | `app-universal-release-unsigned.apk` | 77478958 | `fe749ff4563a4d7973bdcabf6fedc2860dafe3f666577d624d6e5b7250430eb9` |
| arm64-v8a | `app-arm64-v8a-release-unsigned.apk` | 40667246 | `f75dc51905e9829927f6b08dbabbe8a284dda4e2c7d046a72e380e3c0b497adb` |
| armeabi-v7a | `app-armeabi-v7a-release-unsigned.apk` | 37241626 | `6cba9389c0ca1e1bef248d7588ac7cf18c38e124e9b613dcffe719d54bfa4c23` |
| x86_64 | `app-x86_64-release-unsigned.apk` | 41253456 | `5ec627c1709c5dbce0f15117ecc5f7164c03513f08e5a740eb74ee6763043fb8` |
| debug-androidTest | `app-debug-androidTest.apk` | 2237630 | `e881b268405d22ec458b5576bae030dd15c90d3b1828f874e2fbd8e2e00df4ff` |
