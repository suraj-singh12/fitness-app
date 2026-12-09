# Deletion semantics

| Action | Local device | Server | Backups and exports |
|---|---|---|---|
| Delete one activity or all activities | Row and dependent rows (points, splits, segments, pauses, discontinuities, provenance, export markers) are removed by foreign key cascade, sensor samples by trigger, in one transaction. | If sync is on and the server knows the activity, a delete tombstone is queued in `sync_outbox` (it has no foreign key, so it outlives the activity) and sent as a change with `deleted=true`. The server keeps a tombstone so other devices learn about the deletion (ADR 0008). | Not touched. Existing files and encrypted backups still contain the activity and restoring one brings it back. |
| Delete while offline | Same as above. | The tombstone stays queued and is retried with backoff. Nothing is lost on process death. | |
| Delete on another device | The pulled tombstone deletes the local activity and its sensor samples. | | |
| Edit name or notes | Original observations are not rewritten. | Sent as a metadata change, last writer wins by edit time (ADR 0008). | |
| Sign out | Tokens are removed from the device. Local data, the outbox and the sync bookkeeping stay. | The app first calls `POST /api/v1/auth/logout`, so the refresh token that is being discarded stops working. If the server cannot be reached the session stays valid until its refresh token expires (30 days by default) and the app says so. | |
| Sign in to another account or server | Local activities stay. The outbox, the known server versions, both change cursors and the server versions and dirty flags of workouts, plans, the goal and the profile are reset, then local data is queued for the new account. The previous account's session is ended first. | Nothing is sent to the previous server. Local data, including activities that came from the previous account, is uploaded to the new one. | |
| Delete the server account | Local data is unchanged. | All server data of the account is removed (see the backend docs). | |
| Share or export to a file | | | The copy leaves the app and cannot be recalled. |

Sync is off by default and queues nothing until the user enables it. Turning sync off does not delete anything on the server. Tombstones are not pruned by the server yet (OI-126). A document tombstone has an empty name and data, the same as an activity tombstone, so no personal text survives a deletion on the server.

## Account and synchronized-data deletion (ADR 0015)

- `DELETE /api/v1/sync/data` (password required) turns the account's activities and documents into tombstones with new revisions, erases streams, names, notes and content, and blanks the profile. The account and its sessions remain. Other devices learn of the deletion on their next pull; their local copies are deleted by the normal tombstone rule only if the activity belongs to that account on that device.
- `DELETE /api/v1/account` (password required) hard-deletes the account, sessions and all data.
- In both cases the app keeps the device copies as local-only unless the user also chose to remove the account's activities. A refused request (wrong password, 401, network) changes nothing on the device.
- Logging out never deletes server data. The optional removal on logout deletes only activities the server has acknowledged.

The backend moves tombstones older than 30 days into compact tables. These store only owner, ID, version, feed revision and deletion time. It does not discard stale-client history. Account deletion cascades the compact records. Maintenance also removes sessions whose tokens both expired, or that were revoked for more than a day.
