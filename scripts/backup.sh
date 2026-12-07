#!/usr/bin/env bash
# Logical backup of the backend database in PostgreSQL custom format.
# Connection comes from the standard libpq variables: PGHOST, PGPORT, PGUSER, PGPASSWORD (or ~/.pgpass), PGDATABASE.
# Usage: scripts/backup.sh <output-file.dump>
# Optional: PG_BIN=<dir with pg_dump> when the client tools are not on PATH.
set -euo pipefail
out="${1:?usage: backup.sh <output-file.dump>}"
: "${PGDATABASE:?set PGDATABASE}"
pg_dump="${PG_BIN:+$PG_BIN/}pg_dump"
umask 077
tmp="$out.partial"
"$pg_dump" --format=custom --no-owner --no-privileges --file="$tmp"
mv "$tmp" "$out"
echo "backup written: $out ($(wc -c < "$out") bytes)"
