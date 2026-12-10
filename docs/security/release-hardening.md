# Release hardening: R8, repositories and dependency verification

## R8 (minification and resource shrinking)

`app/build.gradle` sets `minifyEnabled true` and `shrinkResources true` for `release`. Rules are in `app/proguard-rules.pro` on top of `proguard-android-optimize.txt`.

What the app uses, and therefore what needs keep rules:

| Area | Used by the app | Rule needed |
|---|---|---|
| Room | Not used. `SQLiteOpenHelper` with explicit SQL (`SchemaMigrations`) | None. Column and table names are strings, not reflected members |
| kotlinx.serialization | Not used. JSON goes through `org.json` | None |
| OkHttp, Ktor client | Not used in the app. `HttpSyncTransport` uses `HttpURLConnection`. Ktor and Netty are backend only | None |
| WorkManager | `SyncWorker` is created by name from stored work specs. `RecordingWorker` is not a WorkManager worker (a plain persistence thread class) and has no keep rule | Keep the `(Context, WorkerParameters)` constructors of `ListenableWorker` subclasses (`-keep ... extends androidx.work.ListenableWorker`). WorkManager's own consumer rules keep its internals (`WorkDatabase_Impl` is checked below) |
| Manifest components | `RecoveredFitnessApplication`, `AppActivity`, `RecordingService` | AAPT2 generates keep rules from the manifest |
| MapLibre, Health Connect, Compose, AndroidX | Ship consumer rules | None added |
| FileProvider | Class from AndroidX | Manifest rule |

Stack traces: `SourceFile` and `LineNumberTable` are kept, and the source file name is renamed. Keep `app/build/outputs/mapping/release/mapping.txt` with every distributed build (it is not committed; 36 MB).

### What was checked

- `./gradlew :app:assembleRelease` succeeds with R8 on (per-ABI and universal unsigned APKs). The universal APK was 53 MB; the per-ABI APKs are 13 to 17 MB.
- `scripts/check-release-r8.sh` reads `mapping.txt` and fails when the application class, `AppActivity`, `RecordingService`, `SyncWorker` or `androidx.work.impl.WorkDatabase_Impl` were renamed or removed. It also reports that an internal class (`TokenVault`) is obfuscated, which shows obfuscation is active.
- `:app:lintRelease` passes on the minified variant.
- Debug unit tests (Robolectric) run unminified. Release minification is not exercised by them.

### Not verified

No minified build has been installed or run on a device (no device or emulator is available here, OI-146). Runtime checks that remain: start-up, record and finalize an activity, a sync run through WorkManager after the app was killed, map rendering, Health Connect permission screen, FileProvider share. A crash from a missing keep rule would show up in those. If one does, add the narrowest rule and a line to the check script.

## Repositories

`settings.gradle` declares `google()`, `mavenCentral()` and, for plugins only, `gradlePluginPortal()`. The `maven.aliyun.com` mirror was removed (OI-145), `FAIL_ON_PROJECT_REPOS` stays on, and no project declares its own repository. There is no `mavenLocal()`. The Gradle distribution is `services.gradle.org` with `validateDistributionUrl` and `distributionSha256Sum` (8.13).

## Version pinning and dependency verification

All versions are exact (no `+` or ranges). `gradle/verification-metadata.xml` holds SHA-256 checksums for every artifact the build resolves (634 components): app and backend dependencies, Robolectric's android-all jars, plugins and Gradle plugin classpaths. Signatures are not verified (`verify-signatures` false) because most coordinates have no published key set; checksums pin the content that was reviewed.

Verified from an empty Gradle user home: the full test command, `assembleDebug`, `assembleRelease`, `assembleDebugAndroidTest`, `lintRelease` and the backend build all resolve with verification on.

Updating a dependency:

```
./gradlew --write-verification-metadata sha256 :app:assembleDebug :app:assembleRelease :app:assembleDebugAndroidTest \
  :app:lintRelease :app:lintDebug :app:compileDebugUnitTestKotlin :app:prepareRobolectricAndroidAll \
  :reference-server:build :backend:build :benchmarks:build -x :backend:test
```
Use an empty `GRADLE_USER_HOME` so cached build-script artifacts are re-resolved, review `git diff gradle/verification-metadata.xml`, then run the full test command. Delete `gradle/verification-metadata.dryrun.xml` if Gradle leaves one.

## Credentials and proprietary material

History scan (gitleaks 8.30.1, 38 commits): no secrets. No keystore, APK or XAPK was ever added. The release APK is unsigned; signing keys come from the owner outside Git (OI-115).
