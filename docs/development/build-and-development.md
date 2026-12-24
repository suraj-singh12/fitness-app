# Build and development guide

## Canonical repository

Canonical development repository: `https://github.com/suraj-singh12/fitness-app`

Default branch: `main`. The published engineering baseline tag is `engineering-baseline-1`; it is not a production release.

## Environment

Use Java 17 and Android SDK platform 36. Set `ANDROID_HOME`; do not commit `local.properties`, machine paths, signing keys or credentials.

## Verification command

```sh
./gradlew --no-daemon :app:assembleDebug \
  :app:assembleRelease :app:assembleDebugAndroidTest \
  :app:testDebugUnitTest :core-recording:test :core-export:test \
  :core-sensors:test :core-sync:test :core-maps:test \
  :reference-server:build :benchmarks:build
```

Run focused tests first for small changes. Run the full command before opening a pull request that affects architecture, persistence, interoperability, security or multiple modules.

## Branch and pull-request conventions

- Do not commit feature work directly to `main`.
- Use one focused feature/fix branch per GitHub issue.
- Open an appropriately scoped pull request back to `main`.
- Do not merge without explicit owner approval.
- Keep documentation, feature matrix and issue register current in the same change when behavior or acceptance status changes.
- Avoid unnecessary GitHub Actions or paid services. The [manual pre-acceptance workflow](../../.github/workflows/pre-acceptance.yml) is candidate-specific. Check its inputs before considering a separate authorized run.

## Commit conventions

Use clear conventional-style subjects where practical, such as `fix: preserve pause boundary metrics` or `docs: update runtime acceptance evidence`. Do not commit generated build outputs, APKs, credentials, signing keys or local machine configuration.

## Documentation maintenance

When changing behavior, update the canonical Markdown documentation and regenerate the offline portal with `python3 tools/generate_portal.py`. Markdown is authoritative; portal HTML is generated but kept for offline review.
