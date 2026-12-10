# ADR 0014: Document and profile sync

## Status

Accepted

## Context

Workouts, plans, the weekly goal and the athlete profile live on the device with dirty flags (schema v11 and v13). The backend already stored goals, workouts, plans and a profile through REST, but only as plain rows: there was no way for a second device to learn what changed, and a delete removed the row without a trace. Activities have their own feed and conflict rules (ADR 0008) that fit immutable recordings and last-writer-wins names, not whole documents.

## Decision

**A separate feed.** `GET /api/v1/sync/documents?since=&limit=` returns the latest state of every document and the profile changed after a per-user revision. Revisions come from `sync_counters.last_doc_revision`, which is separate from the activity revision, so the activity feed, its cursor and existing clients are unchanged. Every write takes the next revision inside the write's transaction after locking the counter row, so writers of one user are serialised and a rejected conditional write rolls its number back. Migration V2 gives existing rows revisions in creation order.

**Tombstones.** Deleting a document keeps the row with `deleted = true` and bumps the version and revision. The REST list, read and quota ignore tombstones. Creating the same id again revives it with the next version, so no device sees a version go backwards.

**Writes are conditional.** The client sends `ifVersion` with every update. A mismatch is `409 version_conflict`. Creating an id that exists is `409 exists`. The profile accepts `ifVersion` too (0 means none yet).

**Conflict policy.** The server's version wins. A workout or plan edit that loses is saved on the device as a new document named "(this device)", so the work is not lost. A goal or profile edit that loses is reported with the lost value in the sync message, because those are single values per athlete. Identical content on both sides is not a conflict (compared as canonical JSON). An edit of a document another device deleted restores it. Last-writer-wins by clock was rejected because device clocks differ and the server clock is not comparable with them.

**Fixed ids for single values.** The goal id is derived from the fixed text `recovered-fitness:goal:weekly-distance` (a name based UUID), so two devices that set the goal before meeting edit one server document. The profile uses id `profile`.

**Client rules.** The document engine lives in `core-sync` (`DocumentSyncEngine`) behind two small interfaces, so it is tested on the JVM without Android and against the real backend. It pushes dirty documents first, then pulls. A pulled change for a document with local edits is skipped; the push that follows meets the version check. A document becomes clean only if it still holds what was sent, so an edit made during the request is sent next time. A remote document the app cannot read, or a profile outside the app's limits, is skipped and never stored.

## Consequences

Two devices converge on one goal, one profile and the same workouts and plans. The profile is replaced as a whole, so a field changed on two devices is not merged. A lost goal or profile edit is only shown in the sync message of the last run. Revisions are never reused, and the feed is paged by revision, so a long offline period costs a longer catch-up but no data. Sync of RPE, laps and the manual flag of activities is still open (OI-140).
