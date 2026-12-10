# Canonical data model

Authoritative wire shapes are in `docs/api/openapi.yaml`. Kotlin types are in `core-sync/.../SyncContract.kt`. Examples in `docs/api/examples` are generated from the Kotlin DTOs and validated against the schema by `tools/validate_openapi.py`.

## Entities

| Entity | Mutable | Notes |
|---|---|---|
| Activity | `name`, `notes` only | id, deviceId, type, start/end, zone offset, summary, timing, provenance, streams, contentHash, editedAtMillis |
| Stream | no | one sensor quantity as parallel arrays `tMillis` and `values` |
| Tombstone | no | `deleted=true` change and feed entry for an id |

## Units and time

All times are UTC epoch milliseconds. Distances are metres, speeds m/s, elevation m, heart rate bpm, power W, cadence rpm, coordinates degrees (WGS84). `zoneOffsetSeconds` is informational and records the local offset at start. Durations in `summary` and `timing` follow ADR 0006: elapsed is wall span, active excludes pauses, moving excludes time below the sport threshold.

## Streams and missingness

Each stream has a fixed unit per kind (`LATITUDE`, `LONGITUDE`, `ALTITUDE`, `HORIZONTAL_ACCURACY`, `SPEED`, `HEART_RATE`, `POWER`, `CADENCE`). `tMillis` is strictly increasing. A JSON `null` in `values` means the sensor reported nothing. Consumers must treat null as missing and never as 0. A stream that was not recorded is absent from the list, not present and empty. `source` names the origin (for example `ble:chest-strap`).

## Provenance

`provenance` carries `methodVersion`, the policy `parameters` and an `inputHash`, so a derived number can be recomputed. Raw observations are never modified (AGENTS.md).

## contentHash

SHA-256, lower-case hex, over the UTF-8 text built as: `v1|type|startedAtMillis|endedAtMillis`, then `|S index,startedAtMillis,endedAtMillis,activeMillis` per segment, `|P index,type,startedAtMillis,endedAtMillis,durationMillis` per pause, `|M methodVersion,inputHash` if provenance exists, then for each stream sorted by kind `|K<kind>` followed by `;t=value` per sample (`null` for missing). Metadata and summary are excluded, so renaming never changes the hash. Reference implementation: `SyncContractJson.contentHash`.

## Mapping from the current app model

`ActivitySummary` maps to Activity and summary, `ActivityTiming` to `timing`, `CalculationProvenance` to `provenance`, `GeoPoint` lists to latitude, longitude, altitude, horizontal accuracy and speed streams, and BLE heart-rate samples to a `HEART_RATE` stream. The app does not yet build these DTOs from its database; that wiring is outstanding.
