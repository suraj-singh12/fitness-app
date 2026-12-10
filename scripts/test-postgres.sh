#!/usr/bin/env bash
# Starts or stops a throwaway real PostgreSQL for the backend integration tests, without Docker.
# Usage: [PG_BIN=/path/to/postgres/bin] scripts/test-postgres.sh start|stop|status
# PostgreSQL refuses to run as root, so under root the server is started as PG_RUN_AS (default ecs-user).
# Prints the environment variables the tests read. Auth is trust on 127.0.0.1 only, for local test use.
set -euo pipefail
# PG_BIN defaults to the pinned, checksum-verified bundle from scripts/fetch-postgres-tools.sh (Linux x86_64 only).
PG_BIN="${PG_BIN:-$("$(dirname "$0")/fetch-postgres-tools.sh")}"
PG_DATA="${PG_DATA:-${TMPDIR:-/tmp}/backend-test-pg}"
PG_PORT="${PG_PORT:-54329}"
PG_RUN_AS="${PG_RUN_AS:-ecs-user}"
PG_FSYNC="${PG_FSYNC:-off}"   # set PG_FSYNC=on for durability or performance measurements
run() { if [ "$(id -u)" = 0 ]; then runuser -u "$PG_RUN_AS" -- "$@"; else "$@"; fi; }
case "${1:-}" in
  start)
    if [ ! -d "$PG_DATA" ]; then
      mkdir -p "$PG_DATA"; [ "$(id -u)" = 0 ] && chown "$PG_RUN_AS" "$PG_DATA"
      run "$PG_BIN/initdb" -D "$PG_DATA" -U postgres --auth=trust -E UTF8 >/dev/null
    fi
    run "$PG_BIN/pg_ctl" -D "$PG_DATA" -o "-p $PG_PORT -c listen_addresses=127.0.0.1 -c unix_socket_directories=$PG_DATA -c fsync=$PG_FSYNC" -l "$PG_DATA/server.log" -w start >/dev/null
    echo "export BACKEND_TEST_PG_URL=jdbc:postgresql://127.0.0.1:$PG_PORT/postgres"
    echo "export BACKEND_TEST_PG_USER=postgres"
    echo "export BACKEND_TEST_PG_PASSWORD=unused-with-trust-auth"
    echo "export BACKEND_TEST_PG_BIN=$PG_BIN"
    ;;
  stop) run "$PG_BIN/pg_ctl" -D "$PG_DATA" -m fast stop ;;
  status) run "$PG_BIN/pg_ctl" -D "$PG_DATA" status ;;
  *) echo "usage: $0 start|stop|status" >&2; exit 2 ;;
esac
