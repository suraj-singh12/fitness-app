"""Small stdlib-only HTTP client and activity builder shared by scripts/backend_e2e.py and scripts/backend_load.py.

The content hash is a port of SyncContractJson.contentHash (core-sync). It is verified by the server, so a wrong port shows up as REJECTED.
"""
import hashlib
import json
import urllib.error
import urllib.request

DEVICE = "e2e-device"
# Kotlin sorts streams by enum ordinal (StreamKind in core-sync), not alphabetically.
KINDS = ["LATITUDE", "LONGITUDE", "ALTITUDE", "HORIZONTAL_ACCURACY", "SPEED", "HEART_RATE", "POWER", "CADENCE"]


class Resp:
    def __init__(self, status, headers, raw):
        self.status, self.headers, self.raw = status, headers, raw

    @property
    def json(self):
        try:
            return json.loads(self.raw) if self.raw else None
        except ValueError:
            return None

    @property
    def text(self):
        return self.raw.decode("utf-8", "replace") if isinstance(self.raw, bytes) else str(self.raw)


def call(base, method, path, body=None, token=None, headers=None, raw_body=None, timeout=30):
    data = raw_body if raw_body is not None else (json.dumps(body).encode() if body is not None else None)
    req = urllib.request.Request(base + path, data=data, method=method)
    if data is not None:
        req.add_header("Content-Type", "application/json")
    if token:
        req.add_header("Authorization", "Bearer " + token)
    for k, v in (headers or {}).items():
        req.add_header(k, v)
    try:
        with urllib.request.urlopen(req, timeout=timeout) as r:
            return Resp(r.status, dict(r.headers), r.read())
    except urllib.error.HTTPError as e:
        return Resp(e.code, dict(e.headers), e.read())
    except (urllib.error.URLError, ConnectionError, TimeoutError) as e:
        return Resp(0, {}, str(e).encode())


def _num(v):
    # Kotlin Double.toString for the simple values used here: 47 -> "47.0", 47.00003 -> "47.00003", null -> "null".
    return "null" if v is None else repr(float(v))


def content_hash(a):
    s = "v1|%s|%d|%d" % (a["type"], a["startedAtMillis"], a["endedAtMillis"])
    for x in a["timing"]["segments"]:
        s += "|S%d,%d,%d,%d" % (x["index"], x["startedAtMillis"], x["endedAtMillis"], x["activeMillis"])
    for x in a["timing"]["pauses"]:
        s += "|P%d,%s,%d,%d,%d" % (x["index"], x["type"], x["startedAtMillis"], x["endedAtMillis"], x["durationMillis"])
    p = a.get("provenance")
    if p:
        s += "|M%s,%s" % (p["methodVersion"], p["inputHash"])
    for st in sorted(a.get("streams") or [], key=lambda k: KINDS.index(k["kind"])):
        s += "|K" + st["kind"]
        for t, v in zip(st["tMillis"], st["values"]):
            s += ";%d=%s" % (t, _num(v))
    return hashlib.sha256(s.encode()).hexdigest()


def activity(act_id, started, name="Run", kind="RUN", points=3, device=DEVICE, edited=None):
    """A valid activity with `points` one-second samples of latitude, longitude and heart rate."""
    t = [started + i * 1000 for i in range(points)]
    end = t[-1]
    a = {
        "id": act_id, "type": kind, "name": name, "notes": None, "deviceId": device,
        "startedAtMillis": started, "endedAtMillis": end, "editedAtMillis": edited or started + 100000, "zoneOffsetSeconds": 0,
        "summary": {"distanceMeters": 3.0 * points, "elevationLossMeters": 0, "activeMillis": end - started, "elevationGainMeters": 0, "elapsedMillis": end - started, "movingMillis": end - started},
        "timing": {"pauses": [], "discontinuities": [], "segments": [{"index": 0, "startedAtMillis": started, "endedAtMillis": end, "activeMillis": end - started}]},
        "streams": [
            {"kind": "LATITUDE", "unit": "deg", "source": "gps:fused", "tMillis": t, "values": [47.0 + i * 0.25 for i in range(points)]},
            {"kind": "LONGITUDE", "unit": "deg", "source": "gps:fused", "tMillis": t, "values": [8.0] * points},
            {"kind": "HEART_RATE", "unit": "bpm", "source": "ble:chest-strap", "tMillis": t, "values": [float(120 + i % 40) for i in range(points)]},
        ],
        "provenance": {"inputHash": "e2e-input", "methodVersion": "activity-calc/2", "parameters": {"activityType": kind}},
    }
    a["contentHash"] = content_hash(a)
    return a


def change(a, base_version=0, version=1, device=DEVICE):
    return {"id": a["id"], "deviceId": device, "baseVersion": base_version, "version": version, "deleted": False, "activity": a}


def push(base, token, changes, device=DEVICE):
    return call(base, "POST", "/api/v1/sync/push", {"schemaVersion": 1, "deviceId": device, "changes": changes}, token)
