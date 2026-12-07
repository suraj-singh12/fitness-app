# Activity interoperability

## Implemented

### GPX

- Export writes GPX 1.1 track points with latitude, longitude, optional elevation, and UTC timestamps.
- Import accepts GPX 1.0 and 1.1 namespaces, multiple track segments, and route points when no track points are available.
- Import validates XML with DTDs, external entities, XInclude, and entity expansion disabled.
- Documents over 30 MB are rejected by a resource-safety limit.
- Points without usable timestamps or with invalid coordinates are omitted from the decoded activity and surfaced as explicit warnings rather than silently dropped.
- Imported activities receive deterministic SHA-256 content-derived identifiers so importing the identical file twice does not create duplicate activities.
- Position, timestamp, elevation, sport selection, calculated metrics, and splits are preserved or recalculated as documented.

### Rich exchange (heart rate, cadence, power, laps), FEAT-005

`GpxExchange`, `TcxExchange` and `FitExchange` in `core-export` read and write `ExchangeActivity`: time aligned samples with optional position, altitude, heart rate, cadence, power and distance, plus laps. A missing reading is null and is never written as zero. `ExchangeMapper` builds the model from a stored activity (each GPS point gets the latest sensor reading that is at most 10 s old) and `ActivityImportService.importStream` turns a decoded file into a stored activity plus sensor samples.

| Field | GPX 1.1 | TCX v2 | FIT subset |
|---|---|---|---|
| position, altitude, time | `trkpt`, `ele`, `time` | `Position`, `AltitudeMeters`, `Time` | `record` |
| heart rate | `gpxtpx:hr` (TrackPointExtension v1) | `HeartRateBpm/Value` | `record.heart_rate` |
| cadence | `gpxtpx:cad` | `Cadence` (non running) or `ns3:RunCadence` (running) | `record.cadence` |
| power | `power` element in `extensions` (no standard exists) | `ns3:Watts` | `record.power` |
| laps | not carried (GPX has none) | `Lap` with time, distance, calories, average and maximum heart rate | `lap` |
| sport | `type` text | `Running`, `Biking`, `Other` (walk and hike become `Other`) | session `sport` (run, ride, walk, hike, generic) |
| name | `trk/name` | `Activity/Notes` | not carried |

Limits that remain: TCX requires lap calories, so unknown calories are written as 0 and read back as unknown. TCX trackpoint cadence is bike cadence; running cadence uses the activity extension. Calories, temperature, speed, GPS accuracy, pauses and splits are not exchanged. Importing creates one activity per file.

Round trips are covered by `ExchangeRoundTripTest`: GPX and TCX are exact for the fields above, FIT is exact to one second, 0.2 m altitude and about 1e-7 degrees.

### Safe streaming import

All three importers read from an `InputStream` through `BoundedInputStream`, which enforces the byte limit (30 MiB default, the app uses 25 MiB) and polls a cancellation callback on every read. GPX and TCX use a SAX parser, so memory use does not depend on the file size; FIT is read record by record. DTDs and external entities are disabled where the platform parser supports the feature and external entity resolution always returns an empty document. Android's built-in parser rejects some of the feature switches, so on a device the safety relies on the empty entity resolver; this was not verified on a device. The activity id is the SHA-256 of the bytes read, so importing a file twice is detected as a duplicate. The import screen detects the format from the first 4 KiB (`.FIT` signature, TCX root, else GPX).

### TCX and GPX legacy codecs

`GpxCodec` and `TcxCodec` remain for the position-only path and their existing tests.

## FIT status

FIT import and export are implemented as an independent, minimal subset (ADR 0011, which records the Garmin licence review). No Garmin SDK code is included. Compatibility with files from real devices or other software has **not** been tested because none was available; the claim is limited to the round trip and hand built vector tests. See ADR 0011 for the supported message list.

## Sharing and duplicate handling

Android sharing uses a non-exported FileProvider and read permission grants only when the user explicitly shares a GPX file. SAF import never writes to the source document. Deterministic content IDs provide idempotent local import behavior.
