#!/usr/bin/env bash
# End to end check of the real backend distribution against a persistent PostgreSQL, without Docker.
# Covers: registration, authentication, sessions, activity upload and download, account isolation, profile and training documents,
# sync and conflict handling, backend restart, persistence across restart, backup and restore (scripts/backup.sh, scripts/restore.sh),
# database outage and recovery, data and account deletion, rate limiting, and a log check. Writes a summary (no tokens, no personal data)
# to evidence/backend-e2e/summary.md. Exit code 0 only if every check passed.
#
# Usage: scripts/backend-e2e.sh            (needs Linux x86_64 and network once, to fetch the pinned PostgreSQL bundle)
# Env:   E2E_DIR (work dir, default /tmp/backend-e2e), E2E_PG_PORT (54330), E2E_PORT (18081), SKIP_BUILD=1, PG_BIN, KEEP=1
# The PostgreSQL data directory lives in E2E_DIR and is reused as one persistent database for the whole run. Auth is trust on 127.0.0.1
# (see scripts/test-postgres.sh), so the database password is configured but not enforced by the server.
set -uo pipefail
root="$(cd "$(dirname "$0")/.." && pwd)"
cd "$root"
export E2E_DIR="${E2E_DIR:-/tmp/backend-e2e}"
export PG_BIN="${PG_BIN:-$("$root/scripts/fetch-postgres-tools.sh")}"
export PG_DATA="$E2E_DIR/pgdata" PG_PORT="${E2E_PG_PORT:-54330}" PG_FSYNC=on
PORT="${E2E_PORT:-18081}"; PORT2=$((PORT + 1))
rm -rf "$E2E_DIR"; mkdir -p "$E2E_DIR" "$E2E_DIR/state"; chmod 755 "$E2E_DIR"
state="$E2E_DIR/state"; log="$E2E_DIR/backend.log"
export PGHOST=127.0.0.1 PGPORT="$PG_PORT" PGUSER=postgres PGDATABASE=fitness_e2e
bpid=""; bpid2=""

stop_backend() { for p in "$bpid" "$bpid2"; do [ -n "$p" ] && kill "$p" 2>/dev/null && wait "$p" 2>/dev/null; done; bpid=""; bpid2=""; }
cleanup() { stop_backend; [ "${KEEP:-0}" = 1 ] || "$root/scripts/test-postgres.sh" stop >/dev/null 2>&1; }
trap cleanup EXIT

if [ "${SKIP_BUILD:-0}" != 1 ] || [ ! -x backend/build/install/backend/bin/backend ]; then
  [ -f /projects/sandbox/.tc/env.sh ] && source /projects/sandbox/.tc/env.sh
  ./gradlew --no-daemon ${GRADLE_ARGS:-} :backend:installDist -q || { echo "build failed"; exit 1; }
fi

start_backend() { # port database logfile -> sets pid in $REPLY
  DATABASE_URL="jdbc:postgresql://127.0.0.1:$PG_PORT/$2" DATABASE_USER=postgres DATABASE_PASSWORD=e2e-unused PORT="$1" BIND_HOST=127.0.0.1 \
  AUTH_RATE_LIMIT_PER_MINUTE=30 REFRESH_REUSE_GRACE_SECONDS=2 BCRYPT_COST=10 \
    backend/build/install/backend/bin/backend >>"$3" 2>&1 &
  REPLY=$!
  for _ in $(seq 1 60); do curl -fsS "http://127.0.0.1:$1/health/ready" >/dev/null 2>&1 && return 0; sleep 1; done
  echo "backend did not become ready on port $1; see $3" >&2; return 1
}
step() { python3 scripts/backend_e2e.py "$1" "http://127.0.0.1:${2:-$PORT}" "$state" "${3:-}" || rc=1; }
rc=0
echo "== start PostgreSQL ($("$PG_BIN/postgres" --version)) data=$PG_DATA"
"$root/scripts/test-postgres.sh" start >/dev/null || { echo "postgres start failed"; exit 1; }
"$PG_BIN/psql" -d postgres -Atqc "CREATE DATABASE fitness_e2e" || exit 1

echo "== start backend"; start_backend "$PORT" fitness_e2e "$log" || exit 1; bpid=$REPLY
step before-restart

echo "== restart backend (SIGTERM, then start again on the same database)"
stop_backend; : >"$E2E_DIR/restart-marker"; start_backend "$PORT" fitness_e2e "$log" || exit 1; bpid=$REPLY
step after-restart

echo "== backup with scripts/backup.sh"
"$root/scripts/backup.sh" "$E2E_DIR/e2e.dump" || rc=1
step mutate
echo "== restore with scripts/restore.sh into a new database and start a second backend on it"
"$root/scripts/restore.sh" "$E2E_DIR/e2e.dump" fitness_e2e_restored || rc=1
if start_backend "$PORT2" fitness_e2e_restored "$E2E_DIR/backend-restored.log"; then bpid2=$REPLY; step after-restore "$PORT2"; else rc=1; fi
[ -n "$bpid2" ] && { kill "$bpid2"; wait "$bpid2" 2>/dev/null; bpid2=""; }
"$root/scripts/restore.sh" "$E2E_DIR/e2e.dump" fitness_e2e_restored >/dev/null 2>&1; code=$?
if [ "$code" = 3 ]; then echo "PASS restore refuses an existing database (exit 3)"; echo '{"step":"restore","check":"restore refuses to overwrite an existing database (exit 3)","result":"PASS","detail":""}' >>"$state/results.jsonl"
else echo "FAIL restore overwrite guard exit=$code"; echo '{"step":"restore","check":"restore refuses to overwrite an existing database (exit 3)","result":"FAIL","detail":"exit '$code'"}' >>"$state/results.jsonl"; rc=1; fi

echo "== database outage"
"$root/scripts/test-postgres.sh" stop >/dev/null
step db-down
"$root/scripts/test-postgres.sh" start >/dev/null || rc=1
step db-up

echo "== deletion and rate limit"
step deletion
step rate-limit
stop_backend
step log-check "$PORT" "$log"

python3 - "$state/results.jsonl" "$root/evidence/backend-e2e/summary.md" "$("$PG_BIN/postgres" --version)" <<'PY'
import json, sys, os, platform, datetime, subprocess
rows = [json.loads(l) for l in open(sys.argv[1])]
os.makedirs(os.path.dirname(sys.argv[2]), exist_ok=True)
p = sum(r["result"] == "PASS" for r in rows); f = len(rows) - p
rev = subprocess.run(["git", "rev-parse", "--short", "HEAD"], capture_output=True, text=True).stdout.strip()
out = ["# Backend end to end run", "",
       f"Date: {datetime.datetime.utcnow().strftime('%Y-%m-%d %H:%MZ')}. Revision: {rev} (working tree). Host: {platform.platform()}, {os.cpu_count()} CPUs. {sys.argv[3]}.",
       "Method: `scripts/backend-e2e.sh` starts a real PostgreSQL (fsync on), runs the `:backend:installDist` distribution against it and drives it over HTTP with `scripts/backend_e2e.py`.",
       "", f"Result: **{p} passed, {f} failed** of {len(rows)} checks.", "", "| Step | Check | Result |", "|---|---|---|"]
for r in rows:
    out.append(f"| {r['step']} | {r['check']} | {r['result']}{(' (' + r['detail'].replace('|', '/') + ')') if r['detail'] else ''} |")
open(sys.argv[2], "w").write("\n".join(out) + "\n")
print(f"{p} passed, {f} failed; summary: {sys.argv[2]}")
PY
[ "$rc" = 0 ] && grep -q '"result": "FAIL"' "$state/results.jsonl" && rc=1
exit $rc
