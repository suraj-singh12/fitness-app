# ADR 0012: Passphrase backup container and Keystore token storage

## Status

Accepted

## Decision

Backup file format, produced by `core-export/BackupCrypto`:

- Header (authenticated as AES-GCM associated data): magic `RFBK`, version 1, KDF id 1, iteration count, 16 byte random salt, 12 byte random nonce.
- Key derivation: PBKDF2-HMAC-SHA256, 600,000 iterations by default, 256 bit key. Accepted on read between 1,000 and 10,000,000 iterations so a hostile header cannot force unbounded work.
- Encryption: AES-256-GCM over the gzip compressed export JSON (`FullExport`). Wrong passphrase, flipped bits and altered header all fail authentication and raise `BackupException`.
- Passphrases shorter than 8 characters are refused.
- Argon2id would resist GPU attacks better, but it needs a native or third-party library on Android and the JDK has no implementation. PBKDF2 is available on all supported API levels and in the JVM tests. The KDF id byte allows adding Argon2id later without breaking old backups.

Sync tokens: access and refresh tokens are encrypted with an AES-256-GCM key generated inside the Android Keystore (`KeystoreSecretCipher`) and stored as ciphertext in app private preferences (`TokenVault`). Keystore keys are not exportable. If decryption fails the token reads as absent and the user signs in again. `allowBackup` stays false so ciphertext does not reach cloud backup.

## Consequences

- A backup is only as strong as its passphrase. There is no recovery if the passphrase is lost.
- Compression before encryption reveals approximate payload size only.
- The plain export (`FullExport`) is unencrypted and is written only on explicit user request.
- Keystore behaviour (hardware backing, key invalidation after lock screen changes) was not exercised on a device. The JVM tests use the same AES-GCM layout with a software key.
