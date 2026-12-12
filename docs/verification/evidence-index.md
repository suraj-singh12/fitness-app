# Evidence index

[Current Android candidate](athlete-acceptance.md) · [GPS replay and field procedure](measurement-quality.md) · [Measurement contract](../algorithms/activity-calculations.md).

The [Focused Performance native candidate report](../design/focused-performance-native.md) records the later Android implementation and evidence for issues #19 and #20.

Every piece of verification evidence in the repository, with what it proves and what it does not. Statuses use the six classes of `final-verification.md`. Hosted emulator evidence and physical-device acceptance are identified separately.

| Evidence | Location | What it shows | Class | Limits |
|---|---|---|---|---|
| Consolidated verification, 2026-12-08 | `docs/verification/final-verification.md` | Build, 552 tests, R8 check, e2e, OSV, and a fresh clone with an empty Gradle home | Passed, with every other class listed | JVM and Robolectric only |
| Requirement traceability | `docs/verification/traceability-matrix.md` | Each original requirement against implementation, depth, evidence and status | n/a | Requirement sources limited to the GitHub issues and the baseline scope |
| Acceptance per product area | `docs/verification/acceptance-status.md` | Area status and next device step | n/a | |
| Issue reconciliation | `docs/verification/issue-reconciliation.md` | GitHub actions taken and their links | n/a | |
| APK checksums and paths | `docs/verification/artifact-checksums.md` | SHA-256 of debug, unsigned release and androidTest APKs | Passed (build) | Hashes differ between builds |
| Backend end to end | `evidence/backend-e2e/summary.md` (`scripts/backend-e2e.sh`) | 114 checks against the real distribution and PostgreSQL: restart, backup and restore, outage, deletion, isolation, rate limit, log hygiene | Passed | One host, no TLS |
| Backend load | `evidence/backend-load/result.md` (`scripts/backend-load.sh`) | 4000 requests, 0 errors, latency percentiles | Passed | Client, server and database on one host |
| Backend query plans | `evidence/backend-db/explain.md` (`scripts/backend-explain.sh`) | Index use, V3 sessions index | Passed | Synthetic data volume |
| Container probe | `docs/verification/container-probe.md` | Image built and ran; compose ran only with overrides | Environmentally blocked (unmodified compose) | podman without nftables |
| Runtime emulator attempt | `evidence/runtime/README.md` | Software emulator never booted | Environmentally blocked | No `/dev/kvm` |
| Dependency and secret scans | `docs/security/dependency-scan.md` | OSV, lint, trivy, gitleaks results and upgrades | Passed (static) | Build-tool advisories accepted |
| Security assessment and audit | `docs/security/security-assessment.md`, `docs/security/security-privacy-audit.md` | Threats, controls, open items | Passed (static review) | No penetration test |
| Release hardening and R8 check | `docs/security/release-hardening.md`, `scripts/check-release-r8.sh` | Minified release keeps required names | Passed (build) | Not run on a device |
| Independent format validation | `docs/interoperability/independent-validation.md`, `independent-fixtures.sha256` | FIT import agrees with fitdecode on 35 third-party files; exports read by fitdecode, fitparse, gpxpy; XSD validation | Passed | Fixtures not committed (licence) |
| Benchmarks | `benchmarks/results/2026-12-07-calculation.txt` | JVM calculation and codec timings | Passed (JVM) | Not battery or thermal evidence |
| Frontend audit | `docs/design/frontend-audit.md` | Inventory of every screen and control, no disconnected controls | Passed (code review and Robolectric) | No visual evidence |
| Stage 0 defect register | `docs/verification/stage0-defect-register.md` | Baseline defects and their fixes | Passed (logic) or Hardware-dependent per row | IDs derived by symptom (OI-122) |
| Publication audit | `docs/verification/publication-audit.md` | No proprietary material, credentials or identity | Passed | |
| Reference study | `docs/reference/reference-derived-understanding.md`, `reference-reconciliation.md`, `reference-tool-availability.md` | Bounded static study, tool availability | n/a | No runtime study or Cloud copy of the complete archive. Local REA MCP covers a bounded search of the SHA-verified reference APK. Earlier REA and Craft evidence covers the independent APK. |
| Earlier acceptance audit | `docs/verification/final-acceptance-audit.md` | Baseline audit (historical) | Historical | Superseded by `final-verification.md` |
| Device acceptance procedure | `docs/testing/physical-device-acceptance.md` | Steps D-01 to D-22 and the evidence record format | Not executed | Needs an owner-controlled phone |
