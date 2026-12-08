# Independent application audit

Audit target: `https://github.com/suraj-singh12/fitness-app`, published commit `98f079f1aeba60679e51408e835b2c8a56d55d44`, tag `engineering-baseline-1`.

This audit inspected actual source rather than trusting `FEATURE_MATRIX.md`. It is a static correctness audit; it does not fabricate runtime evidence.

## Executive assessment

The baseline is broader than a prototype: it has meaningful pure-domain logic, SQLite recovery tables, recording service structure, interoperable GPX/TCX codecs, BLE parser/transport, osmdroid rendering and documented tests. However, it is not yet a reliable production activity recorder. Several defects affect fresh installs, pause correctness, recovery, lifecycle reliability, sensor association and data deletion. The current programmatic UI is suitable for engineering validation, not premium product presentation.

## Verified implementation strengths

- Authoritative foreground-service direction is present in `RecordingService`; UI controls are enabled from `RecordingStateCenter` state (`MainActivity.kt:184-194`).
- Sport-specific calculation policies exist (`ActivityCalculator.kt:14-29`).
- Antimeridian-safe haversine distance exists (`ActivityCalculator.kt:31-40`).
- Split interpolation exists (`ActivityCalculator.kt:100-107`).
- Activity writes are transactional and conflict-ignore idempotent (`RecoveredFitnessDatabase.kt:105-129`).
- Metadata editing does not rewrite observations (`RecoveredFitnessDatabase.kt:158-165`).
- Sensor measurements are stored separately from location observations (`RecoveredFitnessDatabase.kt:239-257`).
- Online map tile use is opt-in (`MainActivity.kt:395-401`).
- BLE parsing is delegated to a pure parser (`BleHeartRateClient.kt:87-98`).
- File import validates content through `ActivityImportService` rather than blindly saving XML (`MainActivity.kt:418-430`).

## Architecture weaknesses beyond individual defects

1. **Persistence model is under-normalized for analysis.** Splits, pause segments, calculation provenance, athlete parameters, sensor streams and derived metric versions are absent. This blocks credible training intelligence.
2. **Recording lifecycle is not a complete service-owned state machine.** Recovery is loaded in `onCreate`, but foreground promotion and location subscription are only performed through explicit start.
3. **UI architecture rebuilds the entire view hierarchy.** This is acceptable for tests but not for live recording, chart interaction or premium UX.
4. **Time model is incomplete.** Wall-clock time is used both for user-visible timestamps and duration semantics. A monotonic reference is only partially used for pause accumulation.
5. **Data ownership boundaries are inconsistent.** Sensor samples can survive activity deletion and can be associated with the wrong session state.
6. **No computation pipeline exists.** Metrics are calculated ad hoc in UI/service paths rather than through versioned deterministic derivation with provenance and recalculation.
7. **Reference sync is useful contract-test infrastructure only.** It must not be treated as a product backend.

## GitHub issue mapping

Existing issues remain valid but are insufficiently granular. Recording correctness defects belong primarily in issue #7; runtime verification in #3; UI architecture in #6; BLE in #4; map in #1; backend in #13. Proposed new issues are listed in `PROPOSED_GITHUB_ISSUES.md`; no GitHub issues were changed under this assignment.