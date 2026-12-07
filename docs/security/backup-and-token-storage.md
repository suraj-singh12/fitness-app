# Backup passphrase and token storage

See ADR 0012 for the decision and parameters. Summary of the guarantees and their limits:

- Backup files are AES-256-GCM encrypted with a PBKDF2-HMAC-SHA256 key (600,000 iterations). The header is authenticated. Wrong passphrase and tampering are detected. Tested in `BackupTest` and `AppBackupTest`.
- The passphrase is never stored. Lost passphrase means a lost backup.
- Sync tokens are stored as Keystore-encrypted ciphertext (`TokenVault`). Not exercised on a device; Robolectric tests use the same cipher layout with a software key and verify that plaintext never reaches preferences and that an unreadable value means signed out.
- The app does not hold the account password after sign-in; only the access and refresh tokens.
- Sync uses HTTPS only when the owner enters an `https://` server address; the manifest keeps `usesCleartextTraffic=false`, so plain HTTP servers are refused by Android except for the loopback tests that run on the JVM.
