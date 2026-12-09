# Privacy policy (draft based on actual behaviour)

Status: **draft for owner review. Not legal advice and not published.** Every statement below describes what the code at this revision does. Items marked `TODO-OWNER` need the owner's decision or legal text and must be completed before any distribution. Nothing here has been verified on a physical device (OI-146).

Applies to the Android app `com.recoveredfitness.app` ("the app") and to the optional sync server in `backend/` that a person may run and connect to.

## 1. Who is responsible

- App publisher and data controller: `TODO-OWNER` (legal name, postal address, contact email).
- Sync server operator: whoever runs the server the user connects to. The app has no built-in server address. If the user connects to a server run by someone else, that operator is the controller of the synchronized data. `TODO-OWNER`: state whether the owner offers a hosted server.
- Data protection contact or representative, where required by law: `TODO-OWNER`.
- Applicable law, jurisdiction and age limit: `TODO-OWNER`.

## 2. What the app stores on the device

All of it is stored in app-private storage and not backed up by Android (`allowBackup=false`, cloud backup and device transfer are excluded).

| Data | Why | Notes |
|---|---|---|
| Recorded activities: GPS positions with time, altitude and accuracy, distance, pauses, splits, laps, name, notes, perceived effort | Recording and review | Precise location. Stored unencrypted by the app beyond the phone's own storage encryption (ADR 0016) |
| Heart rate, cadence, power and speed samples from sensors you connect | Charts and export | Bluetooth device name and address are shown on screen while you pair. Not stored for other purposes |
| Profile (optional): maximum and resting heart rate, FTP, threshold pace, sex, birth year | Training zones and load | Only what you type |
| Workouts, plans, goal, saved routes | Planning | |
| Sync login: access and refresh token, server address | Sync | Tokens are stored encrypted with an Android Keystore key. The account password is not stored |
| Settings: map tile choice, privacy zones, recording options | Behaviour | Privacy zone centres are precise coordinates you typed |
| Recording checkpoints | Crash recovery | Deleted when the activity is saved or discarded |

The app has no analytics, advertising, crash reporting or tracking SDK, and contains no third-party API keys.

## 3. Permissions

| Permission | Used for |
|---|---|
| Location (fine, coarse) and foreground service for location | Recording a route. Location is read only while a recording is active |
| Notifications | Showing the ongoing recording |
| Bluetooth scan (declared not to derive location) and connect | Finding and connecting heart-rate and other sensors |
| Internet and network state | Sync, if you turn it on, and map tiles, if you turn them on |
| Health Connect write: exercise, distance, heart rate | Only when you press export on an activity |
| Vibration | Cues |

## 4. What leaves the device, and when

Nothing leaves the device unless you do one of the following.

1. **Export or share a file** (GPX, TCX, FIT, full export, encrypted backup). Activity exports go to the app’s external files directory. Files prepared for the Android share sheet use a separate folder that the app clears on startup and before another share. Full exports and encrypted backups are written to the destination you choose. A receiving app or storage provider controls the copy it receives.
   - **Location privacy:** positions inside your privacy zones (home, work; radius 50 to 5000 m) are always left out of exported or shared GPX, TCX and FIT files, and you can also hide the first and last 50 to 2000 m (default 200 m) per export. Time, heart rate and other readings are kept. Names and notes are not changed. This hides where an activity starts and ends. It does not anonymise a route. Your stored activities are not changed.
2. **Sign in to enable sync.** The app sends your login to the server you enter, and new activities recorded with sync on are queued for that account. Uploading existing local-only activities requires a separate confirmation tied to the selected account. Sync may include GPS tracks and sensor streams without the export privacy-zone trimming. The release app requires HTTPS. The server stores your email address, a bcrypt hash of your password, session token digests and your synchronized data. Workouts, plans, the goal and athlete profile are still stored device-wide and use separate sync bookkeeping. Avoid sharing a device across accounts where those documents contain personal information (OI-154).
3. **Turn on online map tiles** (off by default). The map then requests image tiles from `https://tile.openstreetmap.org` for the area you are viewing, so that provider sees your IP address and the tile coordinates. Your track is drawn on the device and is not sent. `TODO-OWNER`: tile provider terms and a distribution-grade provider (OI-106).
4. **Export to Health Connect.** Data is handed to the Health Connect service on your phone. Android and your Health Connect settings govern it from there.

The app does not send data to the publisher.

## 5. Sync server (when you run or use one)

- Stored per account: email, password hash, session records (device label, creation and refresh times, token digests), activities and streams, documents (workouts, plans, goal, profile).
- Logs contain the method, request path template, status, duration and account id. They do not contain tokens, passwords, request bodies, query strings or coordinates.
- Retention: data is kept until you delete it. Tombstones (records that an item was deleted, with no name or content) are kept so that other devices learn of deletions; they are not yet pruned (OI-126). Session records expire with the refresh token (30 days by default). Database backups made by the operator follow the operator's schedule. `TODO-OWNER`: retention and backup retention for any hosted service.
- Security: rate limiting, hashed tokens, per-account isolation tested against PostgreSQL. TLS is not terminated by the server; the operator must put it behind HTTPS.

## 6. Your choices and rights

| You want to | How |
|---|---|
| Delete one or all activities on the device | Activities screen and You > Your data. If sync is on, a deletion is sent to the server |
| Remove synced data from the server but keep the account | You > Sync > "Delete my synchronized data on the server" (password required) |
| Delete the server account and its data | You > Sync > "Delete my account" (password required) |
| Stop sync | Turn it off or sign out. Signing out calls the server first so the session ends. If the server is unreachable the session lasts until it expires |
| Get a copy of your data | Full export (machine readable) or encrypted backup in You > Your data; activity files in GPX, TCX or FIT |
| Remove everything on the device | Uninstall the app, or Android's clear storage |
| Change location privacy | You > Location privacy for exports (zones and trim distance) |

Exports and backups already created are not deleted by any of these actions. Encrypted backups are protected by your passphrase, which the app never stores. A lost passphrase cannot be recovered.

Rights under data protection law (access, correction, erasure, portability, objection, complaint to a supervisory authority) and the process to exercise them against a hosted service: `TODO-OWNER`.

## 7. Children, health data and consent

The app records health-related data (heart rate, activity). `TODO-OWNER`: legal basis and explicit-consent wording where required, minimum age, and any health-data specific notices for the target countries. The app asks for Android permissions at the time of use and does not collect data before you start a recording.

## 8. Changes

`TODO-OWNER`: version, effective date and how changes are announced.

## 9. Known gaps stated plainly

- The local database is not encrypted by the app (ADR 0016).
- Sync does not apply privacy zones, and sync is not end-to-end encrypted: the server operator can read synchronized data.
- Privacy zone and trim distances are applied to exports in the app and tested on the JVM; sharing through the Android share sheet has not been run on a device.
- Server backups, hosting location and subprocessors are not defined.
