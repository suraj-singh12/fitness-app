# Executive investigation report

## Conclusion

The independent fitness application has a meaningful engineering foundation, but it is not yet ready for feature expansion. The highest-value next step is not cosmetic parity or more features; it is correction of recording correctness, recovery, pause timing, metric persistence and real-device verification. After that foundation is proven, the strongest product direction is a premium offline-first personal training system built around trustworthy recording, local analytics and transparent training intelligence.

## Key findings

1. The reference artifact evidences a sophisticated product architecture: service-owned recording, distinct manual/automatic pause states, recovery mechanisms, sensor integration, rich activity analysis, training zones, best efforts, training load and broad health-context ambitions. Exact proprietary algorithms and runtime behavior remain unknown.
2. The independent implementation already has substantial foundations but has critical/high correctness defects in fresh schema creation, paused sample handling, recovery restart, pause-boundary math, wall-clock elapsed time and split/elevation calculations.
3. Reference analytics are substantially server-shaped; the independent product can implement most personal analytics locally because it owns the raw observations and does not need a social/backend dependency.
4. Transparent public methods — quality-gated distance, corrected pause-aware timing, rolling best efforts, heart-rate zones, session RPE, Edwards/Banister TRIMP and carefully labelled fitness-fatigue trends — are feasible without copying proprietary algorithms.
5. Training intelligence should be implemented in layers: measurement, session metrics, session load, longitudinal aggregation, explanation, then guidance. A single readiness score should not be implemented without sufficient validated inputs.
6. osmdroid is the pragmatic initial map baseline, with MapLibre evaluated through existing issue #1. Broad offline geographical acquisition should remain deprioritized.
7. No implementation, GitHub mutation, issue creation or production-code modification was performed under this assignment.

## Recommended immediate sequence

Phase 0 recording correctness → real-device runtime acceptance → versioned metric pipeline → product UX shell → activity-detail analytics → local training log/best efforts/zones/load → sensor/Health Connect expansion → advanced intelligence.

## Deliverables

This directory contains the defect register, reference capability catalogue, deep recording/activity/training investigations, data feasibility matrix, feature comparison matrix, product specification, UX architecture/wireframes, algorithm reference, mapping strategy, roadmap, proposed GitHub issues, owner decisions, diagrams, evidence index, offline portal and master handoff.