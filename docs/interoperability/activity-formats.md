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

### Rich exchange (heart rate, cadence, power, laps, sport variants)

`GpxExchange`, `TcxExchange` and `FitExchange` in `core-export` read and write `ExchangeActivity`: time aligned samples with optional position, altitude, heart rate, cadence, power and distance, plus laps. A missing reading is null and is never written as zero. `ExchangeMapper` builds the model from a stored activity (each GPS point gets the latest sensor reading that is at most 10 s old; laps marked by the athlete are used, otherwise splits) and `ActivityImportService.importStream` turns a decoded file into a stored activity, its sensor samples and its laps.

Field by field fidelity (exported by the app, then read back by the app):

| Field | GPX 1.1 | TCX v2 | FIT subset | Kept on a round trip |
|---|---|---|---|---|
| position | `trkpt lat lon` | `Position` | `record.position_lat/long` | all three (FIT to about 1e-7 degrees) |
| altitude | `ele` | `AltitudeMeters` | `record.altitude` (0.2 m steps) | all three (FIT to 0.2 m) |
| time | `time` | `Time` | `record.timestamp` (whole seconds) | all three (FIT to 1 s) |
| distance | not carried | `DistanceMeters` | `record.distance` | TCX, FIT |
| heart rate | `gpxtpx:hr` (TrackPointExtension v1) | `HeartRateBpm/Value` | `record.heart_rate` | all three |
| cadence | `gpxtpx:cad` | `Cadence` (not running), `ns3:RunCadence` (running) | `record.cadence` | all three |
| power | `gpxpx:PowerInWatts` (Garmin PowerExtension v1); a bare `power` is read only | `ns3:Watts` | `record.power` | all three |
| laps | not carried (GPX has none) | `Lap` with start, time, distance, calories, average and maximum heart rate | `lap` | TCX, FIT. Stored in `activity_laps` on import when the file has more than one lap |
| sport | `trk/type` text | `Activity/@Sport`: Running, Biking, Other | `session.sport` | see below |
| sub sport | `trk/type` text | not representable | `session.sub_sport` | GPX, FIT |
| name | `trk/name` | `Activity/Notes` | not carried | GPX, TCX |

Sport and sub sport (`SportMapping`):

| App sport | FIT sport / sub_sport | GPX `type` | TCX `Sport` |
|---|---|---|---|
| Run | running / generic | `running` | Running |
| Trail run | running / trail (3) | `trail_running` | Running (variant lost) |
| Treadmill run | running / treadmill (1) | `treadmill_running` | Running (variant lost) |
| Ride | cycling / generic | `cycling` | Biking |
| Gravel ride | cycling / gravel_cycling (46) | `gravel_cycling` | Biking (variant lost) |
| Mountain bike | cycling / mountain (8) | `mountain_biking` | Biking (variant lost) |
| E-bike ride | cycling / e_bike_fitness (28) | `e_bike_fitness` | Biking (variant lost) |
| Indoor ride | cycling / indoor_cycling (6) | `indoor_cycling` | Biking (variant lost) |
| Walk | walking | `walking` | Other (sport lost) |
| Hike | hiking | `hiking` | Other (sport lost) |
| Workout | training | `training` | Other (sport lost) |
| Other | generic | `other` | Other |

The number values come from the public FIT profile and were cross-checked against the profile tables of fitparse and fitdecode. On import, FIT `fitness_equipment` with sub sport treadmill or indoor cycling reads as the indoor sport, `e_bike_mountain` (47) reads as e-bike, and any sport the app does not have (swimming, rowing, skiing) reads as Other. The detail screen shows what TCX loses before the user exports (`ActivityFileExporter.limitation`).

Limits that remain:

- GPX has no laps and no distance. TCX requires lap calories, so unknown calories are written as 0 and read back as unknown. TCX trackpoint cadence is bike cadence; running cadence uses the activity extension.
- Calories, temperature, speed, GPS accuracy, pauses and splits are not exchanged. Importing creates one activity per file. FIT files that chain several FIT files read only the first.
- Laps marked in the app are measured in active time, so exported lap start times are laid end to end from the activity start and ignore pauses. A file with exactly one lap stores no laps (a single lap is the whole activity).
- An indoor activity without GPS exports a FIT, TCX or GPX with no positions. GPX cannot carry it at all, and the importer needs at least two positions, so such a file does not import back.
- A GPX or TCX time without a zone is read as UTC. Times before 1970 and points without a time are omitted and reported as warnings.
- Route (`rte`) and waypoint (`wpt`) elements of GPX are not imported by the exchange codec.

Round trips are covered by `ExchangeRoundTripTest` and `ExchangeRobustnessTest`: GPX and TCX are exact for the fields above, FIT is exact to one second, 0.2 m altitude and about 1e-7 degrees. `ActivityExportFlowTest` (app) imports a FIT file into the database, exports it in all three formats from the stored data and imports each again.

### Export and share in the app

The activity detail screen has an Export section: "Export GPX, TCX and FIT" writes the three files to app storage, "Share GPX" and "Share FIT" open the system share sheet. A checkbox "Hide the first and last 200 m of the route" applies to all of them. The screen text names what the formats leave out (TCX variants, no GPX laps). `ActivityFileExporter` builds the files from the stored activity and its heart rate, cadence and power samples; the file name keeps only letters, digits, `_` and `-` of the activity id. The share sheet, file provider and file picker were not exercised on a device.

### Location privacy on export

`ExchangeRedaction.hideStartAndEnd` removes position and altitude from every sample within 200 m (measured along the path) of the start and of the end. Time, heart rate, cadence, power and distance stay. A route shorter than 400 m loses all positions. The option is per export and off by default. The activity name, notes and the rest of the route are not changed, so it hides where an activity starts and ends but does not anonymise it. FEAT-005 owns the app wide privacy settings; this checkbox is independent of them.

### Safe streaming import

All three importers read from an `InputStream` through `BoundedInputStream`, which enforces the byte limit (30 MiB default, the app uses 25 MiB) and polls a cancellation callback on every read. GPX and TCX use a SAX parser, so memory use does not depend on the file size; FIT is read record by record. DTDs and external entities are disabled where the platform parser supports the feature and external entity resolution always returns an empty document. Android's built-in parser rejects some of the feature switches, so on a device the safety relies on the empty entity resolver; this was not verified on a device. The activity id is the SHA-256 of the bytes read, so importing a file twice is detected as a duplicate. The import screen detects the format from the first 4 KiB (`.FIT` signature, TCX root, else GPX).

### TCX and GPX legacy codecs

`GpxCodec` and `TcxCodec` remain for the position-only path and their existing tests.

## FIT status

FIT import and export are implemented as an independent, minimal subset (ADR 0011, which records the Garmin licence review). No Garmin SDK code is included. Import was run against 38 files written by real devices and other software and agreed with fitdecode on every compared field; exported files were read by fitdecode (CRC checked) and fitparse. Exactly what was run, with sources, licences and hashes, is in `independent-validation.md`. Garmin Connect or a device has not been asked to open an exported file, so acceptance there is not claimed. See ADR 0011 for the supported message list (session now also carries `sub_sport`).

## Sharing and duplicate handling

Android sharing uses a non-exported FileProvider and read permission grants only when the user explicitly shares a GPX or FIT file. SAF import never writes to the source document. Deterministic content IDs provide idempotent local import behavior.
