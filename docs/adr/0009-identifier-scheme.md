# ADR 0009: Identifier scheme

## Status

Accepted

## Decision

- Activity ids are random UUID version 4 values, lower-case, generated on the device (`java.util.UUID.randomUUID`). Client generation lets the app create and queue records offline and makes uploads idempotent by id. The server never rewrites an id.
- `deviceId` is an opaque string (at most 64 characters) generated once per installation. It is used for conflict tie-breaking and audit, not for authentication.
- `serverRevision` is a per-user monotonic 64-bit integer assigned by the server, never by clients.
- `contentHash` is lower-case hex SHA-256 over the canonical immutable content (algorithm in `docs/architecture/canonical-data-model.md`).
- The legacy field `clientActivityId` of the single-activity upload is the same value as `id`.

## Consequences

UUIDv4 has no time ordering, so ordering relies on `startedAtMillis` and `serverRevision`. UUIDv7 was considered and rejected because the Android and JVM 17 runtimes in use have no built-in generator and a hand-written one adds untested code for no functional gain.
