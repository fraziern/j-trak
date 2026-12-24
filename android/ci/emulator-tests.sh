#!/usr/bin/env bash
# Runs instrumented tests on the CI emulator (.github/workflows/android-instrumented.yml), from android/:
#   ATTEMPT=1|2 bash ci/emulator-tests.sh <class|notClass> <test classes>
#
# Drawing the round dashboard can crash the emulator itself (not the app). If it is gone after the first attempt, this
# writes `lost=true` to the step's output and succeeds, and the workflow runs all the tests again on a new emulator.
# Every other failure fails the job at once, and so does losing the second emulator.
set -uo pipefail
filter=$1
classes=$2
log=build/emulator-tests.log
mkdir -p build

# A new device explains full screen in a pop-up that takes the focus, so Back would not reach the app.
adb shell settings put secure immersive_mode_confirmations confirmed

./gradlew :app:connectedDebugAndroidTest "-Pandroid.testInstrumentationRunnerArguments.$filter=$classes" 2>&1 | tee "$log"
code=${PIPESTATUS[0]}
if [ "$code" -eq 0 ]; then exit 0; fi

if timeout 30 adb shell true; then
  echo "The emulator still answers: this is a real failure."
  exit "$code"
fi
if [ "${ATTEMPT:-1}" != 1 ]; then
  echo "::error::The emulator crashed twice."
  exit "$code"
fi
# The test that was running when the emulator went counts as failed. Any more than that failed on their own.
failed=$(grep -oE '\([0-9]+ failed\)' "$log" | grep -oE '[0-9]+' | sort -n | tail -1)
if [ "${failed:-0}" -gt 1 ]; then
  echo "::error::The emulator crashed, but $((failed - 1)) test(s) had failed before that."
  exit "$code"
fi
echo "::warning::The emulator crashed, so all of these tests run again on a new one."
# The second attempt overwrites the results.
mkdir -p app/build/emulator-lost
cp -r app/build/outputs/androidTest-results app/build/emulator-lost/ || true
echo "lost=true" >> "$GITHUB_OUTPUT"
