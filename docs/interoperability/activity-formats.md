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

### TCX

- Export writes Training Center Database XML with sport, elapsed time, distance, timestamps, positions, and optional altitude.
- Import reads positions, timestamps, and altitude.
- Documents over 30 MB are rejected.
- Extensions, heart-rate, cadence, power, laps, calories, and creator metadata are not yet preserved and remain documented data-loss limitations.

## FIT status

FIT is **not implemented**. The blocker is licensing/specification review, not XML engineering difficulty. The official FIT SDK and documentation are controlled by Garmin licensing terms. This project does not embed an unreviewed proprietary SDK, redistribute licensed material, or claim compatibility based on copied implementation. Owner-authorized review of the current public FIT SDK license is required before choosing one of these lawful paths:

1. use the official SDK under confirmed terms;
2. use an independently maintained library with a compatible open-source license; or
3. implement the public binary format independently after confirming specification use rights.

Until that decision is recorded in an architecture decision record, GPX and TCX are the supported interchange formats.

## Sharing and duplicate handling

Android sharing uses a non-exported FileProvider and read permission grants only when the user explicitly shares a GPX file. SAF import never writes to the source document. Deterministic content IDs provide idempotent local import behavior.
