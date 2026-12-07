# ADR 0008: Sync protocol and conflict resolution

## Status

Accepted

## Context

The app is offline first (ADR 0002). Several devices of one user may edit the same activity while offline. The contract is defined in `docs/api/openapi.yaml` and implemented as DTOs in `core-sync` (`SyncContract.kt`, `ConflictResolver.kt`).

## Decision

**Transport.** Two endpoints: `POST /api/v1/sync/push` (batch of changes) and `GET /api/v1/sync/changes?since=` (change feed). The legacy `/api/v1/activities` endpoints stay for the reference server.

**Versions.** Each entity has an integer `version` that the server increments on each accepted change. Each accepted change also receives a per-user monotonic `serverRevision`, which orders the change feed. A client sends `baseVersion` (the server version it last saw, 0 for creation) and its proposed `version`.

**Immutable and mutable data.** Recorded content (type, times, timing, provenance, streams) is immutable after creation and guarded by `contentHash`. A change with a different hash for an existing id is rejected. Only `name` and `notes` are mutable.

**Conflicts.** If `baseVersion` equals the server version the edit is applied. If it is older, both edits are concurrent and last-writer-wins applies on `(editedAtMillis, deviceId)` with the device id as a deterministic tie-break. The response is `CONFLICT_RESOLVED` and always contains both metadata sets and the winner, so a client can show what was overwritten. Device clocks are not trusted for anything except this comparison; the limitation is accepted for free-text metadata.

**Deletes.** Deleting creates a tombstone (`deleted=true`) and is terminal for the id: later edits are rejected, repeated deletes are duplicates. A delete wins over a concurrent edit. Tombstones appear in the change feed and are retained at least 90 days so offline devices can catch up. After retention a device offline longer than that must perform a full resync (documented limitation).

**Idempotency.** Retrying an identical change returns `DUPLICATE` without bumping the version. A creation retried after a lost response is recognised by id plus equal `contentHash`.

**Retry.** Client policy is unchanged: exponential backoff in `UploadQueue`.

## Consequences

- The conflict logic is pure and unit tested (`SyncContractTest`), so the backend (FEAT-004) calls `ConflictResolver.resolve` and only has to persist the decision.
- Clock skew can make an older edit win. This is surfaced, not hidden.
- No field-level merge is attempted for name and notes.
