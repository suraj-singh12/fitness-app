# Proposed development roadmap

This is a roadmap proposal only. No implementation is authorized by the investigation itself.

## Phase 0 — Correct the foundation before features

Goal: make baseline recording/data trustworthy.

- Fix D-001 through D-011 and D-021.
- Introduce explicit pause intervals/monotonic timeline.
- Persist splits/pause provenance/calculation versions.
- Complete service restart/recovery design.
- Add migration fixtures and regression tests.
- Runtime acceptance on real Android hardware.

Exit gate: no known critical/high recording correctness defect; basic field recording evidence exists.

## Phase 1 — Premium core UX

Goal: replace engineering shell with coherent product experience.

- Implement navigation architecture and recording/finish/detail flows.
- Incremental live metrics and lifecycle-safe UI state.
- Accessible, high-contrast recording screen.
- Activity detail summary/map/split foundation.
- Data-sufficiency/error-state language.
- UI/UX accessibility audit.

Exit gate: human-usable offline core validated on hardware.

## Phase 2 — Personal activity intelligence

Goal: useful local analysis without cloud.

- Canonical streams/derived metric pipeline.
- Charts with map synchronization.
- Heart-rate storage alignment and zones.
- Best efforts/personal records.
- Training log filters and period comparisons.
- Import/export robustness.

Exit gate: users can evaluate individual workouts and history accurately offline.

## Phase 3 — Training intelligence foundation

Goal: transparent training load.

- Athlete profile/zone versions.
- Session RPE and Edwards TRIMP.
- Weekly load target ranges and trend visualization.
- Data coverage/confidence explanations.
- Optional simple deterministic workout suggestions.

Exit gate: all load math documented, reproducible and limited by honest sufficiency states.

## Phase 4 — Sensor and integration expansion

Goal: reliable hardware/platform integration.

- BLE HR hardening: pairing, timeout, reconnection, lifecycle.
- Cycling speed/cadence; evaluate power-meter support.
- Health Connect export acceptance; owner decision for reads.
- Manual/indoor activity entry if prioritized.
- MapLibre/osmdroid decision completion.

Exit gate: verified hardware interoperability matrix.

## Phase 5 — Advanced intelligence and ownership features

Goal: premium long-term insights.

- Fitness/fatigue descriptive trends.
- Critical-speed/race benchmark estimates with uncertainty.
- HR drift analysis.
- Privacy redaction for sharing/export.
- Complete encrypted backup/export strategy.
- Optional owner-controlled sync design.

Exit gate: validated longitudinal behavior and privacy review.

## Out-of-scope unless owner reprioritizes

Social graph, clubs/leaderboards/challenges, messaging, advertising/subscription infrastructure, public heatmaps, expedition navigation, broad offline map acquisition, strength-workout ecosystem, cloud AI.