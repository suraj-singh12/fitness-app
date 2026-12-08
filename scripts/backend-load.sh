#!/usr/bin/env bash
# Bounded, reproducible load test of the backend distribution against a real PostgreSQL (fsync on). Writes evidence/backend-load/result.md.
# Usage: scripts/backend-load.sh [users] [threads] [requests-per-thread] [seed-activities-per-user]     defaults: 8 16 250 200 (4000 requests)
# Env: E2E_DIR, E2E_PG_PORT, E2E_PORT, SKIP_BUILD=1, BCRYPT_COST (default 12, the production default), DATABASE_POOL_SIZE (default 10)
# Per-user and per-address rate limits are raised for the run, because all load comes from one address; everything else uses defaults.
set -uo pipefail
root="$(cd "$(dirname "$0")/.." && pwd)"; cd "$root"
users="${1:-8}"; threads="${2:-16}"; reqs="${3:-250}"; seed="${4:-200}"
export E2E_DIR="${E2E_DIR:-/tmp/backend-load}" PG_BIN="${PG_BIN:-$("$root/scripts/fetch-postgres-tools.sh")}"
export PG_DATA="$E2E_DIR/pgdata" PG_PORT="${E2E_PG_PORT:-54331}" PG_FSYNC=on
PORT="${E2E_PORT:-18090}"
rm -rf "$E2E_DIR"; mkdir -p "$E2E_DIR"; chmod 755 "$E2E_DIR"
bpid=""; trap '[ -n "$bpid" ] && kill "$bpid" 2>/dev/null; "$root/scripts/test-postgres.sh" stop >/dev/null 2>&1' EXIT
if [ "${SKIP_BUILD:-0}" != 1 ] || [ ! -x backend/build/install/backend/bin/backend ]; then
  [ -f /projects/sandbox/.tc/env.sh ] && source /projects/sandbox/.tc/env.sh
  ./gradlew --no-daemon ${GRADLE_ARGS:-} :backend:installDist -q || exit 1
fi
"$root/scripts/test-postgres.sh" start >/dev/null || exit 1
"$PG_BIN/psql" -h 127.0.0.1 -p "$PG_PORT" -U postgres -d postgres -Atqc "CREATE DATABASE fitness_load" || exit 1
DATABASE_URL="jdbc:postgresql://127.0.0.1:$PG_PORT/fitness_load" DATABASE_USER=postgres DATABASE_PASSWORD=unused PORT="$PORT" BIND_HOST=127.0.0.1 \
  AUTH_RATE_LIMIT_PER_MINUTE=100000 API_RATE_LIMIT_PER_MINUTE=1000000 BCRYPT_COST="${BCRYPT_COST:-12}" DATABASE_POOL_SIZE="${DATABASE_POOL_SIZE:-10}" \
  JAVA_OPTS="${JAVA_OPTS:-}" backend/build/install/backend/bin/backend >"$E2E_DIR/backend.log" 2>&1 &
bpid=$!
for _ in $(seq 1 60); do curl -fsS "http://127.0.0.1:$PORT/health/ready" >/dev/null 2>&1 && break; sleep 1; done
# The start script execs java, so $bpid is the JVM.
python3 scripts/backend_load.py "http://127.0.0.1:$PORT" "$bpid" "$users" "$threads" "$reqs" "$seed" "$E2E_DIR/result.json"; rc=$?
"$PG_BIN/psql" -h 127.0.0.1 -p "$PG_PORT" -U postgres -d fitness_load -Atqc "SELECT 'db size '||pg_size_pretty(pg_database_size('fitness_load'))||', activities '||(SELECT count(*) FROM activities)||', stream rows '||(SELECT count(*) FROM activity_streams)" | tee "$E2E_DIR/dbsize.txt"
mkdir -p evidence/backend-load
python3 - "$E2E_DIR/result.json" "$E2E_DIR/dbsize.txt" evidence/backend-load/result.md "$("$PG_BIN/postgres" --version)" "$users $threads $reqs $seed" <<'PY'
import json, sys, os, platform, datetime, subprocess
r = json.load(open(sys.argv[1])); db = open(sys.argv[2]).read().strip()
cpu = next((l.split(":", 1)[1].strip() for l in open("/proc/cpuinfo") if l.startswith("model name")), "unknown")
mem = next(int(l.split()[1]) // 1024 for l in open("/proc/meminfo") if l.startswith("MemTotal"))
rev = subprocess.run(["git", "rev-parse", "--short", "HEAD"], capture_output=True, text=True).stdout.strip()
o = ["# Backend load test", "",
     f"Date: {datetime.datetime.utcnow().strftime('%Y-%m-%d %H:%MZ')}. Revision: {rev} (working tree). Command: `scripts/backend-load.sh {sys.argv[5]}`.",
     f"Hardware: {os.cpu_count()} logical CPUs ({cpu}), {mem} MiB RAM, {platform.platform()}. Client, backend JVM and PostgreSQL ({sys.argv[4]}, fsync on) all ran on this one machine, so the client competes with the server for CPU. Loopback network, no TLS.",
     "Backend: default configuration (pool 10, bcrypt cost 12) except rate limits raised so a single address is not throttled.", "",
     f"Workload: {r['users']} users, {r['threads']} client threads, {r['requests']} measured requests after seeding {r['seedActivitiesPerUser']} activities per user (60 points each; setup took {r['setupSeconds']} s and is not measured). Mix: 40% list, 20% change feed page, 15% get, 10% push (60 points), 5% each profile put, document feed, goal create.", "",
     f"Throughput: {r['requestsPerSecond']} requests/s over {r['wallSeconds']} s. Errors: {r['errorCount']} {r['errors'] or ''}.",
     f"Backend process: CPU avg {r['backendCpuPercentAvg']:.0f}% of one core (peak 1 s sample {r['backendCpuPercentPeak']:.0f}%), {r['backendCpuSeconds']} CPU s, RSS peak {r['backendRssMiBPeak']:.0f} MiB.", f"Database after the run: {db}.", "",
     "| Request | n | p50 ms | p95 ms | p99 ms | max ms |", "|---|---|---|---|---|---|"]
for k, v in r["latencyMs"].items():
    o.append(f"| {k} | {v['n']} | {v['p50']} | {v['p95']} | {v['p99']} | {v['max']} |")
a = r["allLatencyMs"]; o.append(f"| all | {r['requests']} | {a['p50']} | {a['p95']} | {a['p99']} | |")
o += ["", "Limits of this measurement: one run, single machine, Python client threads (GIL-bound client), no network latency, no TLS, small data set. It shows the service handles this mix without errors and gives a baseline; it is not a capacity guarantee."]
open(sys.argv[3], "w").write("\n".join(o) + "\n")
PY
exit $rc
