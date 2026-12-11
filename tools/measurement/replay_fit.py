"""Replay the three short, uninterrupted Fenix 5 walk/run/bike fixtures. See the measurement report."""
import argparse
from pathlib import Path
import subprocess
import fitdecode

parser = argparse.ArgumentParser()
parser.add_argument("fixtures", type=Path)
parser.add_argument("classpath", help="Java classpath for the revision being tested")
args = parser.parse_args()
driver = Path(__file__).with_name("ReplayTrace.java")
print("sport,device_m,device_gain_m,engine_m,engine_gain_m,moving_s,accepted,rejected")
for sport, name in (("WALK", "walk"), ("RUN", "run"), ("RIDE", "bike")):
    rows = []
    with fitdecode.FitReader(args.fixtures / f"garmin-fenix-5-{name}.fit") as reader:
        for msg in reader:
            if not isinstance(msg, fitdecode.FitDataMessage):
                continue
            values = {f.name: f.value for f in msg.fields}
            if msg.name == "session":
                distance, ascent = values["total_distance"], values["total_ascent"]
            elif msg.name == "record" and all(values.get(k) is not None for k in ("position_lat", "position_long")):
                coordinates = [values[k] * 180 / 2**31 for k in ("position_lat", "position_long")]
                fields = [int(values["timestamp"].timestamp() * 1000), *coordinates,
                          values.get("enhanced_altitude", values.get("altitude")), values.get("gps_accuracy"),
                          values.get("enhanced_speed", values.get("speed"))]
                rows.append(",".join("" if value is None else str(value) for value in fields))
    result = subprocess.run(["java", "-cp", args.classpath, str(driver), sport],
                            input="\n".join(rows), text=True, capture_output=True, check=True)
    print(f"{sport},{distance},{ascent},{result.stdout.strip()}")
