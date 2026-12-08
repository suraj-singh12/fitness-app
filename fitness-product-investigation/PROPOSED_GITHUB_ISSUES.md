# Proposed GitHub issue revisions and additions — not applied

The current assignment prohibits changing GitHub. These are proposals for owner approval.

## Existing issues to retain

#1 Map renderer evaluation and offline map strategy — retain; add explicit comparison table and licensing/offline-data criteria.
#2 GPS accuracy and field calibration — retain; make dependent on recording correctness fixes.
#3 Comprehensive Android runtime acceptance — retain; highest-priority gate.
#4 BLE heart-rate hardware acceptance — retain; add pairing/timeout/reconnect/session association defects.
#5 Import/export interoperability and FIT requirements — retain; add streaming/main-thread large-file defect.
#6 Production UI/UX and accessibility audit — retain; expand from audit into UI architecture implementation after audit.
#7 Recording reliability and lifecycle verification — retain; elevate to Phase 0 blocker and attach D-001..D-011/D-021.
#8 Release signing and deployment readiness — retain, later.
#9 Long-duration battery/thermal/performance — retain; include O(n²) live-recalculation benchmark.
#10 Security/privacy audit — retain; add deletion/orphan data and export redaction requirements.
#11 Documentation completeness/accuracy — retain; update docs after defects/product decisions.
#12 Health Connect acceptance — retain; blocked by D-001 fresh schema bug.
#13 Backend authentication/sync acceptance — reframe as optional owner-controlled sync decision, not production backend assumption.

## Proposed new issues

1. **Recording correctness defect remediation** — fix pause persistence, sticky restart, wall-clock elapsed, split timing, elevation across pause, service restore, permission sport capture. Acceptance: golden synthetic tests + hardware process-death evidence.
2. **Versioned metric and stream pipeline** — canonical streams, calculation provenance, split persistence, derived metric schema/migrations. Acceptance: recalculation reproducibility and migration fixtures.
3. **Activity-detail analytics foundation** — chart data model, map/chart synchronized inspection, split table, data-quality explanations. Acceptance: UI tests plus golden stream fixtures.
4. **Local best-effort and personal-record engine** — rolling-window extraction with quality gates. Acceptance: exact synthetic fixtures and regression benchmarks.
5. **Athlete profile and training zones** — versioned resting/max HR and zone settings. Acceptance: boundary tests, migration, privacy review.
6. **Transparent session-load metrics** — session RPE and Edwards TRIMP with sufficiency states. Acceptance: literature-referenced examples and no-score missing-data tests.
7. **Training-log/progress analytics** — weekly/monthly aggregation, filters, comparisons and coverage. Acceptance: deterministic date/timezone tests.
8. **Product navigation and recording UX implementation** — bottom navigation, setup/active/finish/detail flow, confirmation patterns. Acceptance: accessibility and instrumented navigation tests.
9. **Data deletion and export completeness audit** — sensor/export orphan cleanup, full machine-readable export. Acceptance: database assertions and privacy checklist.
10. **Health Connect consent and read/write product decision** — owner decision then implementation scope. Acceptance: documented consent matrix and provider tests.

## Proposed dependency order

Recording correctness → runtime acceptance → metric pipeline → core UX → activity analytics → zones/load/progress → best efforts → sensors/Health Connect → advanced intelligence → optional sync/release readiness.