# Physical-device acceptance procedure

Purpose: produce real evidence for the items that automated tests cannot prove. Until a run of this procedure is recorded in `docs/verification/acceptance-status.md`, nothing hardware-dependent is accepted.

No part of this procedure has been executed by the project team. The authoring environment has no Android device, no `/dev/kvm` and no accelerated emulator.

## 0. Preparation

Equipment: an Android phone on API 32 or newer (record the model and Android version), a USB cable, a Bluetooth heart-rate strap, optionally a cycling speed/cadence sensor and a power meter, a second phone for sync and a second Health Connect state, a measured outdoor reference course (a 400 m track lap count, or a surveyed route of known length, at least 2 km), an owner-run backend over https.

Build the artefact under test and record its identity:

```sh
git rev-parse HEAD
sha256sum app/build/outputs/apk/debug/app-universal-debug.apk
```

Install with `adb install -r app/build/outputs/apk/debug/app-universal-debug.apk` (or the matching ABI split). Compare the hash with `docs/verification/artifact-checksums.md`.

Run the instrumented tests once on the device:

```sh
./gradlew --no-daemon :app:connectedDebugAndroidTest
```

Record pass or fail counts and attach the report folder `app/build/reports/androidTests/connected/`.

## 1. Evidence record (for every case)

| Field | Content |
|---|---|
| Case id | from the tables below |
| Revision and APK SHA-256 | exact values |
| Device and Android version | model, build, API level |
| Date and tester | |
| Result | pass, fail, or blocked, with the observation |
| Artefacts | screenshots, screen recording, exported files, `adb logcat` excerpt (remove personal data before committing) |
| Limitations | anything that weakens the evidence |

Never commit raw location tracks of the tester's home or workplace. Use a track recorded at a public place or blur it.

## 2. Cases

| Id | Area | Steps | Pass criteria | Issue |
|---|---|---|---|---|
| D-01 | Install | Install, open, rotate, background and reopen | Launches, no crash, five tabs visible | #3 |
| D-02 | Permissions | Deny, then grant, then revoke location and notifications | Clear message on denial, no silent failure, revocation mid-recording ends or degrades with a message | #3, #7 |
| D-03 | Recording basic | Start, walk 5 minutes, pause 1 minute while moving, resume, lap, stop and save | Duration, pause and lap correct. Paused movement not counted. Activity appears in history | #7 |
| D-04 | Screen off | Record 30 minutes with screen locked | Track continuous, notification present, no gap larger than Android allowed. Record the phone's battery optimisation setting | #7, #9 |
| D-05 | Process death | During recording run `adb shell am kill com.recoveredfitness.app`, reopen | Recovery banner, continue works, gap marked. Note that force-stop is not expected to restart the service | #7 |
| D-06 | Reboot | Reboot during a recording, reopen | Recovery offered with a discontinuity after the reboot | #7 |
| D-07 | Accuracy | Record the measured course three times | Compare recorded distance with the known length. Record the percentage error for each run | #2 |
| D-08 | Auto-pause | Enable auto-pause, stop for 30 seconds, move | Auto pause and resume at sensible times | #2, #7 |
| D-09 | Map | Open an activity with online tiles off and on | Track renders both ways. Attribution visible with tiles on. Pan and zoom smooth | #1, #3 |
| D-10 | Airplane mode | Record and view history in airplane mode | Everything except tiles works | #3 |
| D-11 | Export and import | Export GPX and TCX, open them in a third-party viewer, re-import | Valid files, no duplicate on re-import | #5 |
| D-12 | FIT | Import a FIT file written by a real device | Imports or gives a precise error. Record the device brand | #5 |
| D-13 | BLE heart rate | Scan, connect, record 10 minutes, disconnect, reconnect | Values stored, zones shown, reconnect bounded, no crash on strap removal | #4 |
| D-14 | BLE cycling | Same with speed/cadence and power sensors | Cadence and power on Record and detail | #4 |
| D-15 | Health Connect | Export an activity with permissions granted, then revoked, then export again | Records visible in Health Connect, duplicate prevented, clear message when revoked | #12 |
| D-16 | Sync | Sign in on two devices, record on one, delete on the other | Activity arrives, deletion propagates, airplane-mode edits upload later, token refresh works after 15 minutes | #13 |
| D-17 | Keystore | Sign in, force-stop, reboot, reopen | Still signed in without retyping the password | #13, #10 |
| D-18 | Upgrade | Install the previous build, create data, install this build over it | Data present and migrated | #3 |
| D-19 | Backup | Create encrypted backup, wipe the app, restore | Counts match and activities identical | #3 |
| D-20 | Accessibility | TalkBack walkthrough of all tabs, font scale 200 percent, dark and light theme, Accessibility Scanner | No unlabelled controls, no clipped text, contrast acceptable | #6 |
| D-21 | Performance | Record 3 hours with sensors on, note battery drop and temperature, check database size | Record numbers, not a pass/fail without a threshold agreed with the owner | #9 |
| D-22 | Tablet and rotation | Run D-03 on a tablet or landscape | Layout usable | #6 |
| D-23 | Zones per activity | Set maximum heart rate 190 in You, record 20 minutes with a strap, open the detail | "Time in heart rate zones" bars sum to the covered time, zone text matches the strap's own zone display within a minute. Without a strap the card says heart rate is missing | #4 |
| D-24 | Power analysis | Set FTP, record 30 minutes indoors with a power meter, open the detail and Insights | Normalized power and zones appear, power bests list 5 s to 20 min, critical power shows a value or a reason. Compare normalized power with the head unit or a second tool and record the difference | #4 |
| D-25 | Load chart | Rate three activities over several days, open Insights, drag a finger over the load chart and use the day buttons | The readout follows the finger, shows date, acute and chronic, unknown days say "no history", TalkBack announces the state | #6 |
| D-26 | Race estimates | Record a 5 km run, open Insights | 10 km, half and marathon estimates show with the Riegel basis and the caveat. Record how far the 10 km estimate is from a real 10 km if available | #2 |
| D-27 | Recovery rules | In Training month view, change build weeks and target, restart the app, then reset | Values persist, wording says defaults are unreviewed, reset restores them | #3 |
| D-28 | Phone-only | Uninstall sensors, record a run, rate it, open Insights | Load comes from the rating, sensor metrics show "Not enough data" with the missing input, no zeros | #6 |

## 3. After the run

1. Fill the evidence record for every case.
2. Update `docs/verification/acceptance-status.md`: change a row from `awaiting device` to `accepted` only when its cases passed with evidence. Cases with failures become defects in `OUTSTANDING_ISSUES.md`.
3. Update `FEATURE_MATRIX.md` evidence classes from `automated` to `device observed` for accepted items.
4. Regenerate the portal and commit the evidence under `evidence/runtime/`, never raw private tracks.
