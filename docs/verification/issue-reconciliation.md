# GitHub issue reconciliation

Executed on 2026-12-08 with `gh api` (REST) against `suraj-singh12/fitness-app`. The account had push and triage rights, so nothing was blocked. The issues were written for the engineering baseline (`engineering-baseline-1`), so several of their "current implementation" statements were out of date. Each issue now has a comment with its reconciled status, evidence and commit ids on `product/integration` (pull request [#14](https://github.com/suraj-singh12/fitness-app/pull/14)). The commit links resolve once the branch is pushed.

Principle: an issue closes only when evidence of the kind its acceptance criteria require meets them. Automated JVM evidence does not close a criterion that needs a device or an owner decision. **No issue was closed.** All of #1 to #13 still need device evidence, an owner decision, or both.

## Actions taken

| Action | Link |
|---|---|
| Master tracker issue created | [#16](https://github.com/suraj-singh12/fitness-app/issues/16) |
| New issue for a code gap that no issue covered (OI-154, training documents not owned per account), label `enhancement` | [#15](https://github.com/suraj-singh12/fitness-app/issues/15) |
| Status comment on each of #1 to #13 | links in the table below |
| Labels: `accessibility` on #6, `documentation` on #11 | |
| Comment on pull request #14 pointing to the tracker and these records | [comment](https://github.com/suraj-singh12/fitness-app/pull/14#issuecomment-7503958840) |

No other new issues were created. The remaining open items in `OUTSTANDING_ISSUES.md` are covered by an existing issue (see the `Issue` column of `acceptance-status.md`) or by tracker #16.

## Per issue

| # | Title | State | Reconciled status | Comment |
|---|---|---|---|---|
| 1 | Map renderer evaluation and offline map strategy | open | MapLibre (ADR 0013), offline style without URL, opt-in tiles: Passed (data). Rendering: Hardware-dependent. Tile provider and offline packs: Awaiting owner | [comment](https://github.com/suraj-singh12/fitness-app/issues/1#issuecomment-7503950331) |
| 2 | GPS accuracy and field calibration | open | Calculations Passed. Field accuracy Hardware-dependent | [comment](https://github.com/suraj-singh12/fitness-app/issues/2#issuecomment-7503950749) |
| 3 | Comprehensive Android runtime acceptance | open | Device procedure Not executed. Hardware-dependent | [comment](https://github.com/suraj-singh12/fitness-app/issues/3#issuecomment-7503951185) |
| 4 | BLE heart-rate hardware acceptance | open | Logic Passed. Sensors Hardware-dependent | [comment](https://github.com/suraj-singh12/fitness-app/issues/4#issuecomment-7503951620) |
| 5 | Import/export interoperability and FIT requirements | open | FIT export in the UI, sub sport, laps, independent validation: Passed. Share sheet: Hardware-dependent. ADR 0011 review: Awaiting owner | [comment](https://github.com/suraj-singh12/fitness-app/issues/5#issuecomment-7503952042) |
| 6 | Production UI/UX and accessibility audit | open | Semantics Passed. Visual and accessibility Hardware-dependent | [comment](https://github.com/suraj-singh12/fitness-app/issues/6#issuecomment-7503952425) |
| 7 | Recording reliability and lifecycle verification | open | Persistence worker and lifecycle logic Passed (OI-148). Device runs Hardware-dependent | [comment](https://github.com/suraj-singh12/fitness-app/issues/7#issuecomment-7503952871) |
| 8 | Release signing and deployment readiness | open | Minified unsigned release build Passed. Runtime Hardware-dependent. Key and distribution Awaiting owner | [comment](https://github.com/suraj-singh12/fitness-app/issues/8#issuecomment-7503953274) |
| 9 | Long-duration battery, thermal and performance testing | open | JVM and backend load only. Hardware-dependent | [comment](https://github.com/suraj-singh12/fitness-app/issues/9#issuecomment-7503953664) |
| 10 | Security and privacy audit | open | Static review and scans Passed. Device Hardware-dependent. ADR 0016 and policy Awaiting owner | [comment](https://github.com/suraj-singh12/fitness-app/issues/10#issuecomment-7503954085) |
| 11 | Documentation completeness and accuracy audit | open | Self review Passed. Independent review Awaiting owner | [comment](https://github.com/suraj-singh12/fitness-app/issues/11#issuecomment-7503954510) |
| 12 | Health Connect acceptance | open | Mapping Passed. Provider Hardware-dependent | [comment](https://github.com/suraj-singh12/fitness-app/issues/12#issuecomment-7503954956) |
| 13 | Backend authentication and synchronization acceptance | open | Backend tests and e2e Passed. Compose Environmentally blocked. Device sync Hardware-dependent. Hosting Awaiting owner | [comment](https://github.com/suraj-singh12/fitness-app/issues/13#issuecomment-7503955358) |
| 15 | Scope workouts, plans, goal and profile per account (OI-154) | open, new | Design gap, not hardware-dependent | |
| 16 | Master tracker: product delivery and acceptance status | open, new | Index of all of the above | |

## Commits referenced in the comments

| Commit | Content |
|---|---|
| `e6b44c7` | sync error classification with bounded jittered backoff |
| `26b29b2` | `DELETE /api/v1/sync/data`, cross-account isolation tests |
| `66178e6` | sync scoped per account and server (schema v14), consent, safe account switch |
| `dff7df0` | single persistence worker for recording (OI-148) |
| `3ad2221` | FIT export in the UI, sub sport, imported laps, location hiding |
| `f62651b` | security and privacy hardening, R8 release, dependency upgrades and verification |
| `c3802ad` | backend e2e, load and query-plan scripts, sessions index V3 |
| `64fa4b6` | training intelligence on screen, recovery rules, frontend audit |
| `17f9f08` | fresh-checkout fix for Robolectric jars and verification metadata |

The earlier version of this document (2026-12-07) proposed these actions without running them. That version is superseded. The requirement-level view is `traceability-matrix.md`.
