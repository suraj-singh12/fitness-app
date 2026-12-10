# ADR 0010: Backend stack

## Status

Accepted

## Context

Stage 8 needs a persistent backend that implements the sync contract from ADR 0008 and 0009 and replaces `reference-server` as the real service. The owner runs it themselves, so operational simplicity matters more than horizontal scale. The contract code (`core-sync`) is Kotlin on the JVM.

## Decision

A single deployable (modular monolith) in the Gradle module `backend`, written in Kotlin.

| Concern | Choice | Reason |
| --- | --- | --- |
| HTTP | Ktor 2.3 on Netty | Kotlin native, small, no reflection-heavy container |
| Database | PostgreSQL 16 through plain JDBC and HikariCP | SQL stays explicit and reviewable; no ORM mapping layer for a small schema |
| Migrations | Flyway (`db/migration/V*.sql`) | Matches the repository rule that schema changes need explicit migrations |
| Password hashing | bcrypt (`at.favre.lib:bcrypt`), cost 12 by default | Mature, memory-light enough for small hosts. Argon2id is stronger against GPUs but needs a native library; revisit if deployment targets allow it. Passwords are limited to 72 bytes because bcrypt ignores the rest |
| Sessions | Opaque random 256-bit access and refresh tokens, stored only as SHA-256 digests, with revocation | A database lookup per request is acceptable at this scale and allows immediate revocation, which stateless JWTs do not |
| Refresh | Rotation on every use. A reused (already rotated) refresh token revokes the session | Detects stolen refresh tokens |
| Conflict logic | `core-sync` `ConflictResolver` called unchanged | One implementation shared with tests and clients |
| Contract tests | `reference-server` stays as a small in-memory fixture | Cheap tests for clients that need no database |

Data model choices:

- Every owned table has `user_id` in its primary key and every query filters on it. Another account's resource ids therefore resolve to 404, never 403, so existence is not disclosed.
- Activities keep queryable columns plus a `doc` JSON column holding the contract JSON without streams, so the codec in `core-sync` stays the single mapping. Streams are stored as `bigint[]` and `double precision[]` per kind (JSON null becomes SQL NULL).
- Per-user revisions come from `sync_counters`. A push locks that row, so a user's pushes are serial and revisions have no gaps. Different users never block each other.
- Deleting turns the row into a tombstone and erases name, notes, document and streams. Tombstones are kept forever for now. ADR 0008 allows pruning after 90 days, but a prune job and the full-resync signal are not built (see OI-126).
- Goals, workouts and plans are named JSON documents in one table (`user_documents`). They are not synchronised through the change feed yet.

Operational choices: configuration only through environment variables, structured JSON logs that contain method, templated path, status, duration and user id and never headers, query strings or bodies, in-memory rate limiting per process (auth endpoints per client address, other endpoints per user), request size limits (64 KiB default, 20 MiB for sync).

## Consequences

- Rate limiting is per process, so running several instances multiplies the limits. Use a single instance or add a proxy limit.
- bcrypt truncation is mitigated by the length check, not removed.
- Registration reveals whether an email exists (409). This is accepted for a self-hosted single-owner system and is rate limited.
- Email verification, password reset and multi-factor authentication do not exist.
