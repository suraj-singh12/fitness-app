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
| OI-109 | medium | Database migration fixture coverage proves a hand-built v1 path, not every realistic historical fixture combination | Add binary fixtures for v2-v7 and corrupted/malformed recovery rows |
| OI-110 | medium | Location algorithms are not field-calibrated; sport thresholds may misclassify edge cases | Collect measured-track datasets per sport and tune documented parameters |
| OI-111 | medium | Long-duration battery, memory, database growth and thermal behavior are not hardware-measured | Run multi-hour physical-device benchmarks |
| OI-112 | medium | Sensor collection lives in application scope, not a dedicated sensor foreground service; process death ends collection | Evaluate sensor service ownership if continuous background sensor capture is required |
| OI-113 | medium | TCX heart-rate/cadence/power/lap/extensions are not preserved | Extend schema/codecs with explicit round-trip tests |
| OI-114 | medium | Dependency vulnerability and license review is documented but not continuously automated | Add dependency scanning and license inventory to release gate |
| OI-115 | medium | Release signing/distribution cannot be completed without owner-controlled key material | Follow release guide using owner secret storage outside Git |
| OI-116 | low | UI republishes/renders recording state at location cadence and does not yet use a component-level diffing UI framework | Profile long sessions; consider Compose or targeted view updates |
| OI-117 | low | Route planning, turn guidance, social/clubs/challenges and backend-dependent community features are absent | Classify separately in feature matrix; do not fake data |
