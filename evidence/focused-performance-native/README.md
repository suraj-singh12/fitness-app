# Focused Performance native review

The Android source candidate is [`34df3d9d2dad18549fadf957109c74f5d4609678`](https://github.com/suraj-singh12/fitness-app/commit/34df3d9d2dad18549fadf957109c74f5d4609678). [Draft PR #22](https://github.com/suraj-singh12/fitness-app/pull/22) is stacked on PR #17. The browser reference is the [owner-approved R5 revision](https://github.com/suraj-singh12/fitness-app/tree/2462b970f01775b22c1ef07163cd5c883a9f9071/design/focused-performance).

- [Download the offline review ZIP](focused-performance-native-review.zip). Extract it and open `comparisons.html` to read the paired screenshots or `prototype.html` to click through R5. The ZIP contains the standalone video and individual Android captures.
- [Watch the side-by-side video](walkthrough.mp4). The browser reference is on the left and the running Android emulator is on the right. The chapter edit adjusts playback and includes short holds so the labels and controls stay readable. The test logs record execution times.
- [Download the ARM64 debug APK and checksum](https://github.com/suraj-singh12/fitness-app/actions/runs/48545237922/artifacts/16403609814). The phone build requires Android 12L or later. A retained installation signed with a different key requires a separate QA installation.
- [Download the x86-64 emulator APK and checksum](https://github.com/suraj-singh12/fitness-app/actions/runs/48545237922/artifacts/16403949624).
- [Download the original emulator screenshots and test logs](https://github.com/suraj-singh12/fitness-app/actions/runs/48545237922/artifacts/16403609822), or read the [implementation and acceptance matrix](../../docs/design/focused-performance-native.md).

The Android captures use a disposable API 36 installation and repeatable emulator location input. Device, provider and physical accessibility acceptance remain in [issue #21](https://github.com/suraj-singh12/fitness-app/issues/21).
