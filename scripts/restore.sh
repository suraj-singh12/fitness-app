#!/usr/bin/env bash
# Restores a dump made by backup.sh into a NEW, empty database and checks that the expected tables exist.
# Refuses to touch a database that already exists, so a restore can never overwrite live data by accident.
# Connection: PGHOST, PGPORT, PGUSER, PGPASSWORD. Usage: scripts/restore.sh <file.dump> <new-database-name>
# Optional: PG_BIN=<dir with createdb, pg_restore, psql>.
set -euo pipefail
dump="${1:?usage: restore.sh <file.dump> <new-database-name>}"
db="${2:?usage: restore.sh <file.dump> <new-database-name>}"
[[ "$db" =~ ^[A-Za-z0-9_]+$ ]] || { echo "database name must match [A-Za-z0-9_]+" >&2; exit 2; }
bin() { echo "${PG_BIN:+$PG_BIN/}$1"; }
[ -f "$dump" ] || { echo "dump not found: $dump" >&2; exit 2; }
if [ "$(PGDATABASE=postgres "$(bin psql)" -Atqc "SELECT 1 FROM pg_database WHERE datname = '$db'")" = 1 ]; then
  echo "database $db already exists; refusing to restore into it" >&2; exit 3
fi
PGDATABASE=postgres "$(bin createdb)" "$db"
"$(bin pg_restore)" --no-owner --no-privileges --exit-on-error --dbname="$db" "$dump"
tables="$(PGDATABASE="$db" "$(bin psql)" -Atqc "SELECT count(*) FROM information_schema.tables WHERE table_schema='public' AND table_name IN ('users','activities','activity_streams','sessions','flyway_schema_history')")"
[ "$tables" = 5 ] || { echo "restore verification failed: expected 5 core tables, found $tables" >&2; exit 4; }
echo "restored $dump into database $db"
