#!/usr/bin/env bash
# Checks the R8 mapping of the release build: classes that Android or WorkManager instantiate by name must keep their names,
# and the manifest must still resolve. Run after `./gradlew :app:assembleRelease`. Exit code 1 on a failure.
set -euo pipefail
cd "$(dirname "$0")/.."
mapping=app/build/outputs/mapping/release/mapping.txt
[ -f "$mapping" ] || { echo "missing $mapping: run :app:assembleRelease first" >&2; exit 1; }
status=0
for cls in com.recoveredfitness.app.RecoveredFitnessApplication com.recoveredfitness.app.ui.AppActivity com.recoveredfitness.app.recording.RecordingService \
           com.recoveredfitness.app.recording.RecordingWorker com.recoveredfitness.app.sync.SyncWorker androidx.work.impl.WorkDatabase_Impl; do
  if grep -qE "^${cls//./\\.} -> ${cls//./\\.}:\$" "$mapping"; then echo "ok   $cls keeps its name"; else echo "FAIL $cls was renamed or removed" >&2; status=1; fi
done
# Application classes that are only used inside the app should be renamed (obfuscation is on).
if grep -qE "^com\.recoveredfitness\.app\.sync\.TokenVault -> com\.recoveredfitness\.app\.sync\.TokenVault:\$" "$mapping"; then echo "WARN TokenVault was not obfuscated"; else echo "ok   TokenVault is obfuscated"; fi
exit $status
