# Synchronization semantics

Contract: `docs/api/openapi.yaml`. Rationale: ADR 0008, 0014, 0015.

## Ownership and isolation

| Data | Owner | Uploaded when |
|---|---|---|
| Activity with no `sync_membership` row | this device only (local-only) | the user confirms the consent dialog, or never |
| Activity recorded while signed in with sync on | the signed in account (`NEW_WHILE_SYNCING`) | queued when saved |
| Activity pulled from the feed | the account that sent it (`PULLED`) | already on the server; later edits and deletes are queued for that account only |
| Workouts, plans, goal, profile | the device; sent to the signed in account | edited after sign in, or included in the consent dialog |

The queue (`sync_outbox`), known versions (`sync_versions`) and cursors (`sync_state`) are keyed by scope = hash of server address and email. Only the current scope is read or written. A feed entry (edit or delete) for an activity that has no membership in the current scope never changes it.

## Flows

- **First sign in or switch**: authenticate on a candidate session, then swap tokens, switch scope, end the old session. Local activities are offered, not uploaded.
- **Cancel or failure**: the offer can be declined; a failed or interrupted sign in changes nothing.
- **Sign out**: see ADR 0015. Local activities are kept unless the user also removes acknowledged ones.
- **Delete synchronized data**: server turns activities and documents into tombstones with new revisions (other devices learn of it), erases streams and content, blanks the profile, keeps account and sessions. The device keeps its copies as local-only and the scope starts from empty bookkeeping.
- **Delete account**: server deletes everything and all sessions. The device drops the account's bookkeeping, keeps copies as local-only unless removal was chosen.
- Deleting a local-only activity, or one that belongs to another account, sends nothing to the signed in account.

## Idempotency

Every change has a stable id and a version. The server answers a repeated change with `DUPLICATE`. The outbox keeps one oldest unfinished entry per activity, in order. A completed entry is deleted, a repeated sync run therefore sends nothing. Membership and versions are per scope, so returning to an account does not upload again.

## Error classification

| Kind | Source | Handling |
|---|---|---|
| NETWORK | `IOException` | retry with backoff, jitter, budget |
| TIMEOUT | `SocketTimeoutException`, HTTP 408 | same |
| UNAUTHORIZED | HTTP 401 | refresh once (single flight), else `AUTH_REQUIRED`; entries stay queued |
| FORBIDDEN | HTTP 403 | a proxy or gateway may answer it, so the batch is retried with backoff `RetryPolicy.refusalAttempts` (3) times, then every entry moves to FAILED (wrong server, route or permission) |
| NOT_FOUND | HTTP 404 | same as 403 |
| CONFLICT | HTTP 409 | terminal at once for the whole request: entries move to FAILED, no retry |
| RATE_LIMITED | HTTP 429 | retry; `Retry-After` (seconds or HTTP date) is a minimum delay, at most 6 h |
| SERVER | HTTP 5xx, unreadable response | retry with backoff, jitter, budget |
| VALIDATION | other 4xx (400, 413, 422) and `REJECTED` results | the one change moves to FAILED; the others in the batch continue |

## Backoff, budget and terminal state

`RetryPolicy`: delay = `30 s * 2^(attempt-1)`, capped at 64 min, spread by +/- 20 percent. Budget: 8 attempts per entry. At the budget the entry becomes FAILED with the classified reason (`[SERVER] gave up after 8 attempts: ...`). A FAILED entry blocks later changes of the same activity so order is preserved. The Sync section shows pending and failed counts and the reasons; **Retry failed** gives all failed entries a fresh budget and runs a sync; **Discard failed** removes them (activities stay on the device).

The WorkManager worker returns `retry` for an offline outcome at most 4 times (`SyncWorker.MAX_WORKER_ATTEMPTS = 5`) and then `failure`. Entries keep their own budgets and next-attempt times; the next change, app start or Sync now resumes. AUTH_REQUIRED and terminal failures return `success` and wait for the user.

## Not covered

- Session RPE and laps are stored locally (schema v12) but are not in the sync contract (OI-155). The activity DTO has no field for them and the backend rejects unknown content hashes, so adding them is a contract version change.
- Documents are not owned per account (OI-154).
- The retry kinds, the 8-attempt budget, jitter, Retry-After and the 403/404 retry above apply to the activity outbox only. `DocumentSyncEngine` (workouts, plans, goal, profile) reports a retryable failure as `OFFLINE_RETRY` without a kind, budget or Retry-After, bounded only by the worker's five runs (OI-160).

## Document retries and deletion retention

Workouts, plans, goals and profiles are read and written in the active owner’s scope. Device-only data appears while signed out, and account transfer requires explicit consent. An account switch also invalidates the previous document view. Failed document payloads stay dirty, retain a per-payload budget and can be retried from You > Sync. Temporary refusals use the existing gateway budget. Confirmed document absence is distinct from an upstream HTTP 404.

The backend compacts old tombstones without changing feed revisions. A stale replica still receives deletions and cannot replay an old create under a retired ID. A goal’s stable ID can be set again after observing the exact deletion version. Uploaded RPE uses the metadata edit clock, including an explicit null to clear the rating. The first supplied list of marked laps is retained, with no change to legacy activity hashes.
