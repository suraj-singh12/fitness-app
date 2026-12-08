# Security, privacy and release guide

## Current posture

- Independent package identity `com.recoveredfitness.app`.
- No embedded production endpoints, API keys, analytics SDKs or extracted credentials.
- Runtime permissions are requested in context: location/notification when recording; Bluetooth permissions when scanning; Health Connect permissions when exporting.
- XML parsing refuses any document that declares a DOCTYPE or an entity (a byte-level guard, `DoctypeGuardInputStream`, that does not depend on parser features, which Android's parser may ignore), refuses UTF-16/32 documents, and also sets the parser feature switches where supported.
- Cloud backup, device-to-device transfer and cleartext traffic are disabled.
- Exports and shares leave out positions inside user-defined privacy zones and can hide the start and end of a route (`docs/security/security-assessment.md`).
- Release builds are minified and resource-shrunk with R8 (`docs/security/release-hardening.md`); Gradle dependencies are pinned by checksum.
- Only the launcher activity is exported; recording service is not exported.
- Online map tiles are disabled by default because tile requests can expose coarse viewport areas. Users can explicitly opt in.
- Location/health data remains local unless the user explicitly exports, shares or synchronizes it.
- Reference synchronization uses PBKDF2 password hashing and random bearer tokens but is contract-test infrastructure only.

## Required future controls

- Owner-controlled release signing key creation, backup and secret storage outside Git.
- HTTPS validation and certificate pinning evaluation for production synchronization.
- Authentication token storage in Android Keystore-backed encrypted storage.
- Database encryption: evaluated, not implemented (ADR 0016).
- Privacy policy: draft in `docs/security/privacy-policy.md`; owner legal items (`TODO-OWNER`) and informed consent wording before production distribution.
- BLE privacy assessment, including device-name/address display and retention.
- Health Connect permission minimization and runtime revocation testing.
- Dependency vulnerability scan automation in CI (a manual scan was run, `docs/security/dependency-scan.md`) and license review before release.
- Tile-provider terms, attribution and offline-map packaging review. Release gate: the public OpenStreetMap tile servers do not permit a distributed app to use them as its default backend (their usage policy forbids heavy use and requires a valid identifying User-Agent and attribution). Before any distribution, choose a commercial or self-hosted tile provider, or ship with online tiles unavailable (OI-106).

## Release boundary

The unsigned release APK is a build artifact only and must not be distributed. Production release requires physical-device acceptance, accessibility audit, security review, signing/deployment design and explicit owner approval.
