# ADR 0015: Account and server scoped sync ownership

Status: accepted (engineering decision, awaiting owner review). Supersedes the "reset and re-upload everything" rule of the 2026-12-07 review follow-up.

## Context

Until schema v13 the sync bookkeeping (`sync_outbox`, `sync_versions`, `sync_state`, and the `version` and `dirty` columns of documents) described one server account. Signing in to another account or server reset it and then queued every activity on the device. Three defects followed.

1. Activities recorded before sign in, and activities pulled from a previous account, were uploaded to whichever account signed in next without asking. On a shared or handed-over phone this moves one person's location history into another person's account.
2. The sign in flow ended the current session before the new credentials were checked. A typo signed the user out of the account they were using.
3. A 403, 404 or 408 from the server was retried without limit, and the WorkManager worker retried without limit.

## Decision

**Ownership.** An activity is local-only unless a row in `sync_membership(scope, activity_id, origin)` says otherwise. A `scope` is the SHA-256 of `server address | email` (`SyncCoordinator.accountKeyFor`), so one email on two servers is two scopes. `origin` is one of:

| origin | meaning |
|---|---|
| `CONSENT` | local-only activity the user agreed to upload (consent dialog) |
| `NEW_WHILE_SYNCING` | recorded while signed in with sync on |
| `PULLED` | received from the account's change feed |
| `LEGACY` | assigned from pre-v14 bookkeeping |

**Scoped bookkeeping.** `sync_outbox`, `sync_versions` and `sync_state` carry the scope. Every read and write of `SqliteSyncOutbox` and `AppDocumentStore` (document cursor) is limited to the current scope, so switching never resets, merges or sends another account's queue. Returning to an account finds its queue, versions and cursors intact, which also prevents duplicate uploads.

**Documents.** Workouts, plans, the goal and the profile are single device-wide stores, so they are not owned per account. When the scope changes they are made not-dirty with server version 0, so nothing is uploaded implicitly. Edits made afterwards mark them dirty as usual. The consent dialog can include the existing ones.

**Consent.** Signing in never queues existing local data. `previewLocalMigration()` counts local-only activities and the categories they contain (GPS location, heart rate, power or cadence, notes) and the documents. The user confirms or declines. `migrateLocalData()` writes the membership rows, queues the creates and records the consent in `sync_consent_log`. Activities that belong to another account (any membership row) are never offered.

**Switching.** `YouViewModel.signIn` authenticates against an in-memory candidate token store. Only after success are the stored tokens replaced, the scope switched and the old server session ended (best effort). A refused password, an unreachable server, a crash in the transport or an abandoned attempt leaves the previous session, queue and data unchanged.

**Logout.** Default: tokens cleared, sync off, all activities stay and are visible, the account's queue is retained for a later return. Optional removal deletes only activities that the server has acknowledged (no queued or failed change); the rest stay as local-only, and the account's bookkeeping is dropped.

**Deletion.** Synchronized-data deletion (`DELETE /api/v1/sync/data`) and account deletion (`DELETE /api/v1/account`) both need the password. A refusal changes nothing locally. On success the device copies stay local-only unless the user also asks to remove them.

**Errors.** `FailureKind` and `RetryPolicy` in `core-sync` (docs/architecture/synchronization-semantics.md).

## Amendment 2026-12-08 (review of PR #14)

- **Legacy rows are never adopted.** Version 13 bookkeeping (scope `''`) is not re-labelled with the account key of the next sign in. Doing so gave the previous account's queue, versions and memberships to a different account (confirmed hole). Rows stay under `''` and are used only while no account key is set (the upgraded session that built them). The cost is that unsent changes of that old session are stranded. Test: `AccountIsolationTest` (upgraded install, different account).
- **403 and 404 are retried a few times before they are parked.** A proxy or gateway can answer them transiently (deployments), and a wrong server is still found quickly: `RetryPolicy.refusalAttempts` is 3, with the normal jittered backoff, then the batch is FAILED for the user to retry. 409 stays terminal at once. Test: `ErrorClassificationTest`.
- **Document sync keeps the old rule.** `DocumentSyncEngine` has no per-entry budget or Retry-After handling; it is bounded only by the worker's five runs. See OI-160.

## Consequences

- Switching accounts leaves the previous account's pending changes unsent until the user signs in to that account again. The UI shows pending and failed counts.
- Pulled activities of account A remain on the device after switching to B and are hidden from B's offer, not removed. Removal is an explicit logout choice.
- Documents cannot be removed per account (no ownership column). See OI-154.
- Session replacement and network sync share a process-wide lock, including worker instances. The app durably disables sync before changing credentials. The vault commits both encrypted tokens together, then sync commits the server, account key and enabled flag in one preference write. An interrupted replacement requires sign-in before any upload can resume. The previous account queue stays under its original key. The open document-ownership work remains tracked by OI-154.
