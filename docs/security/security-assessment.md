# Security assessment (FEAT-005)

Date: 2026-12-08. Revision: schema v14, branch `product/integration`. Method: code review of the Android app, the backend and the build; automated tools listed in `docs/security/dependency-scan.md`; automated tests. Earlier findings S-xx and B-xx remain in `docs/security/security-privacy-audit.md`. Nothing here was verified on a physical device (OI-146) and no penetration test was performed (B-12).

Result classes: **good** (control exists and is tested), **fixed** (changed in FEAT-005), **accepted** (documented residual risk), **open** (needs owner or device).

## Android app

| Area | Finding | Evidence | Status |
|---|---|---|---|
| Authentication | Password is sent to the server for sign in and is not stored. Only access and refresh tokens are kept | `TokenVault`, `YouViewModelTest` | good |
| Token storage | AES-256-GCM, key generated in Android Keystore, ciphertext in app-private preferences, an undecryptable value reads as signed out | `TokenVault`, Robolectric tests with a software cipher | good (Keystore not run on a device) |
| Session revocation | Sign out calls `POST /auth/logout` first. Offline sign-out cannot revoke (OI-152). Redirects are not followed, so the bearer token is not forwarded | `HttpSessionTransportTest` | good, OI-152 accepted |
| Transport | `usesCleartextTraffic=false`. `ServerAddress` refuses http in release, debug manifest allows loopback and private literals only | `ServerAddressTest` | good |
| Local DB protection | Plaintext SQLite in the app sandbox, relying on platform file-based encryption. Not encrypted by the app | ADR 0016 | accepted (decision recorded, triggers listed) |
| Backup | `allowBackup=false`; **new:** `dataExtractionRules` exclude cloud backup and device transfer for every domain on Android 12+ | `app/src/main/res/xml/data_extraction_rules.xml`, lint clean | fixed (hardening) |
| Backup files | AES-256-GCM, PBKDF2-HMAC-SHA256 600,000 iterations, header authenticated, header iteration cap | `BackupTest`, `AppBackupTest` | good |
| Manifest | One exported component (launcher activity). The service and FileProvider are not exported. Permissions are the ones in the privacy policy. No `WRITE_EXTERNAL_STORAGE`, no `READ_PHONE_STATE`, no background location | manifest, lint | good |
| Logging | No `android.util.Log` or `println` call in app or core modules, so no location, token or health value reaches logcat | grep of `app/src/main`, `core-*/src/main` | good |
| WebView, deep links, custom schemes, content providers other than FileProvider | None | manifest, grep | good |
| Input validation | Imported GPX/TCX/FIT: byte-level DOCTYPE/entity refusal, size bounds (`BoundedTextReader`), FIT truncation and corruption fuzz tests | `ExchangeRobustnessTest` | good |
| Exports | Written to the app's external files folder (not readable by other apps on Android 11+, `minSdk` 32) and shared by FileProvider with a temporary grant. Files persist until deleted | `ActivityFileExporter`, manifest | accepted. The privacy policy says so |
| Location privacy | **New:** privacy zones and configurable trim for export and share (below) | `ExchangeRobustnessTest`, `ActivityExportFlowTest` | fixed (OI-144, OI-157) |
| Account deletion and retention | Server account and data deletion with password; local deletion by activity or all; documented in `deletion-semantics.md` | tests per that page | good. Server tombstone pruning open (OI-126) |
| Release build | **New:** R8 minification, resource shrinking, keep rules, mapping check script | `docs/security/release-hardening.md` | fixed (OI-143 part), not run on a device |
| Signing | Release APK is unsigned. Key management is the owner's (OI-115) | | open |

### Location privacy (OI-144, OI-157)

- `PrivacyZone` (core-export): centre, radius 50 to 5000 m, validated. `ExchangeRedaction.applyZones` removes position and altitude from every sample inside any zone. `ExchangeRedaction.apply` runs zones first, then the optional start and end trim. Time and sensor readings are kept.
- The per-export "hide start and end" option (FEAT-004) now uses the trim distance from settings (default 200 m, 50 to 2000 m). Zones apply to every export and share in all three formats, independent of that option.
- Settings are in You > Location privacy for exports, stored in app-private preferences (`PrivacySettings`, at most 10 zones). A damaged stored value hides nothing extra and never blocks an export.
- Stored observations are never rewritten. Redaction works on the exchange copy.
- Limits: the activity name and notes are not redacted. A route that passes through a zone and continues leaves a visible gap that shows the zone's edges. Sync sends full data (own server, documented). Zone entry is by typed coordinates; there is no map picker.

## Backend

| Area | Finding | Evidence | Status |
|---|---|---|---|
| Password hashing | bcrypt cost 12 (configurable 4 to 16), length 10 to 72 bytes, dummy verify for unknown email | `Security.kt`, tests | good |
| Session tokens | 256-bit random opaque tokens, SHA-256 digests stored, access 15 min, refresh 30 days, rotation, replay revokes the session outside a 10 s grace window | `AuthAndQuotaHardeningTest` | good (OI-151 accepted) |
| Authorization and isolation | Every query is scoped by the authenticated user id, cross-account tests, scoped sync (ADR 0015) | `AccountIsolationTest` | good |
| Rate limiting | Auth per address, API per user, invalid tokens per address; in memory, per process | tests | good for one instance; multi-instance open (OI-126) |
| Replay and idempotency | Refresh replay detection, revision based change application, content hashes | tests | good |
| Validation | Bounded bodies (64 KiB, 20 MiB for sync), JSON type checks, numeric ranges for documents, parameterised SQL | tests | good |
| Headers, CORS | `X-Content-Type-Options: nosniff`, `Cache-Control: no-store`. No CORS plugin, so browsers cannot call it cross origin. No HSTS or CSP because TLS and browsers are out of scope for a JSON API behind a proxy | `Server.kt` | accepted (low) |
| Logging | Method, templated path, status, duration, user id. No tokens, bodies, queries | tests | good |
| Secrets | All from environment variables, no defaults for secrets, container runs as uid 10001. `docker build` not run (OI-126) | `Config.kt`, Dockerfile, trivy | good, Docker not run |
| Transport | No TLS in process; needs a proxy | B-06 | open for production |
| Dependencies | **Fixed:** netty, PostgreSQL JDBC, Jackson, Flyway, org.json upgraded after OSV findings | `dependency-scan.md` | fixed |

## Supply chain and build

| Area | Finding | Status |
|---|---|---|
| Repositories | Only Google Maven, Maven Central and the Gradle Plugin Portal (plugins). Mirror `maven.aliyun.com` removed | fixed (OI-145) |
| Integrity | `gradle/verification-metadata.xml` (SHA-256, 634 components) and wrapper `distributionSha256Sum`. Verified from an empty Gradle home | fixed |
| Vulnerabilities | OSV scan of shipped classpaths: no issues after upgrades. Build tool advisories accepted | fixed / accepted |
| Secrets in history | gitleaks over all 38 commits: none; no keystore, APK or XAPK ever committed | good |
| Proprietary material | The reference APK is kept outside the repository (`/projects/sandbox/.tc/ref`) | good |
| CI scan | Not automated. Repeat the commands in `dependency-scan.md` before each release | open |

## Residual risks the owner should know

1. Unencrypted location and health data in the app database against a forensic extraction of an unlocked device or a rooted device (ADR 0016).
2. Release minification and Keystore behaviour not run on hardware.
3. Server must be deployed behind TLS; no end-to-end encryption of synced data.
4. Privacy policy needs the owner's legal details (`TODO-OWNER` items).
