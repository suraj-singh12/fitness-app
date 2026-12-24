# Recovered Fitness · commands

[Owner guide](README.md) · [Tracker](../RECOVERY_STATE.md)

| Repository root | Purpose |
|---|---|
| `git rev-parse HEAD` | Record the tested revision |
| `./gradlew --no-daemon :core-recording:test` | Check recording logic |
| `./gradlew --no-daemon :app:testDebugUnitTest` | Run Android unit tests |
| `./gradlew --no-daemon :app:assembleDebug` | Build a local debug APK |

Use a complete checkout, Java 17 and Android SDK 36. [Full verification command](../docs/development/build-and-development.md)
