# Security architecture

## Current posture

- Independent package identity and debug signing only; no reference signing key or extracted credential is used.
- No embedded API keys, production endpoints, analytics SDKs or authentication secrets.
- Runtime permissions are limited to location and notifications for recording.
- XML parsing disables DTDs and external entities.
- No exported Android components except launcher activity; recording service is not exported.
- User data remains local unless explicitly exported.

## Required future controls

- Release signing ownership and key backup outside source control.
- HTTPS certificate validation and optionally pinning for owner-controlled sync.
- Authentication token storage in Android Keystore-backed encrypted storage.
- Database encryption evaluation for sensitive health/location history.
- Explicit export/share consent and privacy policy.
- BLE privacy assessment and Health Connect permission minimization.
