"""Run identical analytic traces against two independently built recording-engine classpaths."""
import argparse
import csv
import io
import math
import os
from pathlib import Path
import subprocess
import sys
import tempfile


def observation(t, east, north=0, speed=None, height=50, split=False):
    degrees_per_metre = math.degrees(1 / 6_371_000)
    return [1000 * t, north * degrees_per_metre, east * degrees_per_metre,
            height, 5, speed, str(split).lower()]


def traces():
    times = range(121)
    for speed in (None, 0):
        yield f"stationary-{speed}", "WALK", [
            observation(t, 2 * math.sin(t * math.pi / 3), 2 * math.cos(t * math.pi / 3),
                        speed, 50 + 2.2 * math.sin(t * math.pi / 2)) for t in times]
    for sport, speed in (("WALK", 0.5), ("WALK", 1.4), ("RUN", 3), ("RIDE", 8)):
        yield f"{sport}-{speed}", sport, [observation(t, t * speed) for t in times]
    yield "corner-climb", "RUN", [observation(t, 3 * min(t, 60), 3 * max(t - 60, 0), 3, 50 + t / 3) for t in times]
    for pause in (False, True):
        yield "manual-pause" if pause else "signal-gap", "RUN", [
            observation(t, 2 * t, speed=2, split=pause and t == 100) for t in times if t <= 20 or t >= 100]
    yield "isolated-jump", "RUN", [observation(t, 3 * t, 300 if t == 90 else 0, 3) for t in times]

    for speed in (None, 0):
        yield f"slow-drift-{speed}", "WALK", [
            observation(t, 0.05 * t, 1.2 * math.sin(0.2 * t), speed) for t in range(301)]
    for sport, speed in (("WALK", 0), ("WALK", 1.4), ("RIDE", 7)):
        yield f"correlated-{sport}-{speed}", sport, [
            observation(t, speed * t + 1.7 * math.sin(0.3 * t) + 0.6 * math.cos(0.7 * t),
                        2.1 * math.cos(0.2 * t), speed) for t in range(301)]
    yield "walk-after-dwell", "WALK", [observation(t, 0.5 * max(0, t - 120)) for t in range(241)]
    yield "stop-restart", "RUN", [
        observation(t, 1.2 * min(t, 100) + 3 * max(0, t - 200), speed=1.2 if t <= 100 else (0 if t <= 200 else 3))
        for t in range(301)]
    yield "out-and-back", "RUN", [observation(t, 3 * min(t, 300 - t), speed=3) for t in range(301)]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("baseline_classpath")
    parser.add_argument("candidate_classpath")
    args = parser.parse_args()
    driver = Path(__file__).with_name("ReplayTrace.java")
    output = csv.writer(sys.stdout, lineterminator="\n")
    output.writerow(["trace", "engine", "distance_m", "gain_m", "moving_s", "accepted", "rejected"])
    with tempfile.TemporaryDirectory() as classes:
        subprocess.run(["javac", "-cp", args.baseline_classpath, "-d", classes, str(driver)], check=True)
        for name, sport, points in traces():
            rows = io.StringIO()
            csv.writer(rows, lineterminator="\n").writerows(points)
            for revision, jars in (("baseline", args.baseline_classpath), ("candidate", args.candidate_classpath)):
                result = subprocess.run(["java", "-cp", classes + os.pathsep + jars, "ReplayTrace", sport],
                                        input=rows.getvalue(), capture_output=True, check=True, text=True)
                output.writerow([name, revision, *result.stdout.strip().split(",")])


if __name__ == "__main__":
    main()
