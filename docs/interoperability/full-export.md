# Full export and encrypted backup

## Format `recovered-fitness-export`, version 1

One JSON document with `format`, `version`, `exportedAtMillis`, `activities[]` and `routes[]`. Each activity holds id, type, start and end, name, notes, edit time, metrics, splits, timing (segments, pauses, discontinuities), provenance, `points[]` (time, latitude, longitude and the optional altitude, accuracy, speed) and `sensorSamples[]` (time, sensor type, value, unit, metadata such as RR intervals). Optional values are omitted or null, never zero.

Writing is deterministic: fixed key order, sorted provenance parameters and shortest exact number text, so the same data always gives the same bytes. Reading rejects other formats and versions with `FullExport.FormatException`. Monotonic clock anchors are process local and are not exported.

Optional activity fields `sessionRpe`, `manual` and `laps` are written only when present and read as optional, so version 1 files stay valid and unchanged data exports byte for byte as before (see `docs/algorithms/sport-taxonomy.md`).

Not included: goals, integration export markers, recovery diagnostics, in-progress recordings, sync outbox. Goals are one row and can be added when needed.

## Backup

`BackupCrypto` wraps the export in the passphrase container described in ADR 0012. `AppDataExporter` in the app reads the database (`collect`), writes the plain export or the encrypted backup, and restores (`restoreBackup`). There is no screen for these yet: the functions are tested, the UI wiring is open (OI-130).

Restore adds activities and routes whose ids do not exist and leaves existing rows untouched, because original observations are immutable. Running it twice therefore changes nothing. Activities deleted after the backup was taken come back when the backup is restored. If sync is on, restored activities have no known server version and should be queued through `SyncCoordinator.enable` style backfill.

## Evidence

`BackupTest` (core-export) and `AppBackupTest` (Robolectric): save activities with sensor samples and a route in SQLite, back up, restore into an empty database, and compare the plain export of both databases byte for byte and the loaded `RecordedActivity` objects for equality. Wrong passphrase, damaged and truncated files leave the target database empty.

Encrypted backups may also contain a `trainingDocuments` array with an owner scope, kind, ID, name and document data. With sync off it contains device-only documents. With sync on it can also contain the active account’s documents. Restore only accepts device-only or matching-account documents. Existing rows take precedence, restored documents are not automatically queued for upload, and retry state and session tokens are never exported. Older backups without this field still restore. Plain JSON export remains unchanged.
