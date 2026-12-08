# Backend end to end run

Date: 2026-12-08 01:55Z. Revision: f62651b (working tree). Host: Linux-6.1.190-237.442.amzn2023.x86_64-x86_64-with-glibc2.34, 8 CPUs. postgres (PostgreSQL) 16.2.
Method: `scripts/backend-e2e.sh` starts a real PostgreSQL (fsync on), runs the `:backend:installDist` distribution against it and drives it over HTTP with `scripts/backend_e2e.py`.

Result: **114 passed, 0 failed** of 114 checks.

| Step | Check | Result |
|---|---|---|
| before-restart | health live | PASS |
| before-restart | health ready (database reachable) | PASS |
| before-restart | register A returns 201 and userId | PASS |
| before-restart | register B | PASS |
| before-restart | duplicate email (case insensitive) is 409 account_exists | PASS |
| before-restart | short password is 400 | PASS |
| before-restart | invalid email is 400 | PASS |
| before-restart | wrong password is 401 | PASS |
| before-restart | unknown email and wrong password answer identically | PASS |
| before-restart | login A, B and A second device | PASS |
| before-restart | A has two sessions, one marked current | PASS |
| before-restart | account endpoint returns email | PASS |
| before-restart | no token is 401 | PASS |
| before-restart | garbage token is 401 | PASS |
| before-restart | push 3 activities all ACCEPTED | PASS |
| before-restart | replaying the same push is DUPLICATE (idempotent) | PASS |
| before-restart | POST /activities creates (201) | PASS |
| before-restart | GET /activities/{id} returns streams and the same content hash | PASS |
| before-restart | includeStreams=false omits streams | PASS |
| before-restart | list is newest first, paged with cursor | PASS |
| before-restart | second page has the remaining 2 and no cursor | PASS |
| before-restart | type filter WALK returns 1 | PASS |
| before-restart | name search with SQL wildcard characters returns none, no error | PASS |
| before-restart | change feed from 0 returns 4 entries with gap free revisions | PASS |
| before-restart | B list is empty | PASS |
| before-restart | B cannot GET A's activity (404) | PASS |
| before-restart | B cannot DELETE A's activity (404) | PASS |
| before-restart | B change feed is empty | PASS |
| before-restart | B pushing A's id creates B's own copy (ids are per account), A's data unchanged | PASS |
| before-restart | profile create with ifVersion 0 gives version 1 | PASS |
| before-restart | stale profile write is 409 version_conflict | PASS |
| before-restart | unknown profile field is 400 | PASS |
| before-restart | out of range weight is 400 | PASS |
| before-restart | profile GET returns stored data | PASS |
| before-restart | B profile is empty | PASS |
| before-restart | create goal | PASS |
| before-restart | update goal with ifVersion | PASS |
| before-restart | stale ifVersion on goal is 409 | PASS |
| before-restart | B cannot read A's goal (404) | PASS |
| before-restart | create workout | PASS |
| before-restart | update workout with ifVersion | PASS |
| before-restart | stale ifVersion on workout is 409 | PASS |
| before-restart | B cannot read A's workout (404) | PASS |
| before-restart | create plan | PASS |
| before-restart | update plan with ifVersion | PASS |
| before-restart | stale ifVersion on plan is 409 | PASS |
| before-restart | B cannot read A's plan (404) | PASS |
| before-restart | delete goal then GET is 404 | PASS |
| before-restart | document feed carries a tombstone for the deleted goal and the profile | PASS |
| before-restart | edit with baseVersion 1 is ACCEPTED as version 2 | PASS |
| before-restart | concurrent older edit is CONFLICT_RESOLVED, server wins (last edit wins), both sides reported | PASS |
| before-restart | concurrent newer edit is CONFLICT_RESOLVED, client wins | PASS |
| before-restart | stored name is the newest edit | PASS |
| before-restart | changing immutable content is REJECTED | PASS |
| before-restart | wrong content hash is REJECTED | PASS |
| before-restart | tombstone push ACCEPTED | PASS |
| before-restart | deleted activity is 404 and absent from list | PASS |
| before-restart | edit after delete does not resurrect (not ACCEPTED as live) | PASS |
| before-restart | feed shows the tombstone | PASS |
| before-restart | malformed JSON is 400 | PASS |
| before-restart | JSON array instead of object is 400 | PASS |
| before-restart | body over 64 KiB on an ordinary endpoint is 413 | PASS |
| before-restart | wrong sync schemaVersion is 400 | PASS |
| before-restart | push missing fields is 400 | PASS |
| before-restart | limit=0 is 400 | PASS |
| before-restart | non numeric since is 400 | PASS |
| before-restart | unknown activity type filter is 400 | PASS |
| before-restart | non UUID document id is 404 | PASS |
| before-restart | unknown route is 404 JSON error | PASS |
| before-restart | responses carry no-store and nosniff | PASS |
| before-restart | refresh rotates tokens | PASS |
| before-restart | replay of a rotated refresh token after the grace window is 401 | PASS |
| before-restart | the whole session is revoked after reuse | PASS |
| before-restart | revoke allOthers works | PASS |
| before-restart | logout then token is 401 | PASS |
| after-restart | ready after restart | PASS |
| after-restart | access token issued before the restart still works | PASS |
| after-restart | activity feed is identical after restart | PASS |
| after-restart | document feed is identical after restart | PASS |
| after-restart | refresh token issued before restart still works | PASS |
| after-restart | login after restart | PASS |
| after-restart | push after restart is ACCEPTED | PASS |
| after-restart | revision numbering continues after restart without a gap | PASS |
| mutate | write after backup | PASS |
| after-restore | restored database: ready | PASS |
| after-restore | restored database: access token from before the backup still works | PASS |
| after-restore | restored database: activity feed equals the one at backup time | PASS |
| after-restore | restored database: document feed equals the one at backup time | PASS |
| after-restore | restored database: write made after the backup is absent | PASS |
| after-restore | restored database: activity content hash verifies | PASS |
| after-restore | restored database: password login works | PASS |
| restore | restore refuses to overwrite an existing database (exit 3) | PASS |
| db-down | liveness stays 200 while the database is down | PASS |
| db-down | readiness is 503 while the database is down | PASS |
| db-down | API answers 5xx while the database is down | PASS |
| db-down | the error body does not leak internals | PASS |
| db-down | error body is the JSON error shape | PASS |
| db-up | readiness recovers without restarting the backend | PASS |
| db-up | authenticated API works again | PASS |
| db-up | data intact after the outage | PASS |
| deletion | DELETE /sync/data with wrong password is 403 | PASS |
| deletion | DELETE /sync/data reports what it removed | PASS |
| deletion | activity list is empty afterwards | PASS |
| deletion | feed holds only tombstones without content | PASS |
| deletion | the account itself survives data deletion | PASS |
| deletion | account deletion with wrong password is 403 | PASS |
| deletion | account deletion | PASS |
| deletion | token of a deleted account is 401 | PASS |
| deletion | login of a deleted account is 401 | PASS |
| deletion | B is unaffected | PASS |
| rate-limit | auth endpoint rate limit returns 429 with Retry-After | PASS |
| log-check | backend log contains no issued token or password | PASS |
| log-check | backend log has JSON request records with method, path, status | PASS |
| log-check | backend log paths are templated (no ids) | PASS |
