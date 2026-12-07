# GitHub issue reconciliation (issues #1 to #13)

Read from `suraj-singh12/fitness-app` with `gh api` on 2026-12-07. All thirteen issues are open and none has comments. Issues were written for the engineering baseline (`engineering-baseline-1`), so several "current implementation" and "deficiency" statements are now out of date. This document maps each issue to the evidence on branch `product/integration` and proposes updates. No issue was modified. The proposed commands below are for the owner or orchestrator to run after reviewing them.

Principle: an issue closes only when its acceptance criteria are met by evidence of the required kind. Automated JVM evidence does not close a criterion that requires a device. No issue is proposed for closing.

## Summary

| # | Title | State now | Proposed action | What changed since the issue was written | What is still required |
|---|---|---|---|---|---|
| 1 | Map renderer evaluation and offline map strategy | open | comment, keep open | MapLibre Native replaced osmdroid behind `TrackMapRenderer` (ADR 0013). Offline style has no URL, `MapStylesTest`. Online tiles off by default | Provider policy decision, offline packs, device rendering, attribution check on a device (OI-106, OI-131) |
| 2 | GPS accuracy and field calibration | open | comment, keep open | Auto-pause, time semantics (ADR 0006), stage 0 calculation fixes, golden fixtures | Measured tracks per sport, error rates (D-07, OI-110) |
| 3 | Comprehensive Android runtime acceptance | open | comment, keep open | Compose UI replaced the View shell. 5 tab shell tested under Robolectric. `assembleDebugAndroidTest` builds. No runtime exists here | Device run of `docs/testing/physical-device-acceptance.md` |
| 4 | BLE heart-rate hardware acceptance | open | comment, keep open | Client also subscribes to CSC, power and RSC. Reconnect policy tested. Sensor UI is Compose | Real sensor evidence (D-13, D-14, OI-103, OI-129) |
| 5 | Import/export interoperability and FIT | open | comment, keep open | FIT independent subset (ADR 0011), rich GPX/TCX with HR, cadence, power, TCX laps, streaming bounded import, full export | Real device and third-party files, owner review of ADR 0011 (OI-107, OI-113 partly, OI-133, OI-138) |
| 6 | Production UI/UX and accessibility audit | open | comment, keep open | Design system with calculated contrast, Compose shell with semantics tests (`docs/design/design-system.md`) | TalkBack, scanner, font scale, rotation, tablet on a device (D-20, D-22, OI-105) |
| 7 | Recording reliability and lifecycle verification | open | comment, keep open | Stage 0 fixes, restart and reboot logic with synthetic clocks, quarantine of corrupt state, laps and auto-pause | Real process death, reboot, revocation (D-02 to D-06, OI-118) |
| 8 | Release signing and deployment readiness | open | comment, keep open | Release APKs per ABI build unsigned. Checksums recorded. Minification still off | Owner key custody, hardening, distribution decision (OI-115) |
| 9 | Long-duration battery, thermal and performance | open | comment, keep open | JVM benchmark rerun with results in `benchmarks/results/2026-12-07-calculation.txt` | Multi-hour device measurement (D-21, OI-111) |
| 10 | Security and privacy audit | open | comment, keep open | Static audit in `docs/security/security-privacy-audit.md`, licence inventory in `docs/development/dependency-licences.md`, Keystore token vault, backup encryption | Vulnerability scan, device tests, owner decisions on database encryption and privacy zones |
| 11 | Documentation completeness and accuracy audit | open | comment, keep open | Docs refreshed in FEAT-007, diagrams rendered, portal regenerated, stale statements fixed (see below) | Independent review of every reference, final acceptance after the device issues |
| 12 | Health Connect acceptance | open | comment, keep open | Export moved to the activity detail in Compose. Rationale intent filter added | Provider run (D-15, OI-104) |
| 13 | Backend authentication and synchronization acceptance | open | comment, keep open | Production-oriented `backend/` (Ktor, PostgreSQL, Flyway, ADR 0010), bcrypt, rotating refresh tokens, rate limits, document change feed (ADR 0014), Android sync engine, Keystore vault. Tested against real PostgreSQL 16 | Owner scope decision, TLS deployment, Docker path run, threat model sign-off, device sync test (D-16, D-17, OI-126, OI-127) |

## Per issue notes

### #1 Map renderer evaluation and offline map strategy

| Acceptance criterion | Evidence now | Status |
|---|---|---|
| Renderer decision recorded in an ADR | ADR 0013 (MapLibre), ADR 0004 (privacy) | met on paper, owner approval of the ADR not recorded |
| Online/offline behaviour and attribution comply with provider terms | Public OSM tile server is the default online source and its policy restricts heavy use. Attribution text exists. No provider chosen | not met |
| Antimeridian, dense, sparse, empty tracks render correctly | `MapStylesTest` and geometry tests cover the data. Rendering never seen | partly met (data only) |
| No tile request before explicit opt-in | Offline style contains no URL (test). Opt-in default is off | met by test, not by network capture |

### #2 GPS accuracy and field calibration

No criterion is met: methodology and uncertainty are not documented from field data, and no error rates exist. Synthetic tests and golden fixtures protect regressions. The proprietary equivalence is not claimed.

### #3 Comprehensive Android runtime acceptance

Not met. The UI described in the issue (programmatic Views, `MainActivity`) no longer exists. The new shell is `ui/AppActivity`. The environment has no `/dev/kvm`, so no emulator was attempted again (OI-102). The procedure is `docs/testing/physical-device-acceptance.md`. The issue's test count (50) is outdated, see `docs/verification/final-verification.md`.

### #4 BLE heart-rate hardware acceptance

Not met. Parsers have byte-level tests. The client subscribes to four services through a serialised descriptor queue. No real sensor has been used.

### #5 Import/export interoperability and FIT requirements

The issue states FIT is absent. That is stale: ADR 0011 documents an independent minimal FIT subset written from public knowledge, and the Garmin SDK is deliberately not used. Criteria: ADR recorded (owner approval not recorded), codec tests with round trip, malformed input and bounded size exist, data-loss limits are documented in `docs/interoperability/activity-formats.md`, no proprietary SDK embedded (verified in the licence inventory). Compatibility matrix with external products is absent.

### #6 Production UI/UX and accessibility audit

The issue's references (`MainActivity.kt`, programmatic Views) are stale. A design system and a Compose UI exist and Robolectric semantic tests check labels and cursor behaviour. Accessibility scanner, focus order, font scaling, rotation and tablet evidence are all missing.

### #7 Recording reliability and lifecycle verification

Logic criteria (no duplicate finals, pause boundaries not counted as distance, rejected samples not stored, honest force-stop documentation) have automated evidence. Device criteria (survival across real interruption paths) have none.

### #8 Release signing and deployment readiness

Release APKs build unsigned (`app-*-release-unsigned.apk`), checksums are in `docs/verification/artifact-checksums.md`. Everything the issue requires beyond that needs the owner.

### #9 Long-duration battery, thermal and performance testing

JVM results exist: 100,000 points calculate in tens of milliseconds, GPX export and import in under a second, and 1,000 incremental persistence writes were measured under Robolectric earlier (`benchmarks/results/2026-12-06-calculation.txt`). These are not battery or thermal evidence.

### #10 Security and privacy audit

Static review is done and published. Inventory exists. Missing: vulnerability scan, runtime tests and owner decisions. See the audit's section 6.

### #11 Documentation completeness and accuracy audit

Work done in FEAT-007: stale items corrected (data-flow diagram named `MainActivity`, architecture diagram said schema v8 and osmdroid, sync-flow diagram described loopback reference server only, mechanism catalogue said FIT not implemented and backup had no UI, README and START_HERE described schema v8, Views and osmdroid era state, Robolectric licence in the dependency table), diagrams re-rendered with the official Mermaid CLI, portal regenerated. Not done: independent reviewer verification of every source reference.

### #12 Health Connect acceptance

Not met. Export code and mapping tests exist. The permission rationale entry point exists. No provider run.

### #13 Backend authentication and synchronization acceptance

The issue describes the old in-memory reference server. The reference server still exists as contract-test infrastructure. The production-oriented backend addresses most listed deficiencies in code: durable database, token lifecycle with rotation, rate limiting, secure token storage on the device, a document conflict model and a two-device test. Still missing: owner scope decision, HTTPS deployment, account recovery, penetration test, a Docker run and operations hardening. Embedded production endpoints: none (verified by search).

## Proposed commands (not executed)

Replace the comment text as needed. These use only REST endpoints through `gh api`.

```sh
REPO=suraj-singh12/fitness-app
gh api repos/$REPO/issues/1/comments -f body="Status as of product/integration: MapLibre replaced osmdroid (ADR 0013), offline style has no URL, online tiles are opt-in. Still open: tile provider decision, offline packs, device rendering. Details: docs/verification/issue-reconciliation.md. Issue stays open."
```

Use the same pattern for #2 to #13 with the text from the matching "Per issue notes" section and the "What is still required" column of the summary table.

Example for the device acceptance issue:

```sh
gh api repos/$REPO/issues/3/comments -f body="Status as of product/integration (see docs/verification/issue-reconciliation.md): no device was available, so no acceptance criterion that needs a device is met. Procedure: docs/testing/physical-device-acceptance.md. Issue stays open."
```

Optional labels (labels that exist: accessibility, bug, documentation, enhancement, and others). Suggested:

```sh
gh api repos/$REPO/issues/6/labels -f "labels[]=accessibility"
gh api repos/$REPO/issues/11/labels -f "labels[]=documentation"
```

Create the master tracking issue:

```sh
BODY="$(awk '/^```markdown/{f=1;next} /^```$/{if(f)exit} f' docs/verification/issue-reconciliation.md)"
gh api repos/$REPO/issues -f title="Master tracker: product delivery and acceptance status" -f body="$BODY"
```

## Master issue body

```markdown
## Purpose
Single place for the state of the independently built Recovered Fitness product on branch `product/integration` and for the work that only the owner or a physical device can complete.

## Current state
- Android app: Compose five-tab UI (Today, Activities, Record, Training, You), recording service with recovery, analytics, training plans and workouts, sensors (heart rate, cycling speed and cadence, cycling power, running speed and cadence), GPX/TCX/FIT-subset import and export, encrypted backup, MapLibre maps, Health Connect export, document and activity sync.
- Backend: Ktor and PostgreSQL service with accounts, rotating tokens, sync feed and REST endpoints, tested against real PostgreSQL.
- Verification: JVM, Robolectric and backend integration tests pass at the revision recorded in `docs/verification/final-verification.md`. Nothing has been run on a physical device.
- Not accepted: everything that needs hardware (see the table in `docs/verification/acceptance-status.md`).

## Open work and issue map
| Area | Issue |
|---|---|
| Device runtime acceptance | #3 |
| Recording lifecycle on device | #7 |
| GPS field accuracy | #2 |
| Bluetooth sensors | #4 |
| Health Connect | #12 |
| UI and accessibility on device | #6 |
| Battery, thermal, performance | #9 |
| Map provider and offline maps | #1 |
| FIT and interoperability checks | #5 |
| Security and privacy | #10 |
| Backend deployment decision | #13 |
| Release signing | #8 |
| Documentation audit | #11 |

## Owner decisions needed
1. Production backend in scope or not, and the hosting plan with TLS.
2. Map tile provider and offline map strategy.
3. Database encryption, privacy zones and a privacy policy.
4. Review of ADR 0011 (FIT subset) and ADR 0014 (document sync).
5. Release signing key custody and distribution route.
6. Project licence (none is selected).
7. Supply the original investigation archive if its contents are wanted (it was never available to the engineering team).

## How to resume
Read `START_HERE.md` and `MASTER_PROJECT_HANDOFF.md`, run the verification commands in `docs/verification/final-verification.md`, then run `docs/testing/physical-device-acceptance.md` on a device and record results in `docs/verification/acceptance-status.md`.
```
