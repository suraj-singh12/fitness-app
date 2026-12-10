# Reference reconciliation

Capability-level comparison of the owner-supplied reference package with this product. Written in original prose. No code, string text, colours, assets, endpoints or credentials from the reference are in the repository. Evidence labels are defined in `reference-derived-understanding.md`. Tool outcomes are in `reference-tool-availability.md`.

## Method

- The XAPK (SHA-256 `ed9211266b9969bd407ab3ed6345057c4ea2213633515ef68b425cb9978226c3`) was unpacked and decoded with apktool 3.0.3 and decompiled with jadx 1.5.7. All output is under `/projects/sandbox/.tc/ref/work`, outside the repository.
- Directly observed: the base APK contains about 40 thousand classes, with about 590 methods that jadx could not decompile. The code is obfuscated, and network interface annotations do not survive as readable path strings, so no endpoint shapes were recovered. Sync and server behaviour of the reference remain unknown.
- The app was not run. Only structure (manifest, resource names, package names) was used.

## What was observed this session

- Directly observed: the manifest declares 411 activities, 24 services, 30 receivers and 16 providers.
- Directly observed: permissions cover location (fine, coarse, foreground service location), activity recognition, Bluetooth scan and connect, notifications, camera, audio recording, contacts, media access, billing, advertising identifiers and boot completion. Health Connect permissions cover reads of active calories, heart rate variability, respiratory rate, resting heart rate, skin temperature, sleep, steps, VO2 max and weight, and writes of distance, exercise and total calories.
- Directly observed: bundled third-party packages include a map SDK, a 3D terrain library, a customer engagement SDK, social login SDKs, a charting library and a permission helper. Maps and charts are libraries, not product logic.
- Directly observed: resource names for route builder (about 65), heatmap (about 70), live segments (about 25), live location sharing ("beacon", about 20), privacy zones (about 20), audio cues (about 20), offline use (about 35), power (about 115) and auto pause (about 13) show these areas are established parts of the product.
- Static reference evidence: the product is a record, analyse and share loop, with most of its surface in social and commercial layers.

## Gaps against the current product

| Area | Reference (static evidence) | This product | Decision |
|---|---|---|---|
| Record, pause, auto pause, recovery | present, recovery is user-visible | present, with tests; hardware acceptance outstanding | no gap in capability; runtime evidence outstanding |
| Sensors | Bluetooth sensors including power | heart rate, cycling speed and cadence, cycling power and running speed and cadence over BLE (updated 2026-12-08) | no capability gap; hardware dependent |
| Route building and heatmap | present, large | saved routes and import; no route planner, no heatmap | gap, out of scope for a private app unless the owner asks |
| Privacy zones | present | privacy zones and start/end trim on every export and share, not applied to sync (OI-144, updated 2026-12-08) | closed for exports; owner policy open |
| Audio cues | present | sound and vibration cues for workout steps; no spoken cues (OI-136, updated 2026-12-08) | partial, optional |
| Live location sharing, segments, clubs, challenges, chats, subscriptions | present | none | out of scope (social and commercial) |
| Health data | broad Health Connect reads and writes | writes for exercise, distance and heart rate | gap on reads, not required for the core |
| Offline use | present | local first with queued sync | no gap in intent |
| Sync and server | unknown | own Ktor and PostgreSQL backend with contract tests | not comparable, reference behaviour was not observed |

## Not established

How any screen looks or performs, how the reference syncs, and whether its algorithms differ from the published models used here. The investigation archive and the owner's REA and ArtCraft-REA documentation were not available (see `reference-tool-availability.md`), so no claim relies on them.
