# ADR 0002: Offline-first local data ownership

## Status

Accepted

## Decision

Store user activities locally in SQLite. Export, share and synchronization must be explicit user-controlled actions. Disable cloud backup and cleartext traffic.

## Consequences

The application works without a backend and avoids undisclosed data flow, but production sync, account recovery and multi-device behavior require additional owner-controlled design and implementation.
