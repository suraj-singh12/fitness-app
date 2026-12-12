# APK artifact checksums

## Android athlete experience

Source `08dac1e62635847232438f555eade1ee27cbd976` · [Workflow acceptance and installed-app review](athlete-acceptance.md) · [ARM64 debug ZIP](../../evidence/athlete-measurements/phone-debug.zip)

| Artifact | Bytes | SHA-256 |
|---|---:|---|
| `fitness-arm64-v8a-debug.apk` | 48,514,771 | `b8854656c2d01814b4491d3074a32327514ff76b9b9da8a593171eaa946112c1` |
| `phone-debug.zip` | 16,880,147 | `a790e49a4d0dc066b14243afd4e03242319b92a947111fcf073fdb914b75a25d` |

The archive includes the APK, source revision and checksum file. Run `sha256sum -c SHA256SUMS-ARM64.txt` inside the extracted directory before installing. [All review checksums](../../evidence/athlete-measurements/SHA256SUMS.txt). Older delivery and access notes below apply only to their named revisions.

## Bounded pre-acceptance candidate

Source revision `1b5e912e2e7679e674f2821ba65175969d208f7b`, built with the existing Gradle cache. The universal debug APK uses the debug signing key. The pre-acceptance packages are staged in the private Cloud workspace at `/workspace/fitness-delivery/1b5e912/`.

| Artifact | Bytes | SHA-256 |
|---|---:|---|
| `recovered-fitness-1b5e912-debug.apk` | 85,886,585 | `dea5416c0eec38e9fff5efdbced7b27eba5c8341cb7afe4c1d59b3e8137ec267` |
| `recovered-fitness-1b5e912-instrumentation.apk` | 2,269,626 | `2db9b0841469b9f8bf090d3966a8664c68dc55c87fdeb8d16c46be2798f0fdf1` |
| `recovered-fitness-1b5e912-backend.zip` | 18,763,789 | `fd0985b341fb717c244b24f14b9cb17c9fd7646f78bc5ceddfabf44fe66defa8` |

The current session has no workspace output download bridge. GitHub repository reads and branch publication work. The authenticated release endpoint still returned HTTP 401 on a checksum-only retry, so the existing draft release remains empty and points to the prior candidate. GitHub returned HTTP 403 for Actions permissions, runner settings and billing allowance reads. There is no verified APK download URL.

To deliver through GitHub without paid usage, a repository maintainer needs to take these steps.

1. Add [only the manual acceptance workflow](https://github.com/suraj-singh12/fitness-app/blob/codex/product-continuation/.github/workflows/pre-acceptance.yml) to the default branch `main` and make sure Actions permits the three pinned official actions. This can be done separately from both open PRs.
2. Verify that a standard Linux hosted run fits within the included runner minutes and that paid overage is disabled.
3. Dispatch `Private pre-acceptance` once with candidate `1b5e912e2e7679e674f2821ba65175969d208f7b` and select `included_minutes_confirmed`. The run checks KVM acceleration at runtime.
4. Download the private artifact from the run summary within seven days. The artifact contains the workflow-built debug and instrumentation APKs, the backend ZIP, the candidate SHA and the workflow build’s checksums. Successful Android smoke also adds instrumentation output and five actual screenshots.

## Previous continuation candidate

Source revision `58f863f40db864a94af3e907953c7b1b876a24e3`. The [existing private draft release](https://github.com/suraj-singh12/fitness-app/releases/tag/untagged-b22445b781cd8dbaff7d) targets this revision. GitHub returned HTTP 401 on the asset upload endpoint, including a checksum-only request with the authorized credential. The verified files are staged in the private Cloud workspace at `/workspace/fitness-delivery/58f863f/`. The debug APK is installable. Production release signing remains an owner decision.

| Artifact | Bytes | SHA-256 | Availability |
|---|---:|---|---|
| `recovered-fitness-58f863f-debug.apk` | 84,916,883 | `c813f6bed192eb2420be458654aba97dd9d987f531d29087236e2e5a0046978a` | Staged in private Cloud workspace |
| `recovered-fitness-58f863f-instrumentation.apk` | 2,260,745 | `819fdab56b922b616035ef4c438f41c5bd05f2889ae7cd4956d56b7d887140da` | Staged in private Cloud workspace |
| `recovered-fitness-58f863f-release-unsigned.apk` | 53,636,613 | `5cfd4626c2eecb2321a5b87b6b52a4a1d244a621968515b6225db29d71ffb8fb` | Staged in private Cloud workspace |
| `recovered-fitness-58f863f-backend.zip` | 18,758,799 | `8e8df1f458192275e06c6fa1346a292ffba6db7d8bca78764783b9eac1e07f13` | Staged in private Cloud workspace |

## Codex Cloud continuation artifacts

Source revision: `d90e882c7c4f74f80d0c3c9104bb1d9a297d403c`, PR #17. These exact files were taken from the fresh checkout on 8 December 2026. They use Temurin 17.0.21.1, Gradle 8.13 and Android SDK platform 36. GitHub source delivery uses the continuation branch. The APKs and backend ZIP were staged in the private Codex workspace. The draft GitHub release awaits asset upload access to `uploads.github.com`.

| Artifact | Bytes | SHA-256 |
|---|---:|---|
| `recovered-fitness-d90e882-debug.apk` | 84752979 | `f7031a3c00df10855082779f8d2f5497f34b7f7b72bc080451c4489b831eb253` |
| `recovered-fitness-d90e882-instrumentation.apk` | 2260745 | `819fdab56b922b616035ef4c438f41c5bd05f2889ae7cd4956d56b7d887140da` |
| `recovered-fitness-d90e882-release-unsigned.apk` | 53587393 | `01009d0f3736406dec627378c65fc534d3571accbc5a0017a03dcbd58e55571e` |
| `recovered-fitness-d90e882-backend.zip` | 18729043 | `f8aec0622aa4e3b9bdb0df1956c94d2dc96f1fcce2fac44dafa9739cd5388a2c` |

The debug and instrumentation APK signatures verified. The minified release is unsigned. The backend ZIP readiness check returned `UP` against PostgreSQL 16.2. See `docs/operations/deployment.md` for installation.

Built from branch `product/integration`. The `app/` sources are those of commit `64fa4b6` (FEAT-007); commit `17f9f08` after it changes only the Robolectric test jar configuration and the dependency verification metadata, which do not enter any APK. The APK files are git-ignored and are not committed; rebuild them with the command below and compare.

Rebuild:

```sh
source /projects/sandbox/.tc/env.sh   # or any JDK 17 + Android SDK 36 environment
./gradlew --no-daemon :app:assembleDebug :app:assembleRelease :app:assembleDebugAndroidTest
scripts/check-release-r8.sh
sha256sum app/build/outputs/apk/debug/*.apk app/build/outputs/apk/release/*.apk \
  app/build/outputs/apk/androidTest/debug/*.apk
```

APKs are not reproducible byte for byte across builds (zip ordering, R8 and tool versions). Two release builds of the same source in this session gave different hashes. Record the hash of the exact file you install. Debug and androidTest APKs are signed with the shared Android debug key. Release APKs are minified with R8 and resource shrinking and are **unsigned**: they cannot be installed until the owner signs them, and must not be distributed (OI-115, issue #8).

Built on 2026-12-08 (UTC; debug 02:15Z, release 02:44Z, androidTest 01:42Z), JDK 17.0.2, AGP 8.13.1, build-tools 36, versionName `0.2.0-independent`, versionCode 1.

## Which file to install

| Purpose | Path in the build tree |
|---|---|
| Installable debug APK for any phone | `app/build/outputs/apk/debug/app-universal-debug.apk` |
| Smaller debug APK for a typical 64-bit phone | `app/build/outputs/apk/debug/app-arm64-v8a-debug.apk` |
| Unsigned minified release (sign before use) | `app/build/outputs/apk/release/app-universal-release-unsigned.apk` |
| Instrumented tests | `app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk` |

## SHA-256

| Variant | File | Bytes | SHA-256 |
|---|---|---|---|
| universal | `app-universal-debug.apk` | 85676209 | `e93afe91cde82421a29c65cb7cdc0d9308c611a80c58a4f5cfa3d48f8d8c4425` |
| arm64-v8a | `app-arm64-v8a-debug.apk` | 48864497 | `8eb6822a66a05c5e327f3d24a31c92768a8523b9f6537cda498d34070372331c` |
| armeabi-v7a | `app-armeabi-v7a-debug.apk` | 45438877 | `b57ae83532a791d154010b3adf7ef1d3035f1834aa42f5885684bc716c2b3291` |
| x86_64 | `app-x86_64-debug.apk` | 49450707 | `c13cd78a70e102d7e1b53a17a123c936445798d06734f017027ba96f5e2be648` |
| universal | `app-universal-release-unsigned.apk` | 53587393 | `4a603f8037f7855f51ce3fdc7f9996c948593e465377f7deeb6238c876390a2f` |
| arm64-v8a | `app-arm64-v8a-release-unsigned.apk` | 16775681 | `218e3b1b8aae8bff7daf23e563baf172ac7adf8f4809349c2c675e3dbce64b8a` |
| armeabi-v7a | `app-armeabi-v7a-release-unsigned.apk` | 13350061 | `6d89557e685ee500993bd505b739fba606ba4b71f133f3e933fe88b087793932` |
| x86_64 | `app-x86_64-release-unsigned.apk` | 17361891 | `5c449e1ed317b0952fb045f96e0703603ac9a303bcc64c909de3846866f345cb` |
| debug-androidTest | `app-debug-androidTest.apk` | 2260745 | `cabc9fd99b9355b731a2996a0edbc5536f6d84e4cd3e71af0b1f9ee9eed28077` |

The earlier table (2026-12-07, commit `e7853de`, release not minified, universal release 77478958 bytes) is superseded. The minified universal release is about 31% smaller than that build.
