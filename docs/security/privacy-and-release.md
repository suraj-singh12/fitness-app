# Security, privacy and release guide

## Current posture

- Independent package identity `com.recoveredfitness.app`.
- No embedded production endpoints, API keys, analytics SDKs or extracted credentials.
- Runtime permissions are requested in context: location/notification when recording; Bluetooth permissions when scanning; Health Connect permissions when exporting.
- XML parsing disables doctype, external entities, XInclude and entity expansion.
- Cloud backup and cleartext traffic are disabled.
- Only the launcher activity is exported; recording service is not exported.
- Online map tiles are disabled by default because tile requests can expose coarse viewport areas. Users can explicitly opt in.
- Location/health data remains local unless the user explicitly exports, shares or synchronizes it.
- Reference synchronization uses PBKDF2 password hashing and random bearer tokens but is contract-test infrastructure only.

## Required future controls

- Owner-controlled release signing key creation, backup and secret storage outside Git.
- HTTPS validation and certificate pinning evaluation for production synchronization.
- Authentication token storage in Android Keystore-backed encrypted storage.
- Database encryption evaluation for precise location/health history.
- Explicit privacy policy and informed export/sync consent before production distribution.
- BLE privacy assessment, including device-name/address display and retention.
- Health Connect permission minimization and runtime revocation testing.
- Dependency vulnerability and license review automation before release.
- Tile-provider terms, attribution and offline-map packaging review.

## Release boundary

The unsigned release APK is a build artifact only and must not be distributed. Production release requires physical-device acceptance, accessibility audit, security review, signing/deployment design and explicit owner approval.
