# Android app: development setup

Contributor notes for the native app in `android/` (plan: [android/SPEC.md](../android/SPEC.md)). The web app does not depend on any of it.

## Requirements

- JDK 21 (`JAVA_HOME` must point at it; the Gradle toolchain is 21).
- The Android SDK with platform 36. Put its path in `android/local.properties` (uncommitted): `sdk.dir=C:/Users/<you>/AppData/Local/Android/Sdk`. Android Studio writes this file itself.
- The Gradle wrapper pins Gradle 8.13; no separate install.

## Commands (from `android/`)

```bash
./gradlew :core:test            # JVM unit tests of the pure logic
./gradlew :core:detekt          # static analysis on core (no unsafe casts, no !!)
./gradlew ktlintCheck           # style, both modules (ktlintFormat fixes)
./gradlew :app:assembleDebug    # app/build/outputs/apk/debug/app-debug.apk
```

`assembleDebug` first copies `public/models/ball-320|416.*` and `public/sounds/*.wav` into the build (task `copyWebAssets`); they are never duplicated in git.

## Install on the phone

USB debugging on, then `adb install -r app/build/outputs/apk/debug/app-debug.apk`.

## Dev server on the phone

To open the web app's dev pages (for example `/fpstest.html`) in the phone's Chrome, run `npx vite --host 127.0.0.1` on the PC, then `adb reverse tcp:5173 tcp:5173`, and open `http://localhost:5173/...` on the phone (see [development.md](development.md)).

## Signing

Debug builds use the Android debug key that Gradle creates; nothing to set up. Release signing (a keystore that never goes in the repo) comes in N10.

## Checks

- `./gradlew check` also runs detekt with type resolution (`detektMain`, `detektTest`), which is what enforces no `!!` in `core`. The plain `detekt` task skips those rules.
- To confirm the app has no network permission (SPEC A-D7): `aapt2 dump permissions app/build/outputs/apk/debug/app-debug.apk` (from the SDK's build-tools) lists only `CAMERA`.
- The build fails with a message if `public/models/ball-416.onnx` is missing.

## What the app does today (N2)

Launching it opens the front camera (1280x720 YUV at 60 fps where the device lists it), runs the `ball-416` model on the CPU at a cadence set from the measured round trip, and shows the upright picture (mirrored like a selfie) with the detector's boxes and a HUD: capture fps, camera id and timestamp source, preprocessing, model and post-processing ms, detections per second, thermal status. It does not track, score or save anything yet (N3 onward). Backgrounding the app stops the camera; coming back restarts it.

### Run a clip through the detector (dev)

Plays a recorded clip frame by frame through the same detector and writes the web app's track log, so the web eval tools score it:

```bash
adb shell mkdir -p /sdcard/Android/data/dev.jtrack.app/files          # Git Bash: set MSYS_NO_PATHCONV=1 first
adb push fixtures-private/test/<clip>.mp4 /sdcard/Android/data/dev.jtrack.app/files/
adb shell am start -n dev.jtrack.app/.MainActivity --es clip <clip>.mp4 [--es cs BT709_LIMITED]
# wait for "CLIP DONE" in: adb logcat -s jtrak
adb pull /sdcard/Android/data/dev.jtrack.app/files/<clip>.log.json fixtures-private/logs/android-<clip>.json
npm run eval:detections -- fixtures-private/logs/android-<clip>.json
```

The phone must be awake and unlocked (a sleeping phone stops the activity). `--es cs` picks the YUV-to-RGB matrix (`BT601_FULL` is the default; HD clips score better with `BT709_LIMITED`). The G3 numbers are in [android/SPEC.md](../android/SPEC.md).

## Notes

- The application ID (`dev.jtrack.app`, also the Kotlin package) is a placeholder and still has the old name; the app's display name is J-Trak. Both are open (SPEC section 10) (SPEC section 10).
- The app declares no `INTERNET` permission, by design.
- ESLint and Prettier do not touch the Kotlin sources; Prettier still checks this folder's Markdown.
