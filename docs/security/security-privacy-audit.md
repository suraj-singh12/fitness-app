# Security and privacy audit

Scope: the Android app (`app/`), the pure modules, `backend/` and the build configuration at the revision named in `docs/verification/final-verification.md`.

Method: static review of the manifest, source, build files and docs, plus the existing automated tests. This is a self-review by the engineering team, not an independent audit and not a penetration test. No dynamic analysis on a device, no dependency vulnerability scan (no scanner was run, see the dependency section) and no load test were performed. Nothing here is a claim of production security acceptance. GitHub issue #10 stays open.

Evidence classes used below: **static** (read in code or configuration), **tested** (an automated test exercises it), **doc** (stated in project docs only), **not verified** (needs a device or an external tool).

## 1. Data inventory

| Data | Where it lives | Leaves the device when | Protection |
|---|---|---|---|
| Location track points, laps, splits | SQLite `recovered-fitness.db` in app-private storage | the user exports, shares or enables sync | Android app sandbox only. The database is not encrypted (static) |
| Heart rate, cadence, power, RR intervals | `sensor_samples` in the same database | same | same |
| Athlete profile (birth year, max and resting heart rate, FTP, threshold pace), goal, workouts, plans | same database | sync only | same |
| Sync access and refresh tokens | app-private storage, encrypted with an Android Keystore AES-GCM key (`TokenVault`) | never | static, tested with a fake cipher; Keystore behaviour not verified on hardware (OI-131) |
| Sync password | typed into the sign-in form | sent once to the chosen server, field cleared immediately | static (`YouScreen`), tested (`YouViewModelTest`) |
| Exported GPX, TCX, FIT, JSON | `getExternalFilesDir/exports` (app-specific external storage), shared through `FileProvider` | the user picks a destination | unencrypted unless the user chooses the encrypted backup |
| Encrypted backup | file the user selects | the user chooses where it is stored | PBKDF2-HMAC-SHA256 key derivation and AES-GCM (ADR 0012), tested (`BackupTest`) |
| Server data | PostgreSQL behind `backend/` | n/a | see section 4 |

## 2. Android app findings

| ID | Area | Observation | Evidence | Severity | Status |
|---|---|---|---|---|---|
| S-01 | Backup | `allowBackup="false"`, so Android cloud and adb backup do not copy the database | static | info | good |
| S-02 | Transport | `usesCleartextTraffic="false"`. Plain http is blocked by the platform | static | info | good |
| S-03 | Transport | Resolved after review (2026-12-07). `ServerAddress` is the single policy: release builds accept https only, matching `usesCleartextTraffic=false`. Debug builds re-enable cleartext in `app/src/debug/AndroidManifest.xml` and accept http only to `localhost` and IPv4 literals in 127/8, 10/8, 172.16/12 and 192.168/16. The earlier string-prefix test let `10.evil.example` through | tested (`ServerAddressTest`, `YouViewModelTest`) | info | resolved |
| S-04 | Exposure | Only `AppActivity` is exported (launcher and the Health Connect rationale action). `RecordingService` and `FileProvider` are not exported | static | info | good |
| S-05 | FileProvider | Grants URI permission only for `exports/` under the app-specific external files directory | static (`file_paths.xml`) | info | good |
| S-06 | Permissions | Fine and coarse location, foreground service location, notifications, Bluetooth scan (flag `neverForLocation`) and connect, vibrate, internet, network state, three Health Connect write permissions. No background location, no contacts, no storage permission | static | info | minimal for the features |
| S-07 | Storage | The SQLite file holds precise location and health data without database encryption. A rooted device or a physical device compromise exposes it. Full-disk encryption of the OS is the only protection | static | medium | accepted risk; evaluation and triggers in ADR 0016 (FEAT-005) |
| S-08 | Exports | Exports in app-specific external storage are plain files. The UI states "Writes unencrypted data to the place you choose" for JSON export | static | low | disclosed to the user |
| S-09 | Tokens | Tokens are stored encrypted. No token or password is logged: the source has no `Log.*` calls | static (grep) | info | good |
| S-10 | XML | GPX and TCX import refuses any DOCTYPE or entity declaration with a byte-level guard that does not depend on parser feature support (Android's parser may ignore the feature switches), and refuses UTF-16/32 input. XXE, entity expansion and oversized input have tests that run the guard against an unhardened parser | tested (`ImportHardeningTest`, import tests) | info | good, not run on a device (OI-132) |
| S-11 | Import | Imports are size limited (30 MB), streamed, cancellable and run off the main thread | tested in part | info | good |
| S-12 | Build | `minifyEnabled false` for debug and release. The release APK is not obfuscated or shrunk, and is unsigned | static | low | fixed in FEAT-005: R8 minification and resource shrinking on, see `release-hardening.md`. Still unsigned and not run on a device |
| S-13 | Build | No secrets, API keys or production endpoints in the source or Gradle files (pattern search of `app`, `backend`, `core-*`, compose and Docker files) | static | info | good |
| S-14 | Maps | Online map tiles are off by default. When enabled, tile requests reveal the viewed area to the tile provider. The default style uses the public OpenStreetMap server, whose policy discourages heavy use | static, doc | medium | open (OI-106, issue #1) |
| S-15 | BLE | Scan filters on the public Heart Rate Service. Device name and address are shown to the user when scanning; the user picks the device. Retention of the chosen address is local | static | low | BLE privacy assessment with real hardware outstanding (issue #4) |
| S-16 | Health Connect | Write-only permissions for exercise, distance and heart rate. Export is a user action on each activity. No read permission | static | info | good, runtime revocation behaviour not verified (issue #12) |
| S-18 | Session | Sign out calls `/auth/logout` before the tokens are cleared, so a lost or shared phone does not keep a live 30 day refresh token. If the server is unreachable the app says the session stays valid on the server | tested (`YouViewModelTest`, `HttpSessionTransportTest`) | info | resolved after review |
| S-19 | Session | Token refresh is single-flight in the process, and the server accepts a replay of the just-rotated token for 10 seconds, so a race or a lost response does not look like theft and revoke the session. Redirects are not followed, so the bearer token cannot be sent to another host | tested | info | resolved after review |
| S-20 | Sync state | Signing in to another account or server resets the outbox, known versions, cursors and document sync flags, so one account's bookkeeping is never applied to another | tested (`YouViewModelTest`) | info | resolved after review |
| S-21 | Backup | A backup header may declare at most 2,000,000 PBKDF2 iterations (default 600,000), bounding the work a crafted file causes before the authentication tag is checked | tested (`ImportHardeningTest`) | info | resolved after review |
| S-17 | Process death | Recording state is checkpointed to app-private storage. Corrupt state is quarantined rather than trusted | tested (Robolectric) | info | good |

## 3. Privacy review

- No analytics, advertising or crash-reporting SDK is a dependency (see `docs/development/dependency-licences.md`). The only network destinations are the user-entered sync server and, if the user opts in, the map tile server.
- Sync is off by default and queues nothing until the user signs in (`docs/security/deletion-semantics.md`).
- Delete removes local rows by cascade and, if sync is on, queues a tombstone. Exported copies cannot be recalled. Account deletion removes server data and requires the password.
- Precise location is sensitive. The app does not blur start and end points or apply privacy zones. When a track is shared as GPX, the exact start is included. This is a feature gap, not implemented, and is noted for the owner.
- A privacy policy text does not exist yet. It is required before any distribution (`docs/security/privacy-and-release.md`).
- Heart-rate zones are labelled non-medical. No medical claim is made in the UI strings reviewed.

## 4. Backend findings

Source: `backend/`, `docs/operations/security-and-limits.md`, tests in `backend/src/test`.

| ID | Observation | Evidence | Severity | Status |
|---|---|---|---|---|
| B-01 | Passwords hashed with bcrypt (cost from config), length 10 to 72 bytes, dummy verification for unknown emails to blunt account enumeration by timing | static, tested | info | good |
| B-02 | Tokens are 256-bit random opaque values. Only SHA-256 digests are stored. Access 15 minutes, refresh 30 days, refresh rotation, reuse of a rotated token revokes the session | static, tested against PostgreSQL 16 | info | good |
| B-03 | Every query filters on the authenticated user id. A foreign id gives 404 | tested | info | good |
| B-04 | SQL uses parameterised statements. LIKE filters escape wildcards | static | info | good |
| B-05 | Rate limits (auth per address, others per user, invalid tokens per address) are in memory, so they are per process. `TRUST_PROXY_HEADER` defaults to false so a client cannot spoof its address. Behind a proxy without it every client shares one address bucket, documented in `docs/operations/configuration.md` | static, tested | medium | open for multi-instance deployments (OI-126) |
| B-06 | No TLS in the process. Production needs a TLS-terminating reverse proxy that the owner controls | doc | high for production | open (issue #13, #8) |
| B-07 | No email verification, password reset, multi-factor authentication or audit log | doc | medium | open |
| B-08 | Tombstones are never pruned. Neither kind keeps personal text after review: document tombstones now clear the name as activity tombstones already did | static, tested | low | open for pruning (OI-126) |
| B-09 | No encryption at rest beyond what the database host provides | doc | medium | open |
| B-10 | Responses carry `Cache-Control: no-store` and `X-Content-Type-Options: nosniff`. 500 responses do not leak exception text. Logs hold method, templated path, status, duration and user id, no tokens or bodies | static, tested | info | good |
| B-11 | Container runs as an unprivileged user (uid 10001). `docker build` and `docker compose up` were never executed | static | medium | not verified (OI-126) |
| B-13 | Requests with a bad, missing or unknown bearer token are counted per address (60 a minute by default) and refused before the database lookup once over the limit. A valid client behind the same address is refused too while the window lasts | tested (`AuthAndQuotaHardeningTest`) | info | resolved after review |
| B-14 | Per-account quotas: 20000 live activities and 20 million stored stream points, and `/sync/changes` pages are cut at 1 million stream points. Deleted rows are not counted | tested | info | resolved after review; tombstone growth stays open (OI-126) |
| B-15 | A rotated refresh token is accepted once more for 10 seconds (`REFRESH_REUSE_GRACE_SECONDS`). A thief who replays a stolen token inside that window gets a pair, and the legitimate client's next refresh then also succeeds from the same window, so theft inside 10 seconds is not detected. Outside it the session is revoked. Set the value to 0 for strict detection | tested | low | accepted trade-off, documented |
| B-16 | Registration reveals whether an email is registered (409), while login does not. Limited by the auth rate limit | tested | low | accepted, documented in `configuration.md` |
| B-12 | No penetration test, load test or fuzzing of the sync endpoints | n/a | medium | not performed |

## 5. Supply chain

Dependencies and their licences are listed in `docs/development/dependency-licences.md`. FEAT-005 ran OSV-Scanner, Android lint, trivy and gitleaks; results, versions and the upgrades they caused are in `dependency-scan.md`. The Garmin FIT SDK is not a dependency (ADR 0011). The `maven.aliyun.com` mirror was removed; only Google Maven, Maven Central and the Gradle Plugin Portal remain, and `gradle/verification-metadata.xml` pins checksums (`release-hardening.md`). Full assessment: `security-assessment.md`.

## 6. Recommended next actions

1. Done in FEAT-005 (OSV-Scanner); add the scan to a CI release gate (OI-114).
2. Done: ADR 0016 records the decision not to encrypt now and the triggers to revisit (S-07).
3. Done after review: the cleartext inconsistency (S-03) is resolved with one shared address policy and a debug-only manifest.
4. Shrinking is enabled (S-12). Signing through owner-controlled secrets is open (OI-115).
5. Done in FEAT-005: privacy zones and configurable trim.
6. Deploy the backend behind TLS, run the Docker path once, run a basic penetration test and rate-limit load test (B-05, B-06, B-11, B-12).
7. Draft written (`privacy-policy.md`); owner items are marked `TODO-OWNER`.
8. Run the physical-device procedure (`docs/testing/physical-device-acceptance.md`) to verify Keystore, permissions and Bluetooth behaviour.
