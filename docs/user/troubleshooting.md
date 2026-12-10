# Troubleshooting guide

Two parts: problems you may meet when using the app, and problems when building or running the project. Behaviour on real devices is unverified (see `docs/verification/acceptance-status.md`), so some entries describe what the code is designed to do. If a fix does not work, record the device, Android version, app revision and the steps, and add it to the matching GitHub issue.

## Using the app

| Symptom | Likely cause | What to do |
|---|---|---|
| Recording does not start | Location permission denied, or location switched off | Grant precise location in Android settings for the app and switch location on. The app shows a message instead of starting silently |
| Recording stops when the screen is off | Battery optimisation kills the service on some phones | Allow the app to run unrestricted in battery settings. The notification should stay visible. Report the phone model |
| No notification during recording | Notification permission denied (Android 13 and later) | Allow notifications for the app. Recording still works but is easier to lose |
| No GPS fix, distance stays at 0 | Indoors, or poor sky view. Points with accuracy worse than 50 m or stale timestamps are rejected | Move outdoors and wait. Indoor sports are recorded without distance |
| Distance looks too low or too high | Points rejected by the quality gate, or auto-pause enabled | Turn auto-pause off to compare. Algorithms are documented in `docs/algorithms/activity-calculations.md`. Not field calibrated (OI-110) |
| "Recording was interrupted and can continue" appears | The app or phone restarted mid-recording | Choose to continue or stop and save. The gap is marked as a pause. Corrupt checkpoints are set aside and reported |
| The app lost a recording | The recording had fewer than two accepted points, or the process was force-stopped | Android does not restart force-stopped apps. Report with steps |
| Map is blank | Online tiles are off (default), or no network | The track still draws on an offline background. To see street tiles turn on Online map tiles in You and accept the privacy trade-off |
| Map shows no attribution or tiles are refused | Tile provider limits | The default public OpenStreetMap server restricts heavy use. Choose your own provider before regular use (OI-106) |
| Sensor list is empty after Scan | Sensor asleep or already connected to another device, Bluetooth off, permission denied | Wake the sensor, close other apps that hold the connection, allow Nearby devices permission, scan again |
| Sensor connects but no values | Sensor does not offer the standard service, or no recording is active | Values are stored only during recording. Check the sensor supports the standard Heart Rate, Cycling Speed and Cadence, Cycling Power or Running Speed and Cadence services |
| Sensor drops during a long recording | Phone sleeping Bluetooth, weak battery | The client retries a limited number of times. Reconnect from You, Sensors. Collection ends if Android kills the app process (OI-112) |
| Import says the file is invalid | Malformed XML or FIT, file over 30 MB, unsupported content | Read the message, which names the first problem. Try re-exporting from the source. FIT support is a subset (ADR 0011) |
| Imported activity has no heart rate or laps | The format or file lacks them | GPX has no laps. TCX laps need calories. Laps and calories of imports are not stored (OI-133) |
| Health Connect export unavailable | Health Connect not installed or permission denied | Install or update Health Connect, then export from the activity detail and grant exercise, distance and heart-rate write access |
| Sync sign-in fails | Wrong address, server unreachable, wrong password, plain http | Use https. Release builds refuse http addresses. Debug builds accept http only to localhost, loopback and private network addresses (10.x, 172.16 to 31.x, 192.168.x). Check `GET /health/ready` on the server |
| Sync says "rate limited" | Too many requests from one address | Wait for the `Retry-After` period |
| Activities do not appear on the second device | Sync disabled on one device, or the worker has not run | Press Sync now. WorkManager runs when the network is available, and Android may delay it in Doze mode |
| Backup restore fails | Wrong passphrase or damaged file | Passphrases cannot be recovered. Use the right file. Restore does not delete existing data |
| Forgotten backup passphrase | By design no recovery exists | Export a fresh backup from a working install |

## Building and testing the project

| Symptom | Cause | Fix |
|---|---|---|
| Gradle fails with an unsupported class file or Java error | The default JDK is newer than 17 | Use JDK 17. In the project sandbox: `source /projects/sandbox/.tc/env.sh` |
| `SDK location not found` | `local.properties` is missing | Create it with `sdk.dir=<path to Android SDK>`. The file is git-ignored |
| Robolectric tests fail with `FileNotFoundException` under `.m2` | Robolectric tried to download into a read-only home | The project resolves the jars through Gradle into `app/build/robolectric-deps` (see `docs/testing/testing-guide.md`). Run the documented Gradle command, not an IDE runner without that configuration |
| Compose tests run out of memory | Default test heap too small | `app/build.gradle` sets 3 GB. Keep it |
| Backend tests are skipped or fail to connect | No PostgreSQL configured | Start a throwaway server with `scripts/test-postgres.sh` in the same shell and export the variables it prints (`docs/operations/backend-development.md`) |
| PostgreSQL refuses to start as root | PostgreSQL does not run as root | The script uses `runuser` with `PG_RUN_AS` (default `ecs-user`). Create that user or set another |
| Emulator does not boot or is extremely slow | No hardware acceleration (`/dev/kvm` missing) | Use a physical device. Software emulation is not a supported acceptance route (OI-102) |
| `assembleRelease` output is `app-release-unsigned.apk` | No signing configuration | Expected. Release signing needs owner-held keys (OI-115) |
| Diagrams are not re-rendered | No Mermaid CLI | Run `tools/render_diagrams.sh` (needs Node and network for the first install) |
| Portal has stale content | Portal not regenerated | `python3 tools/generate_portal.py` |
| `docker compose up` fails | Never executed by the project | Report the error; see OI-126 |
