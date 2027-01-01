# Android app: development setup

Contributor notes for the native app in `android/` (plan: [android/SPEC.md](../android/SPEC.md)). The web app does not depend on any of it.

## Requirements

- JDK 21 (`JAVA_HOME` must point at it; the Gradle toolchain is 21).
- The Android SDK with platform 36. Put its path in `android/local.properties` (uncommitted): `sdk.dir=C:/Users/<you>/AppData/Local/Android/Sdk`. Android Studio writes this file itself.
- The Gradle wrapper pins Gradle 8.13; no separate install.

## Commands (from `android/`)

```bash
./gradlew :core:test            # JVM unit tests of the pure logic
./gradlew :app:testDebugUnitTest # JVM unit tests of the app module
./gradlew :app:lintDebug        # Android lint
./gradlew :core:detekt          # static analysis on core (no unsafe casts, no !!)
./gradlew ktlintCheck           # style, all modules (ktlintFormat fixes)
./gradlew :app:assembleDebug    # app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:connectedDebugAndroidTest -PjtrakEmulatorAbi=x86_64 # instrumented tests on an emulator (below)
```

**A test build beside the installed app:** `./gradlew :app:assembleDebug -PjtrakIdSuffix=.contribute` gives the debug build an application ID of its own, so it installs next to a signed J-Trak, which keeps its history. Its name starts with the suffix ("Contribute J-Trak"), to tell the two apart; the icon is the same. Uninstall the test build when you are done.

`assembleDebug` first copies `public/models/ball-320|416.*` and `public/sounds/*.wav` into the build (task `copyWebAssets`); they are never duplicated in git.

## Install on the phone

USB debugging on, then `adb install -r app/build/outputs/apk/debug/app-debug.apk`.

## Dev server on the phone

To open the web app's dev pages (for example `/fpstest.html`) in the phone's Chrome, run `npx vite --host 127.0.0.1` on the PC, then `adb reverse tcp:5173 tcp:5173`, and open `http://localhost:5173/...` on the phone (see [development.md](development.md)).

## Signing

Debug builds use the Android debug key that Gradle creates; nothing to set up. Release builds use the release key, which is kept outside the repo ([android/DEPLOYMENT.md](../android/DEPLOYMENT.md) section 3); without it they come out unsigned.

**Measuring speed:** a debug build runs slower than a real one. `./gradlew :app:assembleRelease -PjtrakLocalRelease` makes `app/build/outputs/apk/release/app-release.apk`, a release build (shrunk by R8) signed with the debug key, so `adb install -r` puts it over a debug build and keeps the setup and history. Then `adb shell cmd package compile -m speed -f net.nickfrazier.jtrak` compiles it fully, as the phone does by itself over time. Never distribute it. Every 5 s the app logs its rates (`adb logcat -s jtrak`): capture, detection, and how often the preview is shown and how long its conversion takes.

**R8:** `app/proguard-rules.pro` keeps ONNX Runtime's classes, because its native code finds them by name. A library that is reached from native code or by reflection needs a rule there too, and that only shows when the release build runs, so try one on a phone after adding a library.

**Benchmarks:** the module `benchmark` drives a separate copy of the app (`net.nickfrazier.jtrak.benchmark`, a release build), so your own app, setup and history are not touched. Close J-Trak first, since both use the camera. With the phone awake and unlocked, and named by its serial from `adb devices`:

```bash
ANDROID_SERIAL=<phone> ./gradlew :benchmark:connectedBenchmarkAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=dev.jtrack.benchmark.SpeedTest
```

`SpeedTest` times five cold starts and the frames of three 15 s rounds. To record a Baseline Profile (the code Android compiles at install), run the class `BaselineProfile` with `-PjtrakProfile`, which keeps the names, and copy the `*-baseline-prof.txt` it leaves under `benchmark/build/outputs/connected_android_test_additional_output/` to `app/src/main/baseline-prof.txt`.

## Checks

- `./gradlew :app:lintDebug` runs Android lint; it must report 0 errors (it catches calls newer than `minSdk`). Run it with the tests before each commit to `android/`; `./gradlew check` includes it.
- `./gradlew check` also runs detekt with type resolution (`detektMain`, `detektTest`), which is what enforces no `!!` in `core`. The plain `detekt` task skips those rules.
- `assembleDebug` runs `checkNoNetworkDebug`, which fails the build if a library adds a network permission or ONNX Runtime's telemetry provider (ONNX Runtime 1.32 adds both; our manifest removes them). To see for yourself (SPEC A-D7): `aapt2 dump permissions app/build/outputs/apk/debug/app-debug.apk` (from the SDK's build-tools) lists `CAMERA` and `VIBRATE` and no `INTERNET` (and a `DYNAMIC_RECEIVER_NOT_EXPORTED` permission that AndroidX adds).
- The build fails with a message if `public/models/ball-416.onnx` is missing.

## Instrumented tests

The tests in `android/app/src/androidTest/` run on a device or emulator and cover what JVM tests cannot: both packaged models running in the native ONNX Runtime library, `core`'s regular expressions on Android's own regex engine, settings saved and loaded with DataStore, the round history in a real Room database (the web app's export file imported, exported and limited), the history screen (totals, filters, the charts and choosing them, the practice calendar, the round cards' peak thumbnails and switching them off, Show all, Open, Edit, Delete and Delete all over the golden rounds), the round dashboard's cards and touch sizes (`DashboardTest` also saves screenshots to the app's files folder: run it with `adb shell am instrument -w -e class dev.jtrack.app.DashboardTest#savesScreenshots net.nickfrazier.jtrak.test/androidx.test.runner.AndroidJUnitRunner` after `installDebug` and `installDebugAndroidTest`, since `connectedAndroidTest` uninstalls the app and takes them with it, then `adb pull /sdcard/Android/data/net.nickfrazier.jtrak/files/dashboard-peaks.png`), and the real app with a camera (the tutorial, every rail button fitting on the screen, starting and stopping a round, Back in a countdown, a round, the summary and the history, leaving the app during a round, saving a setting, every control at least 48 dp).

- **Agents leave these tests to CI** ([CLAUDE.md](../CLAUDE.md)); the notes below are for running them by hand.
- **On an emulator:** start one with a front camera (`-camera-front emulated`; API 36 is what CI uses), then run the command above. The app ships `arm64-v8a` only, so `-PjtrakEmulatorAbi=x86_64` adds the native library an x86_64 emulator needs; never use it for a build you distribute.
- **Gradle runs them on every connected device.** With a phone plugged in, name the emulator first, or the phone loses its setup too: `ANDROID_SERIAL=emulator-5554 ./gradlew ...`.
- **On a phone:** leave the property out, and keep the phone awake and unlocked. **The run resets the saved setup and uninstalls the app at the end**, which deletes its settings and round logs on that phone; pull any logs you want to keep first.
- **Full screen pop-up:** on a new emulator, run `adb shell settings put secure immersive_mode_confirmations confirmed` first (CI does). Android's "Viewing full screen" pop-up otherwise takes the focus and the Back tests fail.
- **In CI:** `.github/workflows/android-instrumented.yml` runs them in three jobs, each with its own emulator (`dashboard` for `DashboardTest` and `history` for `HistoryTest`, which draw the round dashboard; `app` for all the others), and `./gradlew check` in a job of its own, on GitHub Actions for pull requests and for pushes to `main` and `experiment/mobile-app` that touch `android/`, the ball models or the sounds. A failed run keeps its reports and logcat as the artifact `android-test-reports-<job>` (`android-check-reports` for `check`). The `dashboard` and `history` emulators use `-gpu lavapipe`, because drawing the dashboard crashes them with `swiftshader_indirect`; `app` keeps the latter, because `lavapipe` is too slow for the camera picture. If the emulator itself still crashes, `android/ci/emulator-tests.sh` runs that job's tests once more on a new one, and the run shows a warning; a test that fails while the emulator still answers is not run again.

They do not cover folding (it needs the Fold), tracking accuracy or the 60 fps budget: the emulator's camera shows a generated picture at 30 fps.

## What the app does today (N6)

Launching it opens the front camera (1280x720 YUV at 60 fps where the device lists it), runs the `ball-416` model on the CPU at a cadence set from the measured round trip (between rounds only 5 times per second while no balls move, to keep the phone cool; the HUD then says "resting"), and shows the upright picture (mirrored like a selfie) at up to 30 per second (20 while the detector rests). For heat tests, holding the title **Advanced** in the settings shows the caps on the preview and the detections and the number of detector threads; the app's log and the round logs say which were in use. With Tracker details on it also shows the detector's boxes, the tracker's rings and a HUD: capture fps, camera id and timestamp source, preprocessing, model and post-processing ms, detections per second, thermal status, battery temperature and thermal headroom (1 is where the phone starts to slow down). Since N5 it also tracks the balls, finds the peaks and scores them against the targets, drawing a short trail behind each ball (three looks and Off, in the settings), the targets, hit and miss feedback and the score. The targets are set by touch (**Edit targets**, right of the picture: drag a circle to move it, drag its edge to resize it, drag between them to move both; pinch with two fingers to resize; or throw a few and tap Suggest targets); hits flash the whole circle blue and misses orange with a cross. **Start** counts down and scores a round (**Stop**, in the same place, ends it early; the round length, the ball count and the mode are set beside the picture, or under it on the inner screen; a screen reader reads "Start, 4 balls"; the last seconds' beeps and the two falling end notes fade out at once like the web app's); a hit sounds a tone, and the round's track log is saved to `rounds/` in the app's files folder (`/sdcard/Android/data/net.nickfrazier.jtrak/files/rounds/`, pull it with adb and score it with `npm run eval:peaks`). The targets, their radius and the round length are saved and come back at the next launch. A clip run (below) goes through the same tracker and scorer, so its log contains the peaks. Backgrounding the app stops the camera and ends a running round, with its summary and log; coming back restarts the camera. A call that is answered, also in a pop-up over the app, ends the round too (a declined one does not), and a camera that sends no pictures for 5 s is opened again. When detection is too slow to follow the throws, a round shows a yellow gauge at the top left; between rounds the warning is text. If another app takes the camera, the app says so and gets it back when it can; in split screen only once you touch J-Trak again. Without the camera permission a card says why it is needed and asks, or opens the app's settings page once Android no longer asks; the history opens from there too. Back closes what is open on top, then ends a round or countdown as Stop does, then closes the summary, and between rounds leaves the app. Since N6 the app is touch-first: immersive, a menu button on the rail opens a settings sheet (round length, mode, pattern, balls, countdown, text size, spoken cues, double-tap start, auto-correct, trails, mirror, haptics; under Advanced, tracker details, the beep delay, the shutter and recording the camera), a setup tutorial walks through a few throws, Suggest targets, Edit targets and Start in one-line hints, with a white line around the button to press, a dashed preview of the suggested targets and, while editing, arrows that show the three drags (a circle, its edge, outside both), a long press on the picture resets the targets, and the layout follows the fold (cover: picture and rail; inner: picture and a side panel; tabletop: picture on the top half, controls and stats below). Since N8 slice 1 the sheet has a Mode (Basic, Beat or Sniper, whose targets shrink to half over the last 20 s of a timed round) and a Pattern (saved with each round; a siteswap sets Balls). Since slice 2 Beat mode ticks from the start of a round on one low-latency `AudioTrack` (the ticks are laid at exact sample positions, so they stay even), judges each throw against the tempo, lights up the target circles on each tick (pulse), sends a ring from a hit on tempo (ripple) and gives the ticks a tail while on tempo; Tempo is set by a stepper or **Match my throws**. Arcade popups ("10 throws", "2x points", "10 on tempo") pop up and play the sound pack's sounds as they appear (**Milestone messages and sounds**), and **Sound on a miss** plays the miss sound. The window library's `FoldingFeature` decides tabletop; `PostureTest` covers the choice (`./gradlew :app:testDebugUnitTest`).

The scoring and setup code of `src/game/` (pattern box, targets, hits, stats, practice, settings, history records, round metrics and analysis) is in `core` too (N4), tested by `./gradlew :core:test`; the web tests are translated one to one, and `PipelineTest` runs the tracker, peak detector, hit evaluation and stats together on the synthetic cascade. The round scorer, round flow, throw arcs, finished-round record and the history screen's logic (`HistoryView.kt`, N7 slice 5: filters, totals tiles, chart scales and table cells, checked against the web's own rendering), the app's own history charts (`HistoryTrends.kt`: the average over the last 5 rounds, the practice calendar and which charts show), its round cards (`RoundCards.kt`: the texts, the peak thumbnail and the best round of its kind) and the history export file (`RoundDetail.kt`, N7 slice 1; the format is in [data-formats.md](data-formats.md)) are in `core` too; the arcade popups follow with N8.

The two target circles never overlap in the app (a deliberate difference from the web): dragging a circle toward the center line stops when they touch. Changing the radius keeps the gap between their edges, as on the web; where the frame leaves no room for it, the gap closes until they touch. The rule is `xFrac >= 2 * radiusFrac` in `TargetEditor`.

### Replay a track log through the Kotlin tracker (dev)

The tracker and peak detector in `android/core` give the web app's results bit for bit. To check that on a recorded track log (the web's, or one the phone wrote), from the repo root:

```bash
# Kotlin (use absolute paths: the test runs in android/core): JTRACK_REPLAY_LOG takes one log, or several separated by |; JTRACK_REPLAY_OUT is a file, or a folder (one file per log)
cd android && JTRACK_REPLAY_LOG=<abs path>/fixtures-private/logs/<log>.json JTRACK_REPLAY_OUT=<abs path>/peaks-kt.json ./gradlew :core:test --tests '*ReplayLogTest*'; cd ..
# TypeScript: the same log through tools/replayPeaks.ts, writing its peaks
DUMP_PEAKS=<peaks-ts.json> npx vite-node tools/replayPeaks.ts -- fixtures-private/logs/<log>.json
# Compare (also scores against the clip's marks in fixtures-private/peaks/ if there are any)
npx vite-node tools/scorePeakList.ts -- fixtures-private/logs/<log>.json <peaks-kt.json> <peaks-ts.json>
```

The replay also writes `<peaks file>.rejections.json`: why throws were not reported (below). `scorePeakList` prints the `eval:peaks` score of the Kotlin peaks and, with the second list, how many peaks agree and the largest time and position differences (both 0 when the port is exact). Without `JTRACK_REPLAY_LOG` the replay test is skipped. It reads the logs with kotlinx-serialization-json.

### Run a clip through the detector (dev)

Plays a recorded clip frame by frame through the same detector and writes the web app's track log, so the web eval tools score it:

```bash
adb shell mkdir -p /sdcard/Android/data/net.nickfrazier.jtrak/files          # Git Bash: set MSYS_NO_PATHCONV=1 first
adb push fixtures-private/test/<clip>.mp4 /sdcard/Android/data/net.nickfrazier.jtrak/files/
adb shell am start -n net.nickfrazier.jtrak/dev.jtrack.app.MainActivity --es clip <clip>.mp4 [--es cs BT709_LIMITED]
# wait for "CLIP DONE" in: adb logcat -s jtrak
adb pull /sdcard/Android/data/net.nickfrazier.jtrak/files/<clip>.log.json fixtures-private/logs/android-<clip>.json
npm run eval:detections -- fixtures-private/logs/android-<clip>.json
```

Only a debug build takes these options; a release build, `-PjtrakLocalRelease` too, ignores them and opens the camera. The phone must be awake and unlocked (a sleeping phone stops the activity). `--es cs` picks the YUV-to-RGB matrix (`BT601_FULL` is the default; HD clips score better with `BT709_LIMITED`). The G3 numbers are in [android/SPEC.md](../android/SPEC.md).

### Play a clip as if it were the camera (demo build)

For screen recordings and trying the UI without juggling: the `demo` build type is the release build with a recorded clip in place of the front camera. The clip plays in real time, mirrored like the camera, over and over, and everything after the camera (detector cadence, tracking, targets, rounds, sounds, dashboard) is the live code. It is an app of its own, **J-Trak Demo** (`net.nickfrazier.jtrak.demo`), so your own app, setup and history are not touched. From `android/`:

```bash
./gradlew :app:assembleDemo
adb install -r app/build/outputs/apk/demo/app-demo.apk
adb shell mkdir -p /sdcard/Android/data/net.nickfrazier.jtrak.demo/files     # Git Bash: set MSYS_NO_PATHCONV=1 first
adb push <clip>.mp4 /sdcard/Android/data/net.nickfrazier.jtrak.demo/files/demo.mp4
```

Then open J-Trak Demo; it needs no camera permission. The clip starts from its beginning each time the app comes to the front, and its colors and rotation are read from the file. The jump back to the start can cost a throw or add a false one, so use a clip that starts and ends without balls in the air. The sound of the clip is not played, the shutter setting does nothing, and rounds are not recorded. Uninstalling the app or clearing its data also deletes the clip. Never distribute this build.

### Peaks from the detector's boxes

When the tracker loses a ball, or picks it up too late to see it rise, the trail gives no peak. `BoxPeakFinder` (`android/core`, not in the web app) then fits the detector's own boxes of that color with a parabola, and adds a peak if all of this holds:

- at least 4 boxes over 0.15 s, reaching 0.02 s or more before and after the apex, close to the curve;
- their own curvature is within 15% of gravity (a ball moved by a hand seldom is);
- the apex is in the upper half between the hands and the usual apex, both learned from the last 8 s (a hand never moves a ball as high as a throw);
- no other peak was reported for that throw.

It waits 0.03 s after the apex so the trail's peak, found about 10 ms after it, comes first; box peaks come a median 113 ms after the apex on the phone (130 ms with the earlier 0.1 s wait and 0.04 s past the apex, with the same recall and extras in replay). Each added peak has an `e` record of kind `peakFromBoxes` just before its `p` record.

The same height rule, stricter, also applies to the trail's own peaks. A trail peak more than 0.35 of the way from the usual apex down to the hands is dropped, and is neither scored nor shown. Such a peak comes from a track lost at the catch and picked up again late: it lands about 0.1 s early and 100-180 px below the real apex. Without the rule it was scored as a miss and kept the boxes from reporting the throw. Each dropped peak has an `e` record of kind `peakTooLow` (`apexSec`, `classId`, `x`, `y`). The rule waits for 4 peaks in the last 8 s, so the first throws of a round are not checked, and a sudden switch to much lower throws loses peaks for up to 8 s.

The peak detector uses the same rule before it reports (its `isTooLow` hook, Android only). A too-low apex is skipped without closing the throw, so the throw's real apex, about 0.1 s later, is still reported by the trail on time. Without this, the real apex was refused as too soon after the low one, and came only from the boxes, late. Each skipped apex is a `peakRejected` record with the reason `tooLow`.

Limits: it needs balls of different colors (two of one color are only partly told apart), and in patterns that mix high and low throws it does not recover the low ones.

### Rise seed

Peaks from the boxes come about 130 ms after the apex, so their hit tones sound late; the trail's come about 10 ms after. On the phone, the boxes of blue and purple balls are sparse on the rise (about one every 0.1 s), often below the birth score of 0.7, so no track follows the ball up. The rise seed (`RiseSeedOptions`, Android only, on in the app through `TrackingPipeline`) handles a box of a ball color that no steady confirmed track took. It fits that color's last 0.35 s of boxes with a rising parabola: at least 3 boxes over 0.1 s, within 4 px, apex at least 0.06 s ahead. If they fit, the color's track is put on the parabola: the track that took the box, else the color's only confirmed track (a lost one keeps its ID), else a new track confirmed at once (not past the ball count). Its trail starts again with those boxes, so the peak detector sees the rise. Each seed is an `e` record of kind `riseSeed`. Set `JTRACK_REPLAY_RISE_SEED=1` to include it in the replay (`<minBoxes>:<minLeadSec>` tries other settings); the replay's peak list then marks each peak's `fromBoxes`, and it writes the seeds to a `.seeds.json` file. Set `JTRACK_REPLAY_BOX_PEAKS=1` to include it in the replay above (off by default, so that the replay still compares with the TypeScript run).

### Beep delay

Peaks from the boxes come later than the trail's (above), so their hit tones come late and at an uneven time. **Beep delay** under Advanced in the settings sheet (0 to 250 ms, 150 by default) plays the hit and miss sounds and buzzes that long after the apex, so a peak found at once waits and one found late plays as soon as it is found (`beepWaitMs` in `LiveGame.kt`). The hit flash and the score are not delayed; the scoring uses the apex time either way. About 150 ms covers most box peaks on the phone (their median is 113 ms, 90% within about 200 ms).

### Why a throw gave no peak (dev)

These are the trail's reasons; the boxes may still have given the peak (a `peakFromBoxes` record near the same `apexSec`). The Android track log (live rounds and clip runs) has an `e` record of kind `peakRejected` for each throw the peak detector saw but did not report, once per throw. The web tools ignore them (they pick `e` records by `kind`); the web app does not write them. `reason` is one of:

- `neverSeenRising`: the apex passed with a clean fit, but the track was never seen rising (it started or restarted during the throw, or its rise had no clean fit). Also logged once for a ball first seen falling, which is not a miss.
- `notRearmed`: seen rising, but the previous throw's fall had not been seen, so it could not arm.
- `notFlying`: armed, but the ball was last seen rising more than 0.45 s before the apex (`ageSec`): a carry or low pass.
- `tooLate` / `tooSoon`: the apex was found more than 0.25 s late, or less than 0.3 s after the track's last peak (`ageSec`).
- `noCleanFit`: seen rising lately but no clean fit for 0.15 s and not armed. `pointsSinceGap` is the trail the fit can use (a restart that jumped cuts it), `rmsPx` against `limitPx` the best window's residual (null when no window had enough points), `stale` true when the track went unseen for over 0.2 s so its trail stopped growing.
- `fitsLost`: seen rising, then no clean fit for 0.15 s; `stale` is true when the track had no recent detections, else `rmsPx` is the best window's residual against `limitPx`.
- `trackEnded`: seen rising, then the track ended or went inactive before its apex.

A throw with no record at all had no apex fit and was never armed (the track was not active or never fitted). To get the records for a round already logged, replay it as above and read the `.rejections.json` file; the replay matches the live log's peak count to within one (181 against 180 on the room 1 round).

### Score a live round (dev)

A live round has no clip, so its peak recall needs ground truth from elsewhere: the phone's own recording of the round (Record the camera in rounds, below). It shows exactly the frames the detector saw and its clock is tied exactly to the log's. Clip runs (above) detect on every frame, so they flatter the detector; a recorded live round shows the real cadence. (Filming the round with a second camera and aligning by the round's tones is no longer supported; that tool support was removed on 2026-12-21.)

1. Plug in the phone. In the settings sheet: **Record the camera in rounds** on (under Advanced; only between rounds), Balls set to what you juggle, a 1-minute round, and Tracker details on. During the round, note the HUD's capture fps and detections per second (recording cost none on the first 4-ball round, 2026-12-21).
2. Play the round, then pull it: `adb pull /sdcard/Android/data/net.nickfrazier.jtrak/files/rounds/ fixtures-private/logs/phone-rounds/` (set `ANDROID_SERIAL` if more than one device is connected). The round gives `round-<start>.mp4`, `round-<start>.video.json` and `round-<end>.log.json`.
3. Move the video **and its `.video.json`** to `fixtures-private/` under one standard name, for example `20261221_android-room1_phonecam_4b_01.mp4` and `20261221_android-room1_phonecam_4b_01.video.json` (the labeler lists only `fixtures-private/`, `train/` and `test/`). Run `npm run dev`, open `/peaks.html`, choose the video and mark every apex (click each ball's center at its highest frame). Marks go to `fixtures-private/peaks/<name>.json`. The round's first 0.33 s or so is not in the video (the encoder starting).
4. `<python> tools/scoreLiveRound.py fixtures-private/logs/phone-rounds/round-<end>.log.json fixtures-private/<name>.mp4`. It needs `<name>.video.json` next to the video (or `--sidecar`), takes the offset from its `firstFrameLogSec`, and matches marks to the app's peaks within 0.15 s and 2.5 ball diameters, as `eval:peaks` does. It prints recall, extra peaks, timing (the app's own lag, since nothing is fitted to the marks), position error in pixels and ball diameters, and each missed mark attributed to the detector, tracker or peak detector; when the log has `peakRejected` records, also under the reason the peak detector logged near it.

For detections, label boxes on the same video in `/labeler.html` and push it to the phone for a clip run (above, `--es cs BT601_FULL`, which gives the live boxes): `npm run eval:detections` then scores every labeled frame. Check a few misses on the video before trusting the numbers.

### Shutter

Auto exposure lets the front camera expose each frame for up to 1/60 s in a dim room, which blurs fast balls (the webcam footage the detector learned from was at about 1/100 s). **Shutter** under Advanced (Auto, 1/100, 1/250, 1/500; only between rounds) fixes the exposure time with auto exposure off. Its ISO is matched to what auto exposure had just chosen (exposure time times ISO stays the same, up to the sensor's top ISO, past which the picture is darker), so the picture gets grainier, not darker. That match is made when the shutter is picked or the camera starts (after about half a second of auto exposure), and not again: if the light changes, pick the shutter again. The tracker details panel shows the latest frame's exposure ("exposure 1/100 s ISO 1250 fixed"), and each round log's `meta.camera` holds the setting and the exposure at the round's start and end (Android only). A camera without manual sensor control keeps auto exposure, and the panel says so. Code: `Shutter.kt`, `Camera2Source.setShutter`.

### Record the phone's camera in rounds (dev)

To score live rounds (above) and to label phone footage (for scoring box by box and for training the detector), **Record the camera in rounds** under Advanced in the settings sheet (off by default; it can be changed only between rounds, and the camera restarts) saves each round's camera frames as an MP4 next to its track log. The video is the frames the detector sees (1280x720, up to 60 fps, H.264 at 16 Mbit/s, about 120 MB a minute), written by the phone's hardware encoder from a second camera output (`FrameRecorder.kt`), turned upright by the file's rotation tag, and never sent anywhere. The HUD's camera line says "records rounds", or "cannot record" if the camera refuses the second output (the app then runs as usual without it).

For each recorded round, `rounds/` gets `round-<start>.mp4`, `round-<start>.video.json` and the round's `round-<end>.log.json`, whose `clip` names the video. The sidecar's `firstFrameLogSec` is the track log's time of the video's first frame: log time = video time + `firstFrameLogSec` (so `tools/scoreLiveRound.py --offset` takes minus that). The camera stamps the encoder's frames on the monotonic clock while its own (and the log's) are on the boot clock, which counts time asleep, so the app adds the difference between the two clocks, read as the recording starts (`encoderClockOffsetNs` in the sidecar). The video starts about 0.33 s after the round's first frame (the encoder starting), so the round's first throw or so may be missing from it. Pull them with `adb pull /sdcard/Android/data/net.nickfrazier.jtrak/files/rounds/ fixtures-private/logs/phone-rounds/`, and move the video and its `.video.json` to `fixtures-private/` for the labeler, both under one standard name (`tools/scoreLiveRound.py` finds the sidecar by the video's name). Whether recording costs capture fps or detector rate is still to be checked on the phone (HUD).

## Notes

- The launcher icon is the web app's with a thin green ring, like the targets in this app. `node tools/makeIcons.ts` writes both; change it there, not in `res/`.
- The application ID is `net.nickfrazier.jtrak` and the app's display name is J-Trak. The Kotlin package and namespace are still `dev.jtrack.app`, so class names in commands use that. Builds from before the change have the ID `dev.jtrack.app`: Android treats them as another app, so the new one installs beside the old one and starts with empty settings and history. Export the history from the old app before uninstalling it, and pull any recorded rounds from its folder.
- The app declares no `INTERNET` permission, by design.
- ESLint and Prettier do not touch the Kotlin sources; Prettier still checks this folder's Markdown.
