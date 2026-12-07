# Deletion semantics

| Action | Local device | Server | Backups and exports |
|---|---|---|---|
| Delete one activity or all activities | Row and dependent rows (points, splits, segments, pauses, discontinuities, provenance, export markers) are removed by foreign key cascade, sensor samples by trigger, in one transaction. | If sync is on and the server knows the activity, a delete tombstone is queued in `sync_outbox` (it has no foreign key, so it outlives the activity) and sent as a change with `deleted=true`. The server keeps a tombstone so other devices learn about the deletion (ADR 0008). | Not touched. Existing files and encrypted backups still contain the activity and restoring one brings it back. |
| Delete while offline | Same as above. | The tombstone stays queued and is retried with backoff. Nothing is lost on process death. | |
| Delete on another device | The pulled tombstone deletes the local activity and its sensor samples. | | |
| Edit name or notes | Original observations are not rewritten. | Sent as a metadata change, last writer wins by edit time (ADR 0008). | |
| Delete the server account | Local data is unchanged. | All server data of the account is removed (see the backend docs). | |
| Share or export to a file | | | The copy leaves the app and cannot be recalled. |

Sync is off by default and queues nothing until the user enables it. Turning sync off does not delete anything on the server. Tombstones are not pruned by the server yet (OI-126).
