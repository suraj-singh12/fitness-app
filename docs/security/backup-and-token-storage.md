# Backup passphrase and token storage

See ADR 0012 for the decision and parameters. Summary of the guarantees and their limits:

- Backup files are AES-256-GCM encrypted with a PBKDF2-HMAC-SHA256 key (600,000 iterations; a header that declares more than 2,000,000 is refused before any key derivation). The header is authenticated. Wrong passphrase and tampering are detected. Tested in `BackupTest` and `AppBackupTest`.
- The passphrase is never stored. Lost passphrase means a lost backup.
- Sync tokens are stored as Keystore-encrypted ciphertext (`TokenVault`). Not exercised on a device; Robolectric tests use the same cipher layout with a software key and verify that plaintext never reaches preferences and that an unreadable value means signed out.
- The app does not hold the account password after sign-in; only the access and refresh tokens.
- Sync uses HTTPS only. The release manifest keeps `usesCleartextTraffic=false` and the address check (`ServerAddress`) refuses every http address in release builds. Debug builds re-enable cleartext in `app/src/debug/AndroidManifest.xml` and accept http only to loopback and private-range IP literals and `localhost`.
- Signing out calls the server's logout endpoint first so the discarded refresh token cannot be used. Token refresh is single-flight across the process (foreground sync and background worker), because the server treats a replayed refresh token as theft.
- The transport does not follow redirects, so the bearer token cannot be forwarded to another host.
