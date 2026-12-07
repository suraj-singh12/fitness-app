# User manual

Recovered Fitness is an offline-first Android app for recording and analysing activities. This manual describes what the app does at the revision named in `docs/verification/final-verification.md`.

Status note: the app has been verified by automated tests only. It has not yet been run on a physical Android device by the project team (see `docs/verification/acceptance-status.md`). Screens, permission dialogs and sensor behaviour on your device may differ from what is described here. Report differences using the troubleshooting guide.

Requirements: Android 12L (API 32) or newer. A GPS-capable phone for outdoor recording. Optional: a Bluetooth Low Energy heart-rate strap or cycling sensor, Health Connect, and an owner-run sync server.

## 1. Installing

The project publishes no store release. A debug build can be installed from `app/build/outputs/apk/debug/app-universal-debug.apk`, or an ABI specific APK from the same folder, after you build it (`docs/development/build-and-development.md`). The release APK is unsigned and cannot be installed until the owner signs it. Verify the file against `docs/verification/artifact-checksums.md` before installing.

## 2. The five tabs

| Tab | What it is for |
|---|---|
| Today | Summary of the latest activity, the last 7 days, your weekly goal and whatever is planned for today |
| Activities | List of recorded, imported and manually added activities with search and sport filter. Opens the activity detail |
| Record | Start, pause, resume, lap, stop and discard a recording, follow a workout, change recording options |
| Training | Workouts, plans, the month calendar, plan adherence, and Insights (training load, personal bests, critical speed) |
| You | Profile and zones, weekly goal, sensors, saved routes, import, export and backup, sync, map and recording settings, delete all |

## 3. Recording an activity

1. Open Record, pick a sport (running, trail running, walking, hiking, cycling, gravel, mountain bike, e-bike, indoor run, indoor ride, workout and others listed on screen) and press Start.
2. The first time, the app asks for location permission and, on Android 13 and later, notification permission. Recording needs precise location. Without it the app explains why and does not start.
3. A notification shows while recording. Recording continues with the screen off.
4. Pause and Resume stop and restart timing. Distance covered while paused is not counted.
5. Lap marks a manual lap. Laps are saved with the activity and shown on its detail screen.
6. Stop and save ends the recording. Recordings with fewer than two accepted points are discarded. Discard asks for confirmation, from the screen and from the notification.
7. After saving you can rate the session with an RPE (how hard was it). It feeds training load.

Recording options (on Record): auto-pause when stationary (off by default) and keep screen on. Auto-pause resumes only pauses it created.

If the app or phone restarts during a recording, reopen the app. A banner offers to continue the interrupted recording. The gap is marked as a system pause. See the troubleshooting guide if it does not appear.

## 4. Following a workout

Training, New workout builds a warm-up, repeated work and recovery intervals and a cool-down, with an optional target range (pace, heart rate or power). Schedule it on a day, or choose Follow a workout on Record. During recording the screen shows the current step, the next step and whether you are below, on or above target, with a sound and vibration cue at each step change. Cues play only while the app is in front.

## 5. Plans and calendar

Training shows a month calendar of planned workouts and your activities. A missed session can be moved to today or skipped. Adherence shows completed, partial and missed sessions. The app suggests recovery weeks and warns when load stays high. The thresholds are defaults and not coaching advice. The week starts on Monday.

## 6. Activity detail

Opens from Activities. It shows the map (when the track exists), charts for elevation, speed and heart rate, splits, laps, sensor values, and an Analysis section with best efforts, heart-rate drift, decoupling and aerobic efficiency. Touch a chart to move a cursor that is also marked on the map. Each analysis shows "Not enough data" with the reason when the activity is too short or lacks heart-rate data. You can edit the name and notes (the recorded track is never altered), export GPX and TCX, export to Health Connect, or delete the activity.

Manual activities (Activities, Add manually) have no track, map or charts.

## 7. Insights

Training, Insights shows acute load (7 day), chronic load (42 day), balance, monotony and strain, personal bests across standard distances, and critical speed estimated from your best efforts. These need history. Where history is missing the screen says so and does not guess. The formulas are in `docs/algorithms/training-analytics.md`. They are training aids and not medical advice.

## 8. You

- **Profile and zones:** birth year, resting and maximum heart rate, cycling FTP and running threshold pace set zones. The default maximum heart rate is a reference value and not medical.
- **Weekly goal:** distance in kilometres.
- **Sensors:** Scan for sensors, choose a device, Connect. Heart rate, cycling speed and cadence, cycling power and running speed and cadence are supported. Readings are stored only while a recording is active. Disconnect at any time. Bluetooth permission is requested when you scan.
- **Saved routes:** save a track from an activity and show it later. Delete route asks for confirmation.
- **Import:** pick a GPX, TCX or FIT file. Large files are streamed and can be cancelled. Re-importing the same file does not create a duplicate.
- **Your data:** Export all data as JSON (unencrypted), Create encrypted backup (passphrase of 8 or more characters, keep it safe because it cannot be recovered), Restore backup. Workouts, plans and the profile are not yet in the backup file.
- **Sync:** enter the address of your own server (https), email and password, Sign in or Create account. Sync is off until you do. Sync now forces a run. Sign out ends this device's session on the server (if the server cannot be reached the app says so and the session stays valid there until it expires), clears the tokens and turns sync off. Server data is not deleted by signing out. Signing in to a different account or server resets the sync bookkeeping and uploads the activities on this device to that account, so use a different account only when that is what you want. Debug builds also accept http to a local test server; release builds accept https only.
- **Online map tiles:** off by default. When on, the map downloads tiles from the configured provider, which reveals the area you view. Map attribution is displayed.
- **Delete all activities on this device:** asks for confirmation, then removes everything and queues deletions for the server if sync is on.

## 9. Privacy summary

Your data stays on the phone unless you export, share or sign in to sync. There is no analytics or advertising. Shared GPX files contain exact start and end positions. See `docs/security/security-privacy-audit.md` and `docs/security/deletion-semantics.md`.

## 10. Known limits

Not built: route planning and turn guidance, social features, notifications beyond recording, grade-adjusted pace, offline map downloads, spoken cues, lap export to GPX/TCX/FIT. See `FEATURE_MATRIX.md` and `OUTSTANDING_ISSUES.md`.
