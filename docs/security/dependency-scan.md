# Dependency and static analysis results

Run on 2026-12-08 at the FEAT-005 commit, from a clean Gradle user home with dependency verification on. Summaries only; raw reports are not committed.

## Tools and exact versions

| Tool | Version | Source | Scope | Result |
|---|---|---|---|---|
| osv-scanner | 2.7.1 (osv-scalibr 0.5.3) | GitHub release `google/osv-scanner` | CycloneDX SBOM of the shipped runtime classpaths (`:app` releaseRuntimeClasspath, `:backend`, `:reference-server`, `:benchmarks` runtimeClasspath; 187 packages) | **Before:** 12 packages with advisories. **After fixes: no issues found** |
| osv-scanner 2.7.1 | same | same | SBOM of every artifact in `gradle/verification-metadata.xml` (634 components, includes build tooling) | Advisories only in build-time tools (below) |
| Android lint | AGP 8.13.1 (`:app:lintRelease`, `:app:lintDebug`) | Gradle | Android sources, manifest, resources | 0 errors, 0 security findings. Warnings are UseKtx, newer-version hints, one InlinedApi (POST_NOTIFICATIONS, guarded by the runtime request), missing launcher icon |
| trivy | 0.77.0 | GitHub release `aquasecurity/trivy` | `fs` scan: secrets, misconfiguration, vulnerabilities (HIGH, CRITICAL) | 0 secrets, 0 misconfigurations (`backend/Dockerfile`), no lockfile findings |
| gitleaks | 8.30.1 | GitHub release `gitleaks/gitleaks` | Full git history, 38 commits | No leaks. No keystore, APK, XAPK, `.env` or `local.properties` was ever added (`git log --diff-filter=A` filter) |
| ktlint | 2.0.0 | GitHub release `pinterest/ktlint` | Main sources | Not adopted: about 12,000 style findings (wrapping, semicolons, line length) because the project uses a dense style. Not security relevant |
| detekt, OWASP dependency-check, Semgrep | not run | | | OSV (GitHub advisories, NVD-derived) covers the same dependency data; no project detekt config exists. Not blocked, not needed for the findings above |

The OSV database is queried online, so results are as of the run date and must be repeated before a release.

## Findings and resolution

| Component | Was | Now | Advisories | Reach |
|---|---|---|---|---|
| `io.netty` codec, codec-http, codec-http2, common, handler, native transports | 4.1.111.Final (via Ktor 2.3.12) | 4.1.141.Final (`netty-bom` platform in `backend/build.gradle`) | about 40, up to CVSS 9.1 (HTTP/2 and handler issues) | Backend server, network facing |
| `org.postgresql:postgresql` | 42.7.4 | 42.7.15 | 3, up to CVSS 8.2 | Backend to database |
| `com.fasterxml.jackson` core and databind | 2.15.2 (via Flyway) | 2.22.4 (`jackson-bom` platform) | 15, deserialization hardening bypasses | Backend, Flyway configuration parsing only (no untrusted JSON) |
| `org.flywaydb:flyway-core` and postgres module | 10.20.1 | 10.22.0 | none directly, brings jackson | Backend start-up migrations |
| `org.json:json` | 20240303 | 20260814 | 1 (unbounded numeric string DoS) | Backend, sync contract code (core-sync, core-export) |
| `com.google.guava:guava` | 31.1-android (via Health Connect client) | 33.8.0-android (constraint in `app/build.gradle`) | 3 (temp directory, deserialization) | App runtime |

After the changes the backend test suite (including PostgreSQL integration, `BACKEND_TEST_REQUIRE_PG_TOOLS=true`), the reference server and the app unit tests pass.

### Remaining advisories (build tooling only, not shipped)

The full SBOM still reports advisories in artifacts that only the Gradle build and Android Gradle Plugin load: bouncycastle (`bcprov`, `bcpkix`, signing and lint tooling), commons-compress, httpclient 4.5.6, jdom2, jose4j, protobuf-java 3.24.4 and the netty copy inside AGP's own classpath, plus the Kotlin Gradle plugin 2.1.0. They run on the developer or CI machine, not in the APK or the server. Accepted; removed by upgrading AGP and the Kotlin plugin, which is a separate change (it re-validates the whole toolchain). The app APK does not contain them (checked through the release classpath scan above).

### Not detectable by these tools

MapLibre native code (`org.maplibre.gl:android-sdk:13.8.0`) is scanned only by coordinates. The Gradle wrapper jar is the stock one; the distribution is pinned by `distributionSha256Sum`.

## Repeat

```
./gradlew :app:dependencies --configuration releaseRuntimeClasspath   # and the backend runtimeClasspath
osv-scanner scan source -L <sbom or lockfile>
```
Build the SBOM from the resolved classpaths as in this document, or from `gradle/verification-metadata.xml` for the full build set.
