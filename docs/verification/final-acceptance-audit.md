# Final acceptance audit: independent engineering programme (historical)

Superseded for current status by `final-verification.md` and `traceability-matrix.md` (2026-12-08).

Audit revision: current repository commit; exact immutable commit and artifact hashes are recorded in the final delivery manifest. This audit is fail-closed and does not treat compilation, source presence, or a boot-screen image as runtime acceptance.

## Executive verdict

The repository is a substantial, buildable, independently maintainable fitness application with broad implemented mechanisms and 447 passing automated tests at the latest verification (`final-verification.md`; the figure of 50 was the Stage 0 baseline and is historical). It is **not production accepted** because responsive runtime/device validation, hardware BLE/Health Connect validation, field accuracy, long-duration performance, accessibility audit, release signing and production deployment review remain outstanding.

## Acceptance matrix

| Area | Verdict |
|---|---|
| Independent boundaries | implemented+verified: no copied proprietary production assets/implementation or embedded reference credentials found in scanned source |
| Build reproducibility | implemented+automatically verified by a fresh clone using the committed wrapper; final exact revision recorded externally in delivery manifest |
| Recording correctness | implemented+automatically verified for state, pause, quality, calculations; runtime verification outstanding |
| Incremental persistence/recovery | implemented+automatically verified by Robolectric fixture/benchmark; physical process-death acceptance outstanding |
| Calculation engine | implemented+automatically verified; field calibration outstanding |
| UI/navigation | implemented functionally; production visual/accessibility acceptance partial |
| Map rendering | implemented with MapLibre (ADR 0013) and privacy-preserving offline default; runtime visual verification outstanding |
| GPX/TCX | implemented+automatically verified; richer TCX metadata partial |
| FIT | externally blocked pending owner licensing/specification decision |
| BLE | parser implemented+automatically verified; Android transport implemented awaiting hardware |
| Health Connect | official API integration implemented; provider/device acceptance outstanding |
| Analytics/goals/routes | implemented+automatically verified at data/algorithm level |
| Backend/sync | owner-controlled reference implementation and tests; production deployment externally blocked |
| Security/privacy | static hardening implemented; dependency/release operational review partial |
| Performance | deterministic JVM/Robolectric benchmarks recorded; battery/thermal/hardware performance unmeasured |
| Runtime evidence | environmental blocker evidence only; no genuine app runtime video exists |

## Runtime audit

The testing agent attempted bounded runtime verification on the existing emulator. Evidence in `evidence/runtime/` shows the host has no hardware virtualization support (`kern.hv_support: 0`), the arm64 emulator used TCG, and Android never completed boot after hours because `system_server` repeatedly watchdog-restarted. Installation and connected tests therefore failed environmentally. The visible Google boot screen is explicitly not application evidence.

Source-level defects identified during that investigation were corrected before this audit build:

1. sport selection is now read when Start is clicked rather than at render time;
2. provider availability is checked before creating active recording state;
3. online tile privacy is explicit and tiles are disabled by default with a user-controlled opt-in.

## Static audit performed

- Searched for TODO/placeholder/dummy/fake-success language in production source.
- Searched for embedded keys/secrets/private-key material; only user-entered reference-server password fields were found, not persisted secrets.
- Searched for machine-specific paths in source/docs.
- Reviewed exported components, backup/cleartext settings, permission timing, foreign keys, migration behavior, checkpoint write amplification, silent failure risks, duplicate finalization and tile-privacy claims.

## Final gates that must not be skipped

1. Fresh-checkout build/test on immutable revision.
2. Physical device install/launch/navigation/recording/recovery/export evidence.
3. BLE hardware and Health Connect provider acceptance.
4. Long-duration battery/memory/database measurement.
5. Accessibility, rotation, font scaling and dark/light runtime audit.
6. Owner-controlled release signing and deployment review.
