#!/usr/bin/env bash
# TRIAL: the dashboard and history tests twice, without a retry.
set -uo pipefail
adb shell settings put secure immersive_mode_confirmations confirmed
if [ -n "${RENDERER:-}" ]; then adb shell setprop debug.hwui.renderer "$RENDERER"; fi
echo "TRIAL renderer: $(adb shell getprop debug.hwui.renderer) vulkan: $(adb shell getprop ro.hwui.use_vulkan) egl: $(adb shell getprop ro.hardware.egl) hwvulkan: $(adb shell getprop ro.hardware.vulkan)"
code=0
for run in 1 2; do
  ./gradlew :app:connectedDebugAndroidTest --rerun -Pandroid.testInstrumentationRunnerArguments.class=dev.jtrack.app.DashboardTest,dev.jtrack.app.HistoryTest || code=1
  if timeout 30 adb shell true; then echo "TRIAL run $run: emulator alive"; else echo "TRIAL run $run: emulator DEAD"; exit 1; fi
done
exit $code
