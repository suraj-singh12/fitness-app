# Backup and restore

Backups are logical dumps (`pg_dump` custom format) of the whole database: accounts, sessions, activities, streams, documents and the Flyway history. Dumps contain personal data and password hashes. Store them encrypted and treat them like the database.

## Back up

```sh
export PGHOST=127.0.0.1 PGPORT=5432 PGUSER=fitness PGDATABASE=fitness PGPASSWORD='<password>'
scripts/backup.sh backups/fitness-$(date +%F).dump
```

The script writes to a temporary file and renames it, so a failed dump never replaces a good one. The file is created with mode 600. With Docker Compose run it inside the postgres container (`docker compose exec postgres pg_dump -Fc -U fitness fitness > backups/x.dump`) or install the PostgreSQL client tools on the host.

Schedule it (cron or a systemd timer) at least daily and copy dumps off the host. Test a restore after changing PostgreSQL versions.

## Restore

Restoring always goes into a new, empty database, so a mistaken run cannot overwrite live data:

```sh
scripts/restore.sh backups/fitness-2026-01-01.dump fitness_restored
```

The script refuses an existing database, restores with `--exit-on-error`, and checks that the core tables exist. To make the restored copy live, stop the backend, point `DATABASE_URL` at `fitness_restored` (or rename the databases), and start the backend. Flyway then applies any migrations newer than the dump.

## Tested

`BackupRestoreTest` creates an account, an activity with streams and a goal, runs `scripts/backup.sh`, restores with `scripts/restore.sh` into a second database, confirms a second restore into the same name is refused (exit code 3), starts the backend on the restored database, and verifies login, the change feed (content hash recomputed from the returned activity), the goal and that a pre-backup access token still works. It ran against PostgreSQL 16.2 with `pg_dump` 16.2.

Not tested: restoring a dump taken from a different PostgreSQL major version, point-in-time recovery (write-ahead log archiving), and automated scheduling.
