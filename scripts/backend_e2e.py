#!/usr/bin/env python3
"""End to end scenario steps for scripts/backend-e2e.sh. Stdlib only.

Usage: backend_e2e.py <step> <base-url> <state-dir> [extra]
Steps: before-restart, after-restart, after-restore, mutate, db-down, db-up, deletion, rate-limit, log-check <logfile>
Each check is appended to <state-dir>/results.jsonl as PASS or FAIL. The exit code is 1 when any check of the step failed.
State (tokens, ids) stays in <state-dir>/state.json and is never copied to evidence/.
"""
import hashlib
import json
import os
import sys
import time

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from backend_client import call, activity, change, push  # noqa: E402

step, base, sdir = sys.argv[1], sys.argv[2], sys.argv[3]
extra = sys.argv[4] if len(sys.argv) > 4 else None
STATE = os.path.join(sdir, "state.json")
RESULTS = os.path.join(sdir, "results.jsonl")
state = json.load(open(STATE)) if os.path.exists(STATE) else {}
failed = 0


def check(name, ok, detail=""):
    global failed
    if not ok:
        failed += 1
    print(("PASS " if ok else "FAIL ") + name + ((" :: " + str(detail)) if (detail and not ok) else ""))
    with open(RESULTS, "a") as f:
        f.write(json.dumps({"step": step, "check": name, "result": "PASS" if ok else "FAIL", "detail": "" if ok else str(detail)[:300]}) + "\n")


def save():
    json.dump(state, open(STATE, "w"))


def error_code(r):
    j = r.json
    return j.get("error", {}).get("code") if isinstance(j, dict) else None


def login(email, label="e2e"):
    r = call(base, "POST", "/api/v1/auth/login", {"email": email, "password": PW, "deviceLabel": label})
    return r


def feed_digest(token, path="/api/v1/sync/changes"):
    """Digest of the whole activity change feed (ids, versions, revisions, content hashes), paged."""
    since, entries = 0, []
    while True:
        r = call(base, "GET", f"{path}?since={since}&limit=50", token=token)
        if r.status != 200:
            return None
        j = r.json
        entries += [(c["revision"], c["id"], c["version"], c["deleted"], (c.get("activity") or {}).get("contentHash")) for c in j["changes"]]
        since = j["nextRevision"]
        if not j["hasMore"]:
            break
    return hashlib.sha256(json.dumps(entries).encode()).hexdigest(), len(entries)


def doc_digest(token):
    since, entries = 0, []
    while True:
        r = call(base, "GET", f"/api/v1/sync/documents?since={since}&limit=100", token=token)
        if r.status != 200:
            return None
        j = r.json
        entries += [(c["revision"], c["kind"], c["id"], c["version"], c["deleted"], json.dumps(c.get("data"), sort_keys=True)) for c in j["changes"]]
        since = j["nextRevision"]
        if not j["hasMore"]:
            break
    return hashlib.sha256(json.dumps(entries).encode()).hexdigest(), len(entries)


import atexit, traceback  # noqa: E402


def _crash(t, v, tb):
    traceback.print_exception(t, v, tb)
    check("step crashed: " + t.__name__, False, str(v))


sys.excepthook = _crash
atexit.register(lambda: (save(), sys.stdout.flush()))
PW = "e2e-Password-1234"
T0 = 1700000000000

if step == "before-restart":
    suffix = str(int(time.time()))
    ea, eb = f"alice{suffix}@example.test", f"bob{suffix}@example.test"
    state.update(emailA=ea, emailB=eb)

    # health
    check("health live", call(base, "GET", "/health/live").status == 200)
    check("health ready (database reachable)", call(base, "GET", "/health/ready").status == 200)

    # registration and authentication
    r = call(base, "POST", "/api/v1/auth/register", {"email": ea, "password": PW})
    check("register A returns 201 and userId", r.status == 201 and r.json and "userId" in r.json, r.text)
    check("register B", call(base, "POST", "/api/v1/auth/register", {"email": eb, "password": PW}).status == 201)
    check("duplicate email (case insensitive) is 409 account_exists", (lambda x: x.status == 409 and error_code(x) == "account_exists")(call(base, "POST", "/api/v1/auth/register", {"email": ea.upper(), "password": PW})))
    check("short password is 400", call(base, "POST", "/api/v1/auth/register", {"email": "x@example.test", "password": "short"}).status == 400)
    check("invalid email is 400", call(base, "POST", "/api/v1/auth/register", {"email": "not-an-email", "password": PW}).status == 400)
    check("wrong password is 401", call(base, "POST", "/api/v1/auth/login", {"email": ea, "password": "wrong-password-1"}).status == 401)
    ru = call(base, "POST", "/api/v1/auth/login", {"email": "nobody@example.test", "password": "wrong-password-1"})
    rw = call(base, "POST", "/api/v1/auth/login", {"email": ea, "password": "wrong-password-1"})
    check("unknown email and wrong password answer identically", ru.status == rw.status == 401 and ru.json == rw.json)
    la, lb, la2 = login(ea, "phone"), login(eb, "phone"), login(ea, "tablet")
    check("login A, B and A second device", la.status == lb.status == la2.status == 200 and "accessToken" in la.json)
    A, B, A2 = la.json, lb.json, la2.json
    state.update(A=A, B=B, A2=A2)
    ta, tb = A["accessToken"], B["accessToken"]

    # sessions
    s = call(base, "GET", "/api/v1/auth/sessions", token=ta)
    check("A has two sessions, one marked current", s.status == 200 and len(s.json["sessions"]) == 2 and sum(1 for x in s.json["sessions"] if x["current"]) == 1, s.text)
    check("account endpoint returns email", call(base, "GET", "/api/v1/account", token=ta).json.get("email") == ea)
    check("no token is 401", call(base, "GET", "/api/v1/account").status == 401)
    check("garbage token is 401", call(base, "GET", "/api/v1/account", token="x" * 43).status == 401)

    # activity upload
    acts = [activity(f"00000000-0000-4000-8000-00000000000{i}", T0 + i * 86400000, name=f"Run {i}", points=3 + i) for i in range(1, 4)]
    state["acts"] = [a["id"] for a in acts]
    r = push(base, ta, [change(a) for a in acts])
    check("push 3 activities all ACCEPTED", r.status == 200 and [x["status"] for x in r.json["results"]] == ["ACCEPTED"] * 3, r.text)
    r2 = push(base, ta, [change(a) for a in acts])
    check("replaying the same push is DUPLICATE (idempotent)", r2.status == 200 and [x["status"] for x in r2.json["results"]] == ["DUPLICATE"] * 3, r2.text)
    r = call(base, "POST", "/api/v1/activities", activity("00000000-0000-4000-8000-0000000000a1", T0 + 9 * 86400000, name="REST upload", kind="WALK"), ta)
    check("POST /activities creates (201)", r.status == 201, r.text)
    state["acts"].append("00000000-0000-4000-8000-0000000000a1")

    # download
    g = call(base, "GET", f"/api/v1/activities/{acts[0]['id']}", token=ta)
    got = g.json["activity"] if g.json and "activity" in g.json else {}
    check("GET /activities/{id} returns streams and the same content hash", g.status == 200 and got.get("contentHash") == acts[0]["contentHash"] and len(got.get("streams", [])) == 3, g.text[:300])
    check("includeStreams=false omits streams", not call(base, "GET", f"/api/v1/activities/{acts[0]['id']}?includeStreams=false", token=ta).json["activity"].get("streams"))
    lst = call(base, "GET", "/api/v1/activities?limit=2", token=ta)
    check("list is newest first, paged with cursor", lst.status == 200 and len(lst.json["items"]) == 2 and lst.json["nextCursor"], lst.text[:300])
    page2 = call(base, "GET", "/api/v1/activities?limit=2&cursor=" + lst.json["nextCursor"], token=ta)
    check("second page has the remaining 2 and no cursor", len(page2.json["items"]) == 2 and page2.json["nextCursor"] is None, page2.text[:300])
    check("type filter WALK returns 1", len(call(base, "GET", "/api/v1/activities?type=WALK", token=ta).json["items"]) == 1)
    check("name search with SQL wildcard characters returns none, no error", (lambda x: x.status == 200 and x.json["items"] == [])(call(base, "GET", "/api/v1/activities?q=%25%27%3B--", token=ta)))
    ch = call(base, "GET", "/api/v1/sync/changes?since=0&limit=50", token=ta)
    check("change feed from 0 returns 4 entries with gap free revisions", ch.status == 200 and [c["revision"] for c in ch.json["changes"]] == [1, 2, 3, 4], ch.text[:300])

    # account isolation
    check("B list is empty", call(base, "GET", "/api/v1/activities", token=tb).json["items"] == [])
    check("B cannot GET A's activity (404)", call(base, "GET", f"/api/v1/activities/{acts[0]['id']}", token=tb).status == 404)
    check("B cannot DELETE A's activity (404)", call(base, "DELETE", f"/api/v1/activities/{acts[0]['id']}", token=tb).status == 404)
    check("B change feed is empty", call(base, "GET", "/api/v1/sync/changes?since=0", token=tb).json["changes"] == [])
    rb = push(base, tb, [change(acts[0])])
    check("B pushing A's id creates B's own copy (ids are per account), A's data unchanged", rb.status == 200 and rb.json["results"][0]["status"] == "ACCEPTED" and call(base, "GET", f"/api/v1/activities/{acts[0]['id']}", token=ta).json["activity"]["name"] == "Run 1")

    # profile, goals, workouts, plans
    p = call(base, "PUT", "/api/v1/profile", {"displayName": "Alice", "weightKg": 61.5, "preferredUnits": "METRIC", "ifVersion": 0}, ta)
    check("profile create with ifVersion 0 gives version 1", p.status == 200 and p.json["version"] == 1, p.text)
    check("stale profile write is 409 version_conflict", error_code(call(base, "PUT", "/api/v1/profile", {"displayName": "Stale", "ifVersion": 0}, ta)) == "version_conflict")
    check("unknown profile field is 400", call(base, "PUT", "/api/v1/profile", {"nope": 1}, ta).status == 400)
    check("out of range weight is 400", call(base, "PUT", "/api/v1/profile", {"weightKg": 5}, ta).status == 400)
    check("profile GET returns stored data", call(base, "GET", "/api/v1/profile", token=ta).json["profile"].get("displayName") == "Alice")
    check("B profile is empty", call(base, "GET", "/api/v1/profile", token=tb).json["version"] == 0)
    ids = {}
    for path, kind in (("goals", "goal"), ("workouts", "workout"), ("plans", "plan")):
        c = call(base, "POST", f"/api/v1/{path}", {"name": f"My {kind}", "data": {"target": 10, "unit": "km"}}, ta)
        check(f"create {kind}", c.status == 201 and c.json["version"] == 1, c.text)
        ids[path] = c.json["id"]
        u = call(base, "PUT", f"/api/v1/{path}/{ids[path]}", {"name": f"My {kind} v2", "data": {"target": 12}, "ifVersion": 1}, ta)
        check(f"update {kind} with ifVersion", u.status == 200 and u.json["version"] == 2, u.text)
        check(f"stale ifVersion on {kind} is 409", error_code(call(base, "PUT", f"/api/v1/{path}/{ids[path]}", {"name": "x", "ifVersion": 1}, ta)) == "version_conflict")
        check(f"B cannot read A's {kind} (404)", call(base, "GET", f"/api/v1/{path}/{ids[path]}", token=tb).status == 404)
    state["docs"] = ids
    dd = call(base, "DELETE", f"/api/v1/goals/{ids['goals']}", token=ta)
    check("delete goal then GET is 404", dd.status == 200 and call(base, "GET", f"/api/v1/goals/{ids['goals']}", token=ta).status == 404)
    df = call(base, "GET", "/api/v1/sync/documents?since=0&limit=100", token=ta)
    check("document feed carries a tombstone for the deleted goal and the profile", df.status == 200 and any(c["deleted"] and c["kind"] == "goal" for c in df.json["changes"]) and any(c["kind"] == "profile" for c in df.json["changes"]), df.text[:300])

    # sync conflict handling
    a1 = acts[1]
    e1 = dict(a1, name="Edited on tablet", editedAtMillis=T0 + 5_000_000_000, deviceId="tablet")
    r = push(base, ta, [change(e1, 1, 2, "tablet")], "tablet")
    check("edit with baseVersion 1 is ACCEPTED as version 2", r.json["results"][0]["status"] == "ACCEPTED" and r.json["results"][0]["serverVersion"] == 2, r.text)
    stale_old = dict(a1, name="Older edit on phone", editedAtMillis=T0 + 1_000_000_000, deviceId="phone")
    r = push(base, ta, [change(stale_old, 1, 2, "phone")], "phone")
    x = r.json["results"][0]
    check("concurrent older edit is CONFLICT_RESOLVED, server wins (last edit wins), both sides reported", x["status"] == "CONFLICT_RESOLVED" and x["conflict"]["winner"] == "SERVER" and x["conflict"]["client"]["name"] == "Older edit on phone", r.text)
    stale_new = dict(a1, name="Newer edit on phone", editedAtMillis=T0 + 9_000_000_000, deviceId="phone")
    r = push(base, ta, [change(stale_new, 1, 2, "phone")], "phone")
    x = r.json["results"][0]
    check("concurrent newer edit is CONFLICT_RESOLVED, client wins", x["status"] == "CONFLICT_RESOLVED" and x["conflict"]["winner"] == "CLIENT", r.text)
    check("stored name is the newest edit", call(base, "GET", f"/api/v1/activities/{a1['id']}", token=ta).json["activity"]["name"] == "Newer edit on phone")
    tampered = activity(acts[2]["id"], T0 + 777, name="Different content")
    r = push(base, ta, [change(tampered, 1, 2)])
    check("changing immutable content is REJECTED", r.json["results"][0]["status"] == "REJECTED", r.text)
    badhash = dict(activity("00000000-0000-4000-8000-0000000000b1", T0 + 5), contentHash="0" * 64)
    r = push(base, ta, [change(badhash)])
    check("wrong content hash is REJECTED", r.json["results"][0]["status"] == "REJECTED", r.text)
    dele = {"id": acts[2]["id"], "deviceId": "phone", "baseVersion": 1, "version": 2, "deleted": True, "deletedAtMillis": T0 + 10}
    r = push(base, ta, [dele], "phone")
    check("tombstone push ACCEPTED", r.json["results"][0]["status"] == "ACCEPTED", r.text)
    check("deleted activity is 404 and absent from list", call(base, "GET", f"/api/v1/activities/{acts[2]['id']}", token=ta).status == 404 and acts[2]["id"] not in [i["id"] for i in call(base, "GET", "/api/v1/activities?limit=100", token=ta).json["items"]])
    r = push(base, ta, [change(acts[2], 2, 3)])
    check("edit after delete does not resurrect (not ACCEPTED as live)", call(base, "GET", f"/api/v1/activities/{acts[2]['id']}", token=ta).status == 404, r.text)
    cf = call(base, "GET", "/api/v1/sync/changes?since=0&limit=50", token=ta)
    check("feed shows the tombstone", any(c["id"] == acts[2]["id"] and c["deleted"] for c in cf.json["changes"]))

    # bad input
    check("malformed JSON is 400", call(base, "POST", "/api/v1/auth/login", raw_body=b"{not json").status == 400)
    check("JSON array instead of object is 400", call(base, "POST", "/api/v1/auth/login", raw_body=b"[1,2]").status == 400)
    check("body over 64 KiB on an ordinary endpoint is 413", call(base, "PUT", "/api/v1/profile", raw_body=b'{"displayName":"' + b"a" * 70000 + b'"}', token=ta).status == 413)
    check("wrong sync schemaVersion is 400", call(base, "POST", "/api/v1/sync/push", {"schemaVersion": 99, "deviceId": "d", "changes": []}, ta).status == 400)
    check("push missing fields is 400", call(base, "POST", "/api/v1/sync/push", {"schemaVersion": 1}, ta).status == 400)
    check("limit=0 is 400", call(base, "GET", "/api/v1/activities?limit=0", token=ta).status == 400)
    check("non numeric since is 400", call(base, "GET", "/api/v1/sync/changes?since=abc", token=ta).status == 400)
    check("unknown activity type filter is 400", call(base, "GET", "/api/v1/activities?type=NOPE", token=ta).status == 400)
    check("non UUID document id is 404", call(base, "GET", "/api/v1/goals/not-a-uuid", token=ta).status == 404)
    check("unknown route is 404 JSON error", (lambda x: x.status == 404 and error_code(x) == "not_found")(call(base, "GET", "/nope")))
    check("responses carry no-store and nosniff", (lambda h: h.get("Cache-Control") == "no-store" and h.get("X-Content-Type-Options") == "nosniff")(call(base, "GET", "/health/live").headers))

    # refresh rotation and reuse detection (the script sets REFRESH_REUSE_GRACE_SECONDS=2)
    rf = call(base, "POST", "/api/v1/auth/refresh", {"refreshToken": A2["refreshToken"]})
    check("refresh rotates tokens", rf.status == 200 and rf.json["refreshToken"] != A2["refreshToken"], rf.text)
    time.sleep(3)
    replay = call(base, "POST", "/api/v1/auth/refresh", {"refreshToken": A2["refreshToken"]})
    check("replay of a rotated refresh token after the grace window is 401", replay.status == 401, replay.text)
    check("the whole session is revoked after reuse", call(base, "GET", "/api/v1/account", token=rf.json["accessToken"]).status == 401)
    ro = call(base, "POST", "/api/v1/auth/revoke", {"allOthers": True}, ta)
    check("revoke allOthers works", ro.status == 200, ro.text)
    check("logout then token is 401", call(base, "POST", "/api/v1/auth/logout", token=lb.json["accessToken"]).status == 200 and call(base, "GET", "/api/v1/account", token=lb.json["accessToken"]).status == 401)
    state["B"] = login(eb, "phone").json
    state["feedA"] = feed_digest(ta)
    state["docsA"] = doc_digest(ta)
    save()

elif step == "after-restart":
    ta = state["A"]["accessToken"]
    check("ready after restart", call(base, "GET", "/health/ready").status == 200)
    check("access token issued before the restart still works", call(base, "GET", "/api/v1/account", token=ta).status == 200)
    check("activity feed is identical after restart", feed_digest(ta) == tuple(state["feedA"]), (feed_digest(ta), state["feedA"]))
    check("document feed is identical after restart", doc_digest(ta) == tuple(state["docsA"]))
    rf = call(base, "POST", "/api/v1/auth/refresh", {"refreshToken": state["B"]["refreshToken"]})
    check("refresh token issued before restart still works", rf.status == 200, rf.text)
    if rf.status == 200:
        state["B"] = rf.json
    fresh = login(state["emailA"], "after-restart")
    check("login after restart", fresh.status == 200)
    state["A"] = fresh.json
    ta = fresh.json["accessToken"]
    a = activity("00000000-0000-4000-8000-0000000000c1", T0 + 20 * 86400000, name="After restart")
    r = push(base, ta, [change(a)])
    check("push after restart is ACCEPTED", r.json["results"][0]["status"] == "ACCEPTED", r.text)
    prev_max = max(c[0] for c in [(x["revision"],) for x in call(base, "GET", "/api/v1/sync/changes?since=0&limit=50", token=ta).json["changes"]] if c[0] != r.json["results"][0]["serverRevision"])
    check("revision numbering continues after restart without a gap", r.json["results"][0]["serverRevision"] == prev_max + 1, r.text)
    state["feedA"] = feed_digest(ta)
    state["docsA"] = doc_digest(ta)
    save()

elif step == "mutate":
    # Data written after the backup was taken. The restored copy must not contain it.
    ta = state["A"]["accessToken"]
    a = activity("00000000-0000-4000-8000-0000000000d1", T0 + 30 * 86400000, name="After backup")
    check("write after backup", push(base, ta, [change(a)]).json["results"][0]["status"] == "ACCEPTED")
    state["postBackupId"] = a["id"]
    save()

elif step == "after-restore":
    ta = state["A"]["accessToken"]
    check("restored database: ready", call(base, "GET", "/health/ready").status == 200)
    check("restored database: access token from before the backup still works", call(base, "GET", "/api/v1/account", token=ta).status == 200)
    check("restored database: activity feed equals the one at backup time", feed_digest(ta) == tuple(state["feedA"]), (feed_digest(ta), state["feedA"]))
    check("restored database: document feed equals the one at backup time", doc_digest(ta) == tuple(state["docsA"]))
    check("restored database: write made after the backup is absent", call(base, "GET", f"/api/v1/activities/{state['postBackupId']}", token=ta).status == 404)
    g = call(base, "GET", f"/api/v1/activities/{state['acts'][0]}", token=ta)
    check("restored database: activity content hash verifies", g.status == 200 and g.json["activity"]["contentHash"] == activity(state["acts"][0], T0 + 86400000, name="Run 1", points=4)["contentHash"], g.text[:200])
    check("restored database: password login works", login(state["emailA"], "restored").status == 200)

elif step == "db-down":
    ta = state["A"]["accessToken"]
    check("liveness stays 200 while the database is down", call(base, "GET", "/health/live").status == 200)
    rd = call(base, "GET", "/health/ready")
    check("readiness is 503 while the database is down", rd.status == 503, rd.status)
    r = call(base, "GET", "/api/v1/activities", token=ta, timeout=40)
    leak = any(w in r.text.lower() for w in ("jdbc", "postgres", "hikari", "exception", "password", "127.0.0.1"))
    check("API answers 5xx while the database is down", 500 <= r.status < 600, r.status)
    check("the error body does not leak internals", not leak, r.text[:200])
    check("error body is the JSON error shape", isinstance(r.json, dict) and "error" in r.json, r.text[:200])

elif step == "db-up":
    ta = state["A"]["accessToken"]
    ok = False
    for _ in range(60):
        if call(base, "GET", "/health/ready").status == 200:
            ok = True
            break
        time.sleep(1)
    check("readiness recovers without restarting the backend", ok)
    check("authenticated API works again", call(base, "GET", "/api/v1/activities", token=ta).status == 200)
    check("data intact after the outage", feed_digest(ta) is not None and feed_digest(ta)[1] >= 1)

elif step == "deletion":
    ta, tb = state["A"]["accessToken"], state["B"]["accessToken"]
    check("DELETE /sync/data with wrong password is 403", call(base, "DELETE", "/api/v1/sync/data", {"password": "wrong-password-1"}, ta).status == 403)
    r = call(base, "DELETE", "/api/v1/sync/data", {"password": PW}, ta)
    check("DELETE /sync/data reports what it removed", r.status == 200 and r.json["deletedActivities"] >= 1 and r.json["deletedDocuments"] >= 1 and r.json["profileCleared"] is True, r.text)
    check("activity list is empty afterwards", call(base, "GET", "/api/v1/activities", token=ta).json["items"] == [])
    cf = call(base, "GET", "/api/v1/sync/changes?since=0&limit=50", token=ta).json["changes"]
    check("feed holds only tombstones without content", all(c["deleted"] and not c.get("activity") for c in cf), cf[:1])
    check("the account itself survives data deletion", call(base, "GET", "/api/v1/account", token=ta).status == 200)
    check("account deletion with wrong password is 403", call(base, "DELETE", "/api/v1/account", {"password": "wrong-password-1"}, ta).status == 403)
    check("account deletion", call(base, "DELETE", "/api/v1/account", {"password": PW}, ta).status == 200)
    check("token of a deleted account is 401", call(base, "GET", "/api/v1/account", token=ta).status == 401)
    check("login of a deleted account is 401", login(state["emailA"]).status == 401)
    check("B is unaffected", call(base, "GET", "/api/v1/account", token=tb).status == 200 and len(call(base, "GET", "/api/v1/activities", token=tb).json["items"]) == 1)

elif step == "rate-limit":
    codes = [call(base, "POST", "/api/v1/auth/login", {"email": "rl@example.test", "password": "wrong-password-1"}) for _ in range(40)]
    first429 = next((i for i, r in enumerate(codes) if r.status == 429), None)
    check("auth endpoint rate limit returns 429 with Retry-After", first429 is not None and codes[first429].headers.get("Retry-After") is not None, [r.status for r in codes][:15])

elif step == "log-check":
    text = open(extra, errors="replace").read()
    secrets = []
    for k in ("A", "B", "A2"):
        for f in ("accessToken", "refreshToken"):
            if k in state and f in state[k]:
                secrets.append(state[k][f])
    leaked = [s[:6] for s in secrets if s in text] + ([PW] if PW in text else [])
    check("backend log contains no issued token or password", not leaked, leaked)
    recs = [json.loads(l) for l in text.splitlines() if l.startswith("{") and '"event"' in l]
    check("backend log has JSON request records with method, path, status", any(r.get("event") == "request" and "method" in r and "status" in r for r in recs), len(recs))
    check("backend log paths are templated (no ids)", not any("0000-4000" in r.get("path", "") for r in recs))

else:
    print("unknown step", step)
    sys.exit(2)

sys.exit(1 if failed else 0)
