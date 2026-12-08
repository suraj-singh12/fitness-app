# ADR 0016: Local database encryption

Status: accepted (2026-12-08). Decision: do not add application-level database encryption now. Revisit on the triggers below.

## Context

The SQLite database (`recovered-fitness.db`, schema v14) holds precise location tracks, heart rate and training history. It sits in app-private storage (`/data/data/com.recoveredfitness.app/databases`). The app has `allowBackup=false` and explicit `dataExtractionRules` that exclude every domain from cloud backup and device transfer. Sync tokens are already Keystore-encrypted (`TokenVault`). User backups are passphrase encrypted (ADR 0012).

`minSdk` is 32, and devices launched with Android 10 or later must use file-based encryption, so the whole `/data` partition is encrypted with keys bound to the lock screen. The sandbox protects the files from other apps.

## Threat model

| Threat | Protected by today | Would app-level encryption help |
|---|---|---|
| Another app on the device | Linux UID sandbox, SELinux | No change |
| Lost or stolen locked phone | File-based encryption (credential-encrypted storage) | Marginal. The app key would sit in the same Keystore |
| Stolen phone, unlocked or after first unlock, with a forensic tool | Not protected | Partly. A Keystore key can require user authentication per use, but a background recorder cannot prompt, so the key must be usable without it |
| Rooted device or malware with root | Not protected | No. The process can ask the Keystore to decrypt |
| Backup extraction through `adb backup` or cloud backup | Excluded by manifest | Not needed |
| Bug reports and shared screenshots | Not part of database | No |

## Options considered

1. **SQLCipher for Android (`net.zetetic:sqlcipher-android`) with an AES key wrapped by an Android Keystore key.**
   - Adds native libraries for every ABI (several MB per APK) and a native-code supply chain item.
   - Robolectric runs on the JVM and cannot load the Android native library, so the database tests (19 test classes with about 100 tests open `RecoveredFitnessDatabase`) would need a plain-SQLite build variant. The tested code path would then differ from the shipped one.
   - Key loss is data loss. Keystore keys do not survive a restore to another device, a lock screen reset on some devices or a factory reset. The app has no copy of the key. Recoverability would then depend entirely on the user having made a passphrase backup. Today an unreadable token only forces a new sign-in; an unreadable database would lose every recorded activity.
   - A safe migration of an existing plaintext database needs copy, verify, swap and rollback (`sqlcipher_export`), with the recording checkpoint store and the persistence worker (OI-148) quiesced. That is feasible but is a risky change to the data path of an app whose recording path has no device evidence yet (OI-146).
2. **Encrypt individual columns (location points) with a Keystore key.** Breaks SQL aggregation and indexes, has the same key-loss problem and the same Robolectric limits (Keystore is faked, so the fake would be the tested path).
3. **Do nothing beyond platform protections and document the residual risk.** Chosen.

## Decision

Keep the plaintext SQLite database inside the app sandbox, rely on platform file-based encryption, keep backups disabled by manifest, and keep exports and shares under the user's control with location privacy options (FEAT-005). The residual risk (unlocked-device forensic extraction, root) is accepted and listed in `docs/security/security-assessment.md`.

## Triggers to revisit

- The owner's threat model includes forensic extraction from unlocked devices.
- A distribution channel or regulator requires encryption at rest in the application.
- A passphrase-based recovery flow exists so that a lost Keystore key does not mean lost data (for example: the database key is also stored inside the passphrase-encrypted backup, and restore re-wraps it).
- A device run shows the persistence worker has headroom for the per-page cipher cost.

## If implemented later

Use SQLCipher with a random 256-bit database key. Wrap it with an AES-GCM Keystore key (`setUserAuthenticationRequired(false)`, hardware-backed where present). Migrate as copy to a new file with `sqlcipher_export`, `PRAGMA integrity_check` and row counts per table on both files, atomic rename, and keep the plaintext file until the first successful open of the new one. Run the same schema fixtures (`SchemaMigrations` v1..v14) against the encrypted open helper, and provide a JVM-loadable SQLCipher build for tests or an instrumented test suite for the encrypted path.
