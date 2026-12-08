#!/usr/bin/env python3
"""Bounded load test of the backend over HTTP. Stdlib only. Called by scripts/backend-load.sh.

Usage: backend_load.py <base-url> <backend-pid> <users> <threads> <requests-per-thread> <seed-activities-per-user> <output.json>
Each thread acts as one user (users are shared round robin) and runs a fixed mix:
  40% GET /activities?limit=25   20% GET /sync/changes (cursor from a recent revision)   15% GET /activities/{id}
  10% POST /sync/push (one new activity, 60 points)   5% PUT /profile   5% GET /sync/documents   5% POST /goals
Latency is measured per request on the client. CPU and RSS of the backend process are sampled from /proc once a second.
"""
import json
import os
import random
import statistics
import sys
import threading
import time

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from backend_client import call, activity, change, push  # noqa: E402

base, pid, n_users, n_threads, n_req, seed, out = sys.argv[1], int(sys.argv[2]), int(sys.argv[3]), int(sys.argv[4]), int(sys.argv[5]), int(sys.argv[6]), sys.argv[7]
PW = "load-Password-1234"
T0 = 1_600_000_000_000
tick = os.sysconf("SC_CLK_TCK")


def proc_cpu_rss():
    with open(f"/proc/{pid}/stat") as f:
        parts = f.read().rsplit(")", 1)[1].split()
    cpu = (int(parts[11]) + int(parts[12])) / tick
    with open(f"/proc/{pid}/status") as f:
        rss = next(int(l.split()[1]) for l in f if l.startswith("VmRSS"))
    return cpu, rss / 1024.0


# ---- setup: users and seed data (not part of the measurement) ----
t_setup = time.time()
users = []
for i in range(n_users):
    email = f"load{int(time.time())}-{i}@example.test"
    assert call(base, "POST", "/api/v1/auth/register", {"email": email, "password": PW}).status == 201
    tok = call(base, "POST", "/api/v1/auth/login", {"email": email, "password": PW}).json["accessToken"]
    for b in range(0, seed, 25):
        ch = [change(activity("%08x-0000-4000-8000-%012x" % (i, k), T0 + k * 3_600_000, name=f"Seed {k}", points=60)) for k in range(b, min(seed, b + 25))]
        r = push(base, tok, ch)
        assert r.status == 200, r.text
    users.append({"email": email, "token": tok, "seq": seed, "lock": threading.Lock()})
setup_s = time.time() - t_setup

# ---- measurement ----
lat = {}
errors = {}
lock = threading.Lock()


def record(name, ms, status):
    with lock:
        lat.setdefault(name, []).append(ms)
        if not (200 <= status < 300):
            errors[f"{name} {status}"] = errors.get(f"{name} {status}", 0) + 1


def worker(idx):
    rnd = random.Random(idx)
    u = users[idx % len(users)]
    uid = idx % len(users)
    for _ in range(n_req):
        x = rnd.random()
        t = time.perf_counter()
        if x < 0.40:
            name, r = "list", call(base, "GET", "/api/v1/activities?limit=25", token=u["token"])
        elif x < 0.60:
            name, r = "changes", call(base, "GET", f"/api/v1/sync/changes?since={max(0, seed - 50)}&limit=50", token=u["token"])
        elif x < 0.75:
            k = rnd.randrange(seed)
            name, r = "get", call(base, "GET", "/api/v1/activities/%08x-0000-4000-8000-%012x" % (uid, k), token=u["token"])
        elif x < 0.85:
            with u["lock"]:
                k = u["seq"]; u["seq"] += 1
            name = "push"
            r = push(base, u["token"], [change(activity("%08x-0000-4000-8000-%012x" % (uid, k), T0 + k * 3_600_000, name=f"Load {k}", points=60))])
        elif x < 0.90:
            name, r = "profile put", call(base, "PUT", "/api/v1/profile", {"displayName": "Load", "weightKg": 50 + rnd.random() * 30}, u["token"])
        elif x < 0.95:
            name, r = "documents feed", call(base, "GET", "/api/v1/sync/documents?since=0&limit=50", token=u["token"])
        else:
            name, r = "goal create", call(base, "POST", "/api/v1/goals", {"name": "g", "data": {"n": rnd.random()}}, u["token"])
        record(name, (time.perf_counter() - t) * 1000, r.status)


samples = []
stop = threading.Event()


def sampler():
    c0, _ = proc_cpu_rss(); t0 = time.time()
    while not stop.wait(1.0):
        c1, rss = proc_cpu_rss(); t1 = time.time()
        samples.append((100.0 * (c1 - c0) / (t1 - t0), rss)); c0, t0 = c1, t1


cpu_start, _ = proc_cpu_rss()
st = threading.Thread(target=sampler); st.start()
t_start = time.time()
ths = [threading.Thread(target=worker, args=(i,)) for i in range(n_threads)]
[t.start() for t in ths]; [t.join() for t in ths]
wall = time.time() - t_start
stop.set(); st.join()
cpu_end, rss_end = proc_cpu_rss()


def pct(v, p):
    v = sorted(v); return v[min(len(v) - 1, int(p / 100 * len(v)))]


total = sum(len(v) for v in lat.values())
result = {
    "users": n_users, "threads": n_threads, "requests": total, "seedActivitiesPerUser": seed, "pointsPerPushedActivity": 60,
    "wallSeconds": round(wall, 2), "requestsPerSecond": round(total / wall, 1), "setupSeconds": round(setup_s, 1),
    "errors": errors, "errorCount": sum(errors.values()),
    "backendCpuSeconds": round(cpu_end - cpu_start, 1), "backendCpuPercentAvg": round(100 * (cpu_end - cpu_start) / wall, 0),
    "backendCpuPercentPeak": round(max((s[0] for s in samples), default=0), 0), "backendRssMiBPeak": round(max((s[1] for s in samples), default=0), 0), "backendRssMiBEnd": round(rss_end, 0),
    "latencyMs": {k: {"n": len(v), "p50": round(pct(v, 50), 1), "p95": round(pct(v, 95), 1), "p99": round(pct(v, 99), 1), "max": round(max(v), 1)} for k, v in sorted(lat.items())},
    "allLatencyMs": {"p50": round(pct(sum(lat.values(), []), 50), 1), "p95": round(pct(sum(lat.values(), []), 95), 1), "p99": round(pct(sum(lat.values(), []), 99), 1)},
}
json.dump(result, open(out, "w"), indent=1)
print(json.dumps(result, indent=1))
sys.exit(1 if result["errorCount"] else 0)
