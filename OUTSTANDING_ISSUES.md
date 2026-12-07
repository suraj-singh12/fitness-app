# Outstanding issues

| ID | Severity | Issue | Required next action |
|---|---|---|---|
| OI-101 | high | Physical-device runtime acceptance is incomplete: recording, recovery, permissions, map rendering, export and UI behavior need real evidence | Run the documented physical-device acceptance procedure on owner-controlled hardware |
| OI-102 | high | Runtime emulator verification is constrained by the extremely slow existing nested emulator; connected tests previously reported unknown/unresponsive device properties | Use responsive physical hardware or a properly accelerated emulator; do not repeat unsuccessful TCG setup. Probe result: no `/dev/kvm` and no vmx/svm CPU flags in the build environment, so no accelerated emulator is possible there |
| OI-103 | high | BLE hardware compatibility is unverified despite implemented transport/parser | Test named heart-rate devices and record scan/connect/notification/disconnect evidence |
| OI-104 | high | Health Connect provider/permission/export behavior is unverified on hardware | Test on a device with current Health Connect installed and capture consent/results |
| OI-105 | medium | UI is functional and navigable but not a finished production design system; no formal accessibility audit or rotation/tablet matrix | Perform design pass, accessibility scan, font scaling, rotation and device-size validation |
| OI-106 | medium | osmdroid online tiles are privacy-protected but offline basemap packaging/attribution/tile-provider policy remains unfinished | Choose compliant tile provider/offline packaging and complete visible attribution review |
| OI-107 | medium | FIT remains unimplemented pending owner-approved review of official specification/SDK licensing or a compatible library | Record an ADR selecting official SDK, open library, independent implementation, or permanent omission |
| OI-108 | medium | Reference sync is contract-test infrastructure only: memory persistence, loopback HTTP, no rate limiting/operations hardening | Deploy owner-controlled HTTPS service only after security and operations review |
| OI-109 | medium | Migration fixtures for v1 to v8 and the baseline fresh v8 exist, but they are rebuilt from the baseline upgrade code, not from databases written by shipped builds | Add fixtures captured from real older installs if any exist |
| OI-110 | medium | Location algorithms are not field-calibrated; sport thresholds may misclassify edge cases | Collect measured-track datasets per sport and tune documented parameters |
| OI-111 | medium | Long-duration battery, memory, database growth and thermal behavior are not hardware-measured | Run multi-hour physical-device benchmarks |
| OI-112 | medium | Sensor collection lives in application scope, not a dedicated sensor foreground service; process death ends collection | Evaluate sensor service ownership if continuous background sensor capture is required |
| OI-113 | medium | TCX heart-rate/cadence/power/lap/extensions are not preserved | Extend schema/codecs with explicit round-trip tests |
| OI-114 | medium | Dependency vulnerability and license review is documented but not continuously automated | Add dependency scanning and license inventory to release gate |
| OI-115 | medium | Release signing/distribution cannot be completed without owner-controlled key material | Follow release guide using owner secret storage outside Git |
| OI-116 | low | The record screen now updates text in place and refreshes the map at most every 3 s, but other screens still rebuild their views and no long session has been profiled | Profile long sessions on a device; consider Compose or targeted view updates |
| OI-117 | low | Route planning, turn guidance, social/clubs/challenges and backend-dependent community features are absent | Classify separately in feature matrix; do not fake data |
| OI-118 | medium | Stage 0 behavior that needs a device: sticky restart after a real process kill, reboot gap handling, BLE selection/timeout/reconnect, Health Connect provider idempotence, rendering performance (see register rows marked needs hardware) | Run the hardware acceptance procedure and record evidence |
| OI-119 | low | The recovery anchor moves only on events and location samples, so a long stretch without fixes before a process death is classified as a system pause | Add a periodic heartbeat checkpoint if field data shows it matters |
| OI-120 | low | Pause type AUTO is modelled and stored but no automatic stationary pause detection exists | Decide whether auto pause is wanted before building it |
| OI-121 | low | `docs/diagrams/recording-state.svg` was not re-rendered because no Mermaid renderer is available; the `.mmd` source is current | Render with the project diagram tool on a machine that has one |
| OI-122 | low | The original Stage 0 defect register and investigation archive were not supplied, so IDs D-001 to D-025 are derived by symptom | Owner supplies the original register to reconcile numbering |
