#!/usr/bin/env python3
"""Independent generator of golden fixtures for core-analytics.

Deliberately shares no code with the Kotlin implementation and uses different algorithms where practical:
per-second grids and brute-force window scans instead of segment arithmetic, fine time grids instead of closed-form
window endpoints, closed-form textbook formulas for load metrics. Only the Python standard library is used.

Usage: python3 tools/golden/generate_analytics_fixtures.py  (writes core-analytics/src/test/resources/golden/analytics-golden.json)
Deterministic: all pseudo-random data comes from random.Random with fixed seeds.
"""
import bisect, json, math, random, pathlib, datetime

OUT = pathlib.Path(__file__).resolve().parents[2] / "core-analytics/src/test/resources/golden/analytics-golden.json"
R = 6371000.0


def haversine(la1, lo1, la2, lo2):
    p1, p2 = math.radians(la1), math.radians(la2)
    dl = math.radians(((lo2 - lo1 + 540.0) % 360.0) - 180.0)
    h = math.sin((p2 - p1) / 2) ** 2 + math.cos(p1) * math.cos(p2) * math.sin(dl / 2) ** 2
    return 2 * R * math.asin(min(1.0, math.sqrt(h)))


def held_per_second(samples, max_gap, end):
    """value held at each integer second t in [0,end): None when missing. samples = [(t, v|None)]."""
    arr = [None] * end
    for i, (t, v) in enumerate(samples):
        if v is None:
            continue
        nxt = samples[i + 1][0] if i + 1 < len(samples) else end
        stop = min(nxt, t + max_gap, end)
        for s in range(t, stop):
            arr[s] = v
    return arr


def make_hr(seed, n, gaps, base=140, drift=0.0):
    rnd = random.Random(seed)
    out = []
    for t in range(n):
        if any(a <= t < b for a, b in gaps):
            continue
        out.append((t, round(base + drift * t + rnd.uniform(-3, 3), 1)))
    return out


def cases():
    c = {}

    # ---- activity calculation: distance, elevation, splits (reuses ActivityCalculator) ----
    rnd = random.Random(11)
    pts = []
    lat, lon, alt = 47.0, 8.0, 400.0
    t0 = 1_700_000_000_000
    for i in range(700):
        speed = 5.0 + 0.4 * math.sin(i / 25.0)
        lat += speed * 1.0 / 111194.9266  # roughly 1 s of northward travel; exact distance is recomputed below
        lon += 0.00001 * math.sin(i / 40.0)
        alt += 0.35 * math.sin(i / 17.0) + (0.12 if i < 200 else -0.1)
        acc = 8.0 if i % 97 != 50 else 80.0  # one poor fix that must be rejected
        pts.append([t0 + i * 1000, lat, lon, round(alt, 3), acc])
    pts[300][1] += 0.05  # teleport (about 5.5 km in 1 s): rejected as implausible, run policy 15 m/s
    acc_pts, rejected, prev = [], 0, None
    for p in pts:
        if p[4] > 50.0:
            rejected += 1; continue
        if prev is not None:
            dt = (p[0] - prev[0]) / 1000.0
            if dt <= 0 or haversine(prev[1], prev[2], p[1], p[2]) / dt > 15.0:
                rejected += 1; continue
        acc_pts.append(p); prev = p
    dist = 0.0; ref = None; gain = loss = 0.0; cum = [0.0]
    for i, p in enumerate(acc_pts):
        if i > 0:
            dist += haversine(acc_pts[i - 1][1], acc_pts[i - 1][2], p[1], p[2])
        cum.append(dist)
        a = p[3]
        if ref is None:
            ref = a
        elif a - ref >= 2.0:
            gain += a - ref; ref = a
        elif a - ref <= -2.0:
            loss += ref - a; ref = a
    cum = cum[1:]
    split_times = []
    for k in range(1, int(dist // 1000) + 1):
        j = bisect.bisect_left(cum, k * 1000.0)
        d0, d1 = cum[j - 1], cum[j]
        t = acc_pts[j - 1][0] + (k * 1000.0 - d0) / (d1 - d0) * (acc_pts[j][0] - acc_pts[j - 1][0])
        split_times.append(t)
    durations = [(b - a) / 1000.0 for a, b in zip([acc_pts[0][0]] + split_times[:-1], split_times)]
    c["activity"] = {"points": pts, "expected": {"distanceMeters": dist, "gainMeters": gain, "lossMeters": loss, "rejected": rejected,
                     "splitDurationsSec": durations}, "tolerance": {"distanceMeters": 0.01, "elevation": 1e-6, "splitSec": 0.01}}

    # ---- smoothing ----
    ts = [(i * 2, None if i in (5, 6, 7, 8) else round(10 + math.sin(i), 3)) for i in range(20)]
    w = 8.0
    sm = []
    for t, _ in ts:
        vals = [v for (u, v) in ts if abs(u - t) <= w / 2 and v is not None]
        sm.append(sum(vals) / len(vals) if vals else None)
    c["smoothing"] = {"samples": ts, "windowSec": w, "expected": sm, "tolerance": 1e-9}

    # ---- stationary ----
    rnd = random.Random(5)
    dp = [(0, 0.0)]
    d = 0.0
    for t in range(1, 200):
        v = 3.0 if (t < 40 or 90 <= t < 120 or t >= 160) else 0.05
        if 120 <= t < 135:
            v = 0.0
        d += v
        if 140 <= t < 152:
            continue  # data gap of 13 s, over the 10 s limit
        dp.append((t, d))
    runs, start, end = [], None, None
    for i in range(1, len(dp)):
        dt = dp[i][0] - dp[i - 1][0]
        still = dt <= 10 and (dp[i][1] - dp[i - 1][1]) / dt < 0.3
        if still:
            if start is None: start = dp[i - 1][0]
            end = dp[i][0]
        else:
            if start is not None and end - start >= 10: runs.append([start, end])
            start = None
    if start is not None and end - start >= 10: runs.append([start, end])
    c["stationary"] = {"points": dp, "speedThresholdMps": 0.3, "minDurationSec": 10, "maxGapSec": 10, "expected": runs}

    # ---- best efforts by distance: fine grid brute force ----
    rnd = random.Random(21)
    t, d, series = 0, 0.0, [(0, 0.0)]
    for t in range(1, 1500):
        v = 3.2 + 1.3 * (1 if 600 <= t < 900 else 0) + rnd.uniform(-0.3, 0.3)
        d += max(v, 0.0)
        series.append((t, d))
    times = [s[0] for s in series]; ds = [s[1] for s in series]

    def dist_at(x):
        j = bisect.bisect_right(times, x) - 1
        if j >= len(times) - 1: return ds[-1]
        return ds[j] + (ds[j + 1] - ds[j]) * (x - times[j]) / (times[j + 1] - times[j])
    efforts = {}
    for target in (400.0, 1000.0, 3000.0):
        best = None
        step = 0.01
        s = 0.0
        while s <= times[-1]:
            need = dist_at(s) + target
            if need <= ds[-1]:
                # bisection for the first time at which distance reaches need
                lo, hi = s, float(times[-1])
                for _ in range(60):
                    mid = (lo + hi) / 2
                    if dist_at(mid) >= need: hi = mid
                    else: lo = mid
                if best is None or hi - s < best: best = hi - s
            s += step
        efforts[str(target)] = best
    c["bestEffortDistance"] = {"series": series, "maxGapSec": 10, "expected": efforts, "toleranceSec": 0.02}
    # series with a data gap in the fastest stretch: window must be rejected
    gapseries = [(t, 4.0 * t) for t in range(0, 300)] + [(t, 4.0 * t) for t in range(330, 600)]
    c["bestEffortGap"] = {"series": gapseries, "targetMeters": 800.0, "maxGapSec": 10,
                          # 800 m at 4 m/s is 200 s. Gap t=299..330 (31 s) invalidates windows crossing it; best valid is 200 s.
                          "expectedSec": 200.0}

    # ---- best mean (per-second integer brute force) ----
    rnd = random.Random(31)
    pw = [(t, float(round(180 + (120 if 300 <= t < 480 else 0) + rnd.uniform(-20, 20)))) for t in range(900) if not (600 <= t < 615)]
    grid = held_per_second(pw, 5, 900)
    bm = {}
    for T in (60, 180, 300):
        best = None
        for s in range(0, 900 - T + 1):
            win = grid[s:s + T]
            if any(x is None for x in win): continue
            m = sum(win) / T
            if best is None or m > best: best = m
        bm[str(T)] = best
    c["bestMean"] = {"samples": pw, "maxGapSec": 5, "endSec": 900, "expected": bm, "tolerance": 1e-9}

    # ---- PR detection ----
    c["personalRecords"] = {"candidates": {"1000": 250.0, "5000": 1300.0, "10000": 2700.0}, "previous": {"1000": 255.0, "5000": 1300.0},
                            "higherIsBetter": False,
                            "expected": [{"key": "10000", "isFirst": True}, {"key": "1000", "isFirst": False, "previous": 255.0}]}

    # ---- sRPE ----
    c["sessionRpe"] = {"rpe": 6.0, "durationSec": 3300.0, "expected": 6.0 * 55.0}

    # ---- HR based load ----
    hr = make_hr(41, 3600, [(1000, 1010)], base=100, drift=0.025)
    g = held_per_second(hr, 5, 3600)
    hrmax, rest = 190.0, 50.0
    zsec = [0] * 6
    for x in g:
        if x is None: continue
        f = x / hrmax
        z = 0 if f < 0.5 else 1 if f < 0.6 else 2 if f < 0.7 else 3 if f < 0.8 else 4 if f < 0.9 else 5
        zsec[z] += 1
    edwards = sum(z * s for z, s in enumerate(zsec)) / 60.0
    covered = sum(1 for x in g if x is not None)

    def banister(a, b):
        tot = 0.0
        for x in g:
            if x is None: continue
            r = min(1.0, max(0.0, (x - rest) / (hrmax - rest)))
            tot += (1 / 60.0) * r * a * math.exp(b * r)
        return tot
    c["hrLoad"] = {"samples": hr, "maxGapSec": 5, "endSec": 3600, "hrMax": hrmax, "hrRest": rest,
                   "expected": {"edwards": edwards, "banisterMale": banister(0.64, 1.92), "banisterFemale": banister(0.86, 1.67),
                                "coverage": covered / 3600.0, "zoneSeconds": zsec}, "tolerance": 1e-9}
    # coverage-gated: only 50% of the window has HR data
    c["hrLoadSparse"] = {"samples": [(t, 150.0) for t in range(0, 1800)], "maxGapSec": 5, "endSec": 3600, "hrMax": hrmax}

    # ---- zones (power) ----
    rnd = random.Random(51)
    pz = [(t, float(round(rnd.uniform(100, 420)))) for t in range(1200)]
    ftp = 280.0
    bounds = [0.55, 0.75, 0.90, 1.05, 1.20, 1.50]
    zs = [0] * 7
    for _, v in pz:
        r = v / ftp
        z = sum(1 for b in bounds if r >= b)
        zs[z] += 1
    c["powerZones"] = {"samples": pz, "endSec": 1200, "maxGapSec": 5, "ftp": ftp, "expected": zs}

    # ---- EWMA, monotony ----
    start = datetime.date(2024, 3, 1)
    rnd = random.Random(61)
    hist = {}
    for i in range(70):
        day = start + datetime.timedelta(days=i)
        if 30 <= i < 38:
            continue  # missing history
        hist[day.isoformat()] = None if i % 5 == 4 else float(round(rnd.uniform(30, 120)))  # None = rest
    end = start + datetime.timedelta(days=69)
    out = {}
    for name, tau in (("atl", 7.0), ("ctl", 42.0)):
        x = 0.0; series_out = []
        for i in range(70):
            day = (start + datetime.timedelta(days=i)).isoformat()
            if day in hist:
                load = hist[day] or 0.0
                x = x * math.exp(-1 / tau) + load * (1 - math.exp(-1 / tau))
            series_out.append(x)
        out[name] = series_out
    c["ewma"] = {"start": start.isoformat(), "days": 70, "history": hist, "expected": out, "tolerance": 1e-9,
                 "unknownIndexes": list(range(30, 38))}
    week = [hist[(end - datetime.timedelta(days=k)).isoformat()] or 0.0 for k in range(7)]
    mean = sum(week) / 7
    sd = math.sqrt(sum((v - mean) ** 2 for v in week) / 6)
    c["monotony"] = {"lastDay": end.isoformat(), "expected": {"weekly": sum(week), "monotony": mean / sd, "strain": sum(week) * mean / sd}}
    c["monotonyMissing"] = {"lastDay": (start + datetime.timedelta(days=35)).isoformat()}

    # ---- drift, decoupling, efficiency ----
    n = 3600
    rnd = random.Random(71)
    hr2 = [(t, round(140 + 0.004 * t + rnd.uniform(-2, 2), 2)) for t in range(n) if not (2000 <= t < 2008)]
    sp = [(t, round(3.0 - 0.00005 * t + rnd.uniform(-0.1, 0.1), 3)) for t in range(n) if not (2500 <= t < 2503)]
    gh = held_per_second(hr2, 5, n); gs = held_per_second(sp, 5, n)
    warm, mid_end = 600, n
    mid = (warm + mid_end) // 2
    def mean_range(g, a, b): 
        v = [g[t] for t in range(a, b) if g[t] is not None]; return sum(v) / len(v)
    def pair_mean(a, b):
        idx = [t for t in range(a, b) if gh[t] is not None and gs[t] is not None]
        return sum(gs[t] for t in idx) / len(idx), sum(gh[t] for t in idx) / len(idx), len(idx)
    h1, h2 = mean_range(gh, warm, mid), mean_range(gh, mid, mid_end)
    o1, p1, _ = pair_mean(warm, mid); o2, p2, _ = pair_mean(mid, mid_end)
    ef1, ef2 = o1 / p1, o2 / p2
    oa, pa, cnt = pair_mean(warm, mid_end)
    c["physiology"] = {"hr": hr2, "speed": sp, "maxGapSec": 5, "endSec": n, "warmupSec": warm, "startSec": 0,
                       "expected": {"driftPercent": (h2 - h1) / h1 * 100, "decouplingPercent": (ef1 - ef2) / ef1 * 100,
                                    "efficiency": oa / pa, "pairedCoverage": cnt / (mid_end - warm)}, "tolerance": 1e-9}

    # ---- critical speed / power (closed-form least squares) ----
    def ols(es):
        n = len(es); mt = sum(e[0] for e in es) / n; md = sum(e[1] for e in es) / n
        b = sum((t - mt) * (d - md) for t, d in es) / sum((t - mt) ** 2 for t, _ in es)
        a = md - b * mt
        ss_res = sum((d - (a + b * t)) ** 2 for t, d in es); ss_tot = sum((d - md) ** 2 for _, d in es)
        return b, a, 1 - ss_res / ss_tot
    rnd = random.Random(81)
    cs_e = [(t, 4.2 * t + 180.0 + rnd.uniform(-8, 8)) for t in (180, 300, 600, 900)]
    b, a, r2 = ols(cs_e)
    c["criticalSpeed"] = {"efforts": cs_e, "expected": {"cs": b, "dPrime": a, "r2": r2}, "tolerance": 1e-9}
    cp_e = [(t, 300.0 * t + 20000.0 + rnd.uniform(-500, 500)) for t in (180, 360, 720, 1080)]
    b, a, r2 = ols(cp_e)
    c["criticalPower"] = {"efforts": cp_e, "expected": {"cp": b, "wPrime": a, "r2": r2}, "tolerance": 1e-9}
    return c


if __name__ == "__main__":
    OUT.parent.mkdir(parents=True, exist_ok=True)
    OUT.write_text(json.dumps(cases(), indent=1, sort_keys=True) + "\n")
    print("wrote", OUT)
