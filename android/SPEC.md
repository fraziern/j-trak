# J-Trak for Android — Product & Technical Spec

A native Android app that watches a person juggling LED balls through the phone's front camera, tracks every ball in real time at 60 fps, and lets the juggler set two symmetrical virtual **targets** at the top of the pattern and try to hit them with each throw's peak. It does what the web app does, with a UI made for touch, and it **lives beside the web app: the PWA is not replaced.**

The web app's [SPEC.md](../SPEC.md) stays the source of truth for the behavior both apps share (the hit definition, the tracking design, the round and history features). **This file is the source of truth for the native app only**: what is different (platform, language, architecture, touch UI) and the plan to build it. [DEPLOYMENT.md](DEPLOYMENT.md) here covers building and distributing it; the web app's deployment is in [../DEPLOYMENT.md](../DEPLOYMENT.md).

> **Status (2026-12-19): N1 (skeleton and tooling), N2 (capture and detect) and N3 (tracker and peak detector port) done; N4 (game core port) built, in review.** N4 (details in its section below): the scoring, setup and round-statistics code of `src/game/` is in `android/core` with its translated tests. N3: all of `src/track/` that the app uses is in `android/core` with its translated tests, and replays of recorded track logs match the web bit for bit on the desktop JVM. N2, built and measured on the Fold: the `core` port of `src/detect/` letterbox, decode, NMS and merge, cadence and slow warning, `sampleBoxColor` and the YUV-to-letterbox preprocessing, all with tests; the Camera2 front camera at 60 fps; the ONNX Runtime session on its own thread; the video-file source and clip runner that write the web track log; the HUD and preview. The N2 code review is done and its fixes are in; the heat-limited detection rate is N9's, see below). The app itself is still the N2 camera and detector screen: the tracker is not wired into it before N5. There are also two measurement spikes (`tools/android-fps/` and `tools/android-detect/`, section 6, "What exists today"). Nothing below the milestone list is built; do not read it as a description of a working app.
>
> **N2 measurements, G3 test clip (`20261201_G3_lights-on_01.mp4`, 2,692 frames, every frame detected; Galaxy Z Fold 7, `ball-416` on the CPU, 4 threads).** The native log is scored like a web one: `npm run eval:detections` on the pulled log, and a frame-by-frame comparison against the web run `fixtures-private/logs/track-log-20261201_G3_lights-on_01-44.8s-045129.json` (boxes paired by nearest center within 20 px).
>
> - **Label check:** ok, no unknown boxes and no frame with more than 3 boxes (31 labeled frames, 93 balls).
> - **Against the labels.** Web: recall 100%, precision 98.9% (1 false box of 94), color 100%, median center error 2.3 px.
>
> | Native run                         | Recall | Precision                  | Color | Median error |
> | ---------------------------------- | ------ | -------------------------- | ----- | ------------ |
> | BT.601 full range (first run)      | 100%   | 97.9% (2 false of 95)      | 100%  | 2.2 px       |
> | BT.709 limited range | 100%   | 98.9% (1 false of 94)      | 100%  | 2.3 px       |
>
> - **Frame by frame against the web boxes:**
>
> | Native run          | Frames | Paired boxes | Median | 90th pct | 99th pct | Max     | Web only | Native only |
> | ------------------- | ------ | ------------ | ------ | -------- | -------- | ------- | -------- | ----------- |
> | BT.601 full range   | 2,689  | 6,875        | 1.8 px | 3.4 px   | 5.4 px   | 8.6 px  | 40       | 210         |
> | BT.709 limited range| 2,689  | 6,877        | 1.6 px | 3.0 px   | 4.7 px   | 11.0 px | 38       | 125         |
>
> - **Reading it.** The clip runner takes the color space as a dev option (`--es cs BT709_LIMITED`; the default is BT.601 full range, which is also what the live camera path uses and which is still to be confirmed on the camera). HD video is normally BT.709 limited range (the clip's color tags were not read), and that setting scores better than the default. The native boxes differ from the web's by about 1.6 to 1.8 px at the median, which comes from the decoder, color conversion and downscale filter, not the model. N3's check (`eval:peaks` on a Kotlin replay of G3) is what shows that such differences do not move the peaks.
- **Review follow-ups (2026-12-19).** Fixed: a start/stop race that could leave the camera open, a second clip run after the activity restarted, slot reuse while old threads still ran. Added: a `Detector` interface (the pipeline no longer depends on ONNX Runtime). Deliberately not in N2: the `ball-320` fallback and the XNNPACK option (N9, where the thread and backend tuning is), a `FrameSource` interface (N5, when the live screen needs a camera or clip choice), and tying the drawn boxes to the frame they came from (N3, when the tracker handles detection times). The camera's timestamp source is shown on the HUD; the app uses frame timestamps only for the frame rate so far (physics starts with N3).
- **Speed (clip run, all frames, no cadence):** 17 frames per second on a warm phone: preprocessing 5 ms, model 33 ms, post-processing 8 ms (the per-box color sampling allocates and is the first thing to optimize). Live camera: 60 fps capture; 16 to 30 detections per second, falling as the phone warms (model 21 ms cold, 42 ms at thermal "light"); below the 20 per second budget when warm, which is N9's work.

## 1. Decisions locked in

| # | Decision | Why |
|---|---|---|
| A-D1 | **A full native Kotlin app** with Jetpack Compose. Not a web-view hybrid, not the TypeScript logic in an embedded JS engine. *(user, 2026-12-18)* | Chrome gives this phone 30 fps (front) and 24 fps (back) although the camera does 60; a native app gets 60.0 fps with an 8.3 ms exposure and finds the balls far more often (web SPEC 9.2). A native UI is also the cleanest way to a good touch experience. |
| A-D2 | **Core loop first, the rest in later milestones.** *(user, 2026-12-18)* | The app becomes usable after N5; history, modes and effects follow. |
| A-D3 | **The PWA stays and does not change** because of this app. The code lives in `android/`; `src/`, `index.html`, `package.json`, `vite.config.ts` are untouched except for bug fixes. *(user, 2026-12-18)* | Desktop and iOS users keep the web app; the web app remains the reference implementation until parity. |
| A-D4 | **Touch-first UI**, designed for a propped phone and a foldable, not a copy of the web layout (section 5). *(user, 2026-12-18)* | A phone propped two meters away has no keyboard or mouse. |
| A-D5 | **Separate documents**: this `android/SPEC.md` and `android/DEPLOYMENT.md`; the root `SPEC.md`, `DEPLOYMENT.md` and `CLAUDE.md` only point here. *(user, 2026-12-18)* | Keeps two products from tangling in one spec. |
| A-D6 | **The same detector model and the same tracking logic as the web app.** `public/models/ball-*.onnx` is the single copy; the tracker, peak detector and scoring are ported test-first, with golden traces proving the port matches (section 4). | Scores must mean the same on both apps; a history can move between them. |
| A-D7 | **No network.** The app declares no `INTERNET` permission; no video, frames or data leave the device. | The privacy rule of the web app (CLAUDE.md), enforced by the OS. |
| A-D8 | **AGPL-3.0**, like the repo. Dependencies must be AGPL-compatible; the model weights and datasets too. | CLAUDE.md. |
| A-D9 | **v1 targets the Galaxy Z Fold 7** (front camera, landscape, cover and inner screens). Other phones work if Camera2 allows, but are not verified. | The device the 9.2 measurements were made on. |

## 2. Defaults chosen

- **Platform:** Android 8.0 (API 26) and newer; Kotlin; Jetpack Compose; Gradle (Kotlin DSL) with a version catalog. *To confirm (section 10).*
- **Camera:** the front camera, 1280x720 YUV through Camera2 at a fixed `[60 60]` target range (falling back to `[30 30]` and saying so on the HUD where the device lists no 60). Landscape only. The back camera and a camera choice come later.
- **Detector:** ONNX Runtime for Android (MIT), CPU with 4 threads; `ball-416` by default with `ball-320` as the fast fallback. XNNPACK is a measured option; NNAPI is not used (178 ms in 9.2).
- **Display:** mirrored "selfie" view by default, as on the web; mirroring is a draw-time transform only.
- **Balls:** 3-ball cascade first, up to 5 as on the web.
- **Scoring, targets, rounds:** exactly the web app's behavior (web SPEC section 4 and M3, M5, M8), so a score means the same thing on both.

## 3. Architecture

### 3.1 Modules

```
android/
  core/     pure Kotlin (JVM), no Android imports: track/ game/ detect/ (letterbox, decode, merge, cadence) util/
            unit tests run on the PC (`./gradlew :core:test`)
  app/      Android: capture/ (Camera2, video-file source), detect/ (ONNX Runtime), ui/ (Compose),
            audio/, data/ (Room, DataStore)
  golden/   JSON traces generated by the TypeScript code (the port's oracle)
```

`core` mirrors the web app's rule "keep the pipeline pure": the tracker, peak detector, hit evaluation, stats and settings have no platform access, so they are testable in seconds without a device and replayable on recorded logs.

### 3.2 The per-frame pipeline

1. **Camera thread:** Camera2 delivers YUV frames at 60 fps with sensor timestamps; one frame at a time is copied into a single slot when the detector is free (the others are counted and dropped, never queued).
2. **Detector thread:** converts the frame to the upright, letterboxed 416x416 RGB the model takes (gray 114 padding, planar, 0 to 1), runs ONNX Runtime, decodes and merges the boxes, and computes each box's color sample (`sampleBoxColor`, ported from `src/track/color.ts`). Result: detections in unmirrored source pixels, stamped with the frame's time.
3. **Tracker (every camera frame):** `core` advances the Kalman tracks to the frame time, associates the latest detections, fits trajectories and emits peaks; the game layer scores them. Pure; no pixels.
4. **UI:** a Compose canvas draws the overlay over the camera preview at display rate. Mirroring happens only here.

All physics uses the **frame timestamps**, never the wall clock (CLAUDE.md). The tracker does not read pixels, so nothing in step 3 depends on the camera path (web SPEC 9.2, "What the tracker needs from the video frames").

### 3.3 Lifecycle

A `ViewModel` owns the camera, detector and tracker, so rotation, folding and unfolding (which resize the window and may swap the front camera) do not restart them or lose a running round. Interruptions (a call, the app going to the background, another app taking the camera) end the round cleanly and say so.

### 3.4 Dev tools

The app can play a fixture clip through the same pipeline (a **video-file source**, MediaExtractor + MediaCodec) and writes the **web app's track log format** (`src/track/trackLog.ts`). That keeps the existing workflow working: `npm run eval:peaks`, `eval:tracks` and `eval:detections` score native logs unchanged, and `tools/androidRound.ts` (like `liveRound.ts`) plays a clip on the phone over adb and pulls the log.

## 4. How the port stays correct

1. **Port the tests first.** The web tests (`src/track` 3.5k lines, `src/game` 3.4k, `src/detect` 1.0k, `src/capture` 0.9k) are the specification: each Kotlin module is written against its translated test file.
2. **Golden traces.** A new `tools/exportGolden.ts` runs the TypeScript pipeline on `test/synth/` trajectories (public) and on recorded detection logs from `fixtures-private/logs/`, and writes JSON: detections in; tracks, peaks, hit results and stats out. Public synthetic traces are committed in `android/golden/`; private-clip traces stay in `fixtures-private/`. Kotlin tests replay the same input and compare with a tolerance (1e-6 for positions, exact for counts, IDs and classes).
3. **The web app is the reference** until parity. A tracker, peak or scoring change made in TypeScript after the port starts is mirrored in Kotlin; regenerating the goldens makes a missed mirror fail a test.
4. **Traps to test explicitly:** JavaScript `Math.round` rounds halves up while Kotlin's `roundToInt` and `rint` do not (the letterbox uses half-even on purpose, `roundHalfEven`); array sort stability; `NaN` handling; `Float` against `Double` (the web code is all `Double`, so `core` uses `Double`).

### Data formats shared with the web app

- **Track log:** the web format, so the web eval tools work on native runs.
- **Settings:** the same keys and version rules as `src/game/settings.ts`, so a saved setup is understood by both.
- **Round history:** export and import use the web app's JSON (the `roundStore` rows keyed by `endedAtMs`), so history moves between the PWA and the app. `docs/data-formats.md` (written in N7) states the formats with committed example files that both the TypeScript and Kotlin tests parse.
- **Shared assets:** models (`public/models/ball-*.onnx` and `.json`) and sounds (`public/sounds/`) are copied into the Android build by a Gradle task, never duplicated in git.

## 5. Touch-first UX

Designed for a phone propped two meters away, on a foldable, with wet or chalky hands. Built from N5 on and audited in N6. Where the web app has a mouse behavior, the native app has a touch one.

- **Controls where thumbs are.** A control rail along the long edge (landscape) holds **Start/Stop** (at least 72 dp), Practice, Suggest targets, Round mode and a menu button. Everything tappable is at least 48 dp with 8 dp gaps. No edge-hover reveals. The web drawer becomes a **settings bottom sheet** with grouped sections and steppers beside sliders (precise by finger).
- **A setup wizard for a propped phone.** One tap per step: "Prop the phone and step back", "Draw your pattern box", "Throw a few times" (Suggest targets), "Start". Large text, spoken and visual cues (TextToSpeech, off-able), a configurable countdown, distinct start and end sounds, no keyboard anywhere.
- **Gestures replace keys and Shift.** Drag handles with a 48 dp touch slop for the pattern box and target radius; a **two-finger drag moves both targets** (replaces Shift-drag); pinch resizes the box or the touched circle; long-press resets; a tap on the video never starts a round (the Start button, or a deliberate double tap, switchable).
- **System gestures.** Controls stay clear of the Android back-gesture edges (`systemGestureExclusionRects` where a drag must reach an edge). **Immersive mode** hides the system bars: no browser bar taking a third of the cover screen.
- **Foldable aware** (`WindowSizeClass` and Jetpack WindowManager `FoldingFeature`): *cover screen* = compact, minimal overlay, the rail only; *inner screen* = video plus a side panel (stats, settings); **tabletop posture** (half-open on a table, ideal for propping) = video on the top half, controls and stats on the bottom half. Folding or unfolding mid-practice or mid-round keeps the camera, tracker, setup and round running.
- **Landscape only, screen always on** (`FLAG_KEEP_SCREEN_ON`), display cutout and system insets respected.
- **Readable at 2 m.** The score, timer (count-down for timed rounds, **count-up for untimed runs**) and streak scale with a text-size setting; target colors do not rely on red against green; optional **haptics** on a hit and a miss.
- **Accessibility.** TalkBack labels on every control; a haptic alternative to sounds.

## 6. Milestones & steps

Work milestone by milestone and finish and verify one before the next (CLAUDE.md workflow). After each step, update the docs and run the `code-reviewer` agent once on the step's commits. Sizes: S about 1-3 days, M about 1 week, L about 2 weeks, XL 3 or more weeks (rough, for one focused developer).

**What exists today (2026-12-18).** Two dev-only spikes, built without Gradle by their `build.sh` scripts, that produced the numbers in web SPEC 9.2 (native 60 fps; `ball-416` on CPU 36 ms, 26 detections per second, 3 balls found in 82% of detections; NNAPI 178 ms; heat slows the model from 36 to 55 ms within a minute): `tools/android-fps/` (Camera2 frame-rate measurement) and `tools/android-detect/` (Camera2 into ONNX Runtime with an on-screen preview of the detector's view and boxes). N2 reuses their code.

**Order.** N1 to N5 is the first usable release (the core loop). N6 follows at once, because the touch work should not wait. N7 and N8 can swap. N9 comes before any wide use. Rough total, one focused developer: 14 to 20 weeks, with N3 (3 to 4 weeks) the largest and the one that most needs the golden traces.

### N1 Skeleton and tooling (S)
Gradle project (Kotlin DSL, version catalog), modules `core` and `app`, Compose, minSdk 26, targetSdk current; ktlint, and detekt on `core` (no `Any` and no unchecked casts in `track/` and `game/`, as `strict` TypeScript is in the web app). A copy-assets task for the models and sounds. `docs/android.md` with the setup (Android Studio's SDK and JDK 21 are on the development machine; the Gradle wrapper pins the version), `adb reverse` and signing notes. ESLint and Prettier do not touch the Kotlin sources (Prettier still checks this folder's Markdown).
*Done when:* `./gradlew :core:test :app:assembleDebug` pass on a clean checkout and the app installs and shows a screen; `npm run build && npm test && npm run lint` are unchanged.

### N2 Capture and detect, productized (L)
Turn the spikes into the real pipeline behind interfaces that mirror the web ones (`FrameSource`, `Detector`):
- Camera2 front camera at 1280x720 YUV and `[60 60]`, with the `[30 30]` fallback; the real fps and the camera id on the HUD; rotation from the sensor orientation and the display rotation; frame time from the sensor timestamp (check its time base once and document it).
- A port of `src/detect/` into `core` (letterbox with half-even rounding, raw and end-to-end decoding, the cross-class merge at IoU 0.5, `cadence.ts`, `slowWarning.ts`) and of `sampleBoxColor`, with translated tests.
- An ONNX Runtime session (CPU 4 threads; XNNPACK as a measured option), the published `ball-416.onnx` and `ball-320` as the fast fallback, detection on its own thread with a one-slot frame hand-off that never blocks the camera thread.
- A **video-file source** so fixture clips run through the identical pipeline; this is how the app is developed and regression-tested, as in the web workflow.
- A preview on a SurfaceView with a Compose canvas overlay; a HUD with capture fps, detect ms, cadence and thermal status.
- A one-time **color check**: run the labeled frames through the native YUV-to-RGB path and score them with the `eval:detections` tooling, to confirm the conversion (range and matrix) does not cost recall against the decoded-video path the model was trained on.
*Done when:* the HUD shows 60 fps and the detection numbers on the Fold; boxes draw on the live preview; a fixture clip plays through the same detector, and on the clip's labeled frames the native detections score within about 1 point of the web app's recall, precision and color accuracy (`eval:detections`), with a median center error against the labels no worse than the web's. Frame by frame, native boxes stay close to the web's boxes for the same frames: median center difference 2 px or less and 99th percentile 6 px or less. Pixel-exact agreement is not required, because the two pipelines decode, convert color and downscale differently.

### N3 Tracker and peak detector port (XL)
Port `src/track/` (`trackManager` 1.3k lines, `gravityKalman`, `gravityEstimate`, `hungarian`, `peakDetector`, `trackLog` (`idStability` is not ported: only the offline `tools/evalTracks.ts` uses it), the color association; the ROI color search is ported but off by default, as on the web). Test-first, in dependency order: geometry, Hungarian, Kalman and gravity fit, color signatures, then the track manager, then the peak detector.
*Status (2026-12-19):* the gravity Kalman filter and gravity estimate, color association and `ColorLearner`, Hungarian assignment, `TrackManager` (with a V8-exact `Math.hypot`, `jsHypot`, so floating-point results agree), `PeakDetector`, the zone filter, the full track-log writer (`TrackLogWriter`, `trackerOptionsJson`), `LiveErrorMeter`, `TrackingPipeline`, and the ROI color search (`findBlob`, `searchRegions`; off by default) are ported, with the web tests translated (including `multiBall` on a Kotlin port of `test/synth/siteswap.ts`). Not ported: `idStability`, which only the offline `tools/evalTracks.ts` uses; and the web tests that exercise TypeScript-only input checks (a fractional `maxMissedRounds` or `expectedBalls`, a NaN `minSamples`), which Kotlin's types rule out. The web's partial `trackerOptions` overrides become a function from the frame's options to the ones to use (`TrackingPipeline.adjustTrackerOptions`).
*Measured:* a Kotlin replay (`ReplayLogTest`, see [docs/android.md](../docs/android.md)) of the first and last recorded track log of every clip family (38 logs: A1, A2, E1, G1, G2, G3, J1, K1, L2, M1 with 4 balls, and the 30 fps variants) gives the same peaks as `tools/replayPeaks.ts` on the same log: the same count, the same times and positions to the last bit, the same track and class IDs. `eval:peaks` on G3 is 51 of 51 marks with a mean error of 0.0752 ball diameters from the web's live log (identical in Kotlin), 0.0763 from the phone's own detections (BT.601 default) and 0.0743 with BT.709 limited range, so the phone's slightly different boxes (N2) move the peaks by under 0.01 diameter.
*Done when:* all translated `track/` tests pass, and the Kotlin replay of the golden traces and of recorded track logs reproduces the TypeScript output (same tracks, IDs and peaks within tolerance); `eval:peaks` on a Kotlin replay of G3 matches the TypeScript run (51 of 51 marks, mean error within 0.01 ball diameters).

### N4 Game core port (L)
Port `src/game/`: the pattern box, targets and the target editor, hit evaluation, stats, feedback, practice and Suggest targets, the drill clock, ball count and siteswap, auto-correct, the tracking zone, settings (same keys and version rules as `settings.ts`), history record types, round metrics and analysis.
*Status (2026-12-19):* ported to `android/core/.../game/`, each with its web tests translated: pattern box and its editor, targets and the target editor, hit evaluation, stats, feedback, drops, ball count, siteswap, tracking zone, round modes, drill clock, practice with Suggest targets and countdown, the round log, auto-correct, trail shapes, settings (same keys, version rules and `colorSearch` reset as `settings.ts`, read and written as the web's JSON), history record types (parse, serialize, summary, edit), and round metrics and analysis. `PipelineTest` runs the web's scoring pipeline test on the synthetic cascade, 4-ball fountain and 4-ball sync (tracker, peak detector, hit evaluation, stats and feedback together). Port rules as in N3: Doubles, the same operation order, JS `Math.round` as `jsRound`, counts as `Int`.
*Differences from the web:* a count in a saved round (points, hits, throws, streak) must be a whole number; the `?zone=` URL parameter is not ported; web unions are enums with a `code` that reads back as `null` when unknown.
*Not in N4 (moved to the milestone that uses it):* `roundScorer`, `roundFlow` and `throwArcs` (N5, they drive a live round; done, see N5), `arcade` (popups, needed by the scorer; done with it in N5), and `roundDetail` with `finishedRound` (the stored round detail, the history export file and the record a finished round makes: N7). Their tests are translated with them.
*Done when:* all translated `game/` tests pass and the golden hit and stats traces match (`PipelineTest`).

### N5 Live screen and core loop (L)
The first usable app. A Compose live screen: the preview with Mirror; overlays on a Compose `Canvas` at display rate (pattern box, targets, trails, boxes); the pattern box and targets edited by touch; Practice and Suggest targets; Start with a countdown; timed rounds and untimed runs, **with a count-up timer for untimed runs** (the web app shows none; the web SPEC's "Later" list asks for it); live score and stats; hit and miss feedback and a hit tone; settings saved (DataStore) and restored. The round log is written in the web track-log format. A `ViewModel` owns the camera and detector, so rotation and fold changes (handled with `configChanges`) do not restart them.
*Status (2026-12-19):* the pure part is done in `android/core/.../game/`: `RoundFlow` (idle, starting, running, ending, over; the timed and untimed clock; sniper target size), `ThrowArcs` (`buildArc`, `ArcStore`), `ArcadeTracker`, and `RoundScorer` (scores peaks, keeps the stats, throws and arcs, the throw rate against the metronome, auto-correct of the targets, and rewrites the track log), each with its web tests translated. *Slice 1 (2026-12-19, done):* `LiveGame` runs the core tracker, peak detector and `RoundScorer` behind the camera and the clip runner, and the live screen draws the tracked balls, a default pattern box and targets, hit and miss feedback and the score. The box and targets are fixed defaults (the middle of the frame) until slice 2. Measured on the Fold: the G3 clip run through the app (`BT709_LIMITED`, every frame detected) writes a track log whose peaks score 51 of 51 marks with `eval:peaks`, mean error 0.07 diameters, mean time error 5.1 ms, 4 extra peaks. Only 9 of 117 scored throws are hits, as expected: the default targets are not where G3 is thrown. *Slice 2 (2026-12-19, built; first live test done):* the setup is edited by touch, and users edit only the circles, never the pattern box (it is kept hidden, a default one is made when editing starts, and Suggest targets sets it). An icon rail on the right edge has Practice, Suggest targets, Edit targets (purple while editing, like Practice) and Reset targets (core Material icons, 48 dp, with content descriptions). While editing, a drag on a circle moves it (its mirror follows) or, from its edge, resizes it; a two-finger pinch resizes them; a drag anywhere else moves both circles together. The app starts in Practice (there is no saved setup yet, so no targets). A circle can be made big enough for the two to overlap by half a diameter (radius up to 0.8 box widths; the core keeps the web's 0.25 default). Suggest targets makes the circles big enough to touch in the middle, so they are easy to grab. Hits flash the whole circle green and misses red, with a white outline, a peak dot and a score popup, as on the web. Practice leaves fading marks at each apex and scores nothing; Suggest targets places the box and target from them (`suggestSetup`, as on the web) and says so. With no box nothing is scored. Checked on the Fold with adb: a drawn box, a moved and a resized target, and Practice and Suggest on the G3 clip (32 throws, box centered on them). *Slice 3 (2026-12-19, built; not yet run on the phone):* the Start button (play icon) counts down 3 s (a tick each second), then scores a round of the length on the chip below it (untimed, 30 s, 1, 1.5, 2 or 3 min; the web's `drillSec`), with the clock (counting down, or counting up for an untimed run), points and hits at the top right, beeps for the last 3 s and a long beep at the end. Stop (the same button, an X) ends it early. Targets auto-correct early in a round as on the web. After a 0.4 s grace for the last peaks the summary shows (points, hits of throws, best streak, length) and the round's track log, started at the round's first frame, is saved to `rounds/round-<time>.log.json` under the app's files folder. A hit plays a tone from 440 Hz (edge) to 880 Hz (center), as on the web. The box, target place, radius and round length are saved to a DataStore as the web's settings JSON (`androidx.datastore:datastore-preferences`, Apache-2.0) and restored at launch; with saved targets the app starts ready to score, else in Practice. The `ViewModel` (`LiveViewModel`) owns the pipeline and game, so fold and rotation changes (handled with `configChanges`) keep the setup and a round in progress. The summary is minimal: the full dashboard, history and the metronome and sniper modes are N7 and later. Not measured yet: the 1-minute round on the Fold (the N5 'Done when').
*Done when:* a 1-minute round of 3 balls runs start to finish on the Fold, scores its throws, and its log scores with `eval:peaks`. This is the first point at which the app is worth installing.

### N6 Touch-first UI and foldable layouts (L)
The enhancement milestone. The earlier screens already follow section 5; this step audits and finishes it: the control rail and settings bottom sheet, the setup wizard, the touch gestures, system-gesture exclusion and immersive mode, the cover, inner and tabletop layouts, readable text and haptics, TalkBack labels.
*Slices (planned 2026-12-19; each ends with docs, a section in `android/LIVE-TESTS.md` and, after the last, one `code-reviewer` run on all of N6):*

1. **Controls, settings sheet, feedback.** Immersive mode (system bars hidden, shown briefly by an edge swipe); `systemGestureExclusion` on the picture and the rail so drags reach the edges; Start/Stop 72 dp, everything else at least 48 dp; a menu button on the rail opening a settings bottom sheet (round length, ball count and auto-correct, mirror, tracker details, text size, haptics) with steppers and switches at least 56 dp tall; text size for the clock, score, countdown and messages (normal, large, huge); haptics on a hit and a miss (`VIBRATE` permission, which is not a network permission); the tracker HUD hidden unless switched on, with its warnings always shown. The web's settings (mirror, HUD, ball count, auto-correct, round length) keep the web's keys; text size and haptics are app-only preferences stored beside them. *Status (2026-12-19, built; not yet run on the phone, none was connected):* immersive mode (`WindowInsetsControllerCompat`, transient bars by swipe); `systemGestureExclusion` on the picture and the rail; Start/Stop 72 dp, other rail buttons and the round-length chip 48 dp, the rail scrolls if the screen is short; a Settings (menu) button opens a `ModalBottomSheet` with steppers (round length, balls 3 to 5, text size) and switches (auto-correct, mirror, buzz on hit and miss, tracker details), every row at least 56 dp. Mirror, tracker details, ball count, auto-correct and round length are the web's settings (same keys, in the settings JSON); text size and haptics are `AppPrefs` stored beside them in the DataStore. Text size (normal, large, huge) scales the countdown, clock, score and message. The tracker HUD shows only when Tracker details is on; warnings, errors and the missing-camera-permission note always show. Haptics: 25 ms buzz on a hit, a double buzz on a miss (`VIBRATE`, a normal permission, not network). Ball count now reaches the tracker.
2. **Foldable layouts.** `WindowSizeClass` and Jetpack WindowManager `FoldingFeature` (`androidx.window`, Apache-2.0): cover screen compact with the rail only; inner screen with a side panel for stats and settings; tabletop posture with the video on the top half and controls and stats on the bottom half. The camera, tracker, setup and round keep running across a fold or unfold. *Status (2026-12-19, built; not yet run on the phone):* `Posture.kt` picks the layout from the window width (600 dp and up is wide) and the `androidx.window` `FoldingFeature` (`WindowInfoTracker`, Apache-2.0): *cover* (narrow) is the picture with the rail on it; *inner* (wide) is the picture with a 300 dp side panel (clock or Practice/Ready, points, hits, streak, and the rail); *tabletop* (half open with a horizontal hinge) puts the picture above the hinge and the stats and a horizontal rail below it. The layout changes are recompositions of one screen over the same `ViewModel`, so the camera, tracker, setup and a round are untouched by a fold. No device test for `postureOf` yet (`FoldingFeature` needs a fake; slice 4).
3. **Setup wizard and gestures.** The propped-phone wizard (prop the phone, Practice, Suggest targets, Start) with one tap per step, large text, optional spoken cues (TextToSpeech, off-able), a configurable countdown and distinct start and end sounds; long-press resets the targets; a deliberate double tap starts a round (switchable, off by default; a single tap on the video never starts one). *Status (2026-12-19, built; not yet run on the phone):* a four-step wizard card over the picture (Prop the phone and step back, Throw a few times with the count, Set the targets, Start), one big button each and a Skip; it shows at launch if there are no saved targets (the saved setup loads a moment after the first frame, so it can flash briefly) and ends when a round starts. Spoken cues use `TextToSpeech` (`Speech`, no permission, off-able): the wizard steps, the countdown numbers, "Go" and "Time". The countdown is 3, 5 (default) or 10 s (`RoundFlow.start` now takes the length). Distinct sounds: the start is a rising pair of notes, the end a falling pair, the last-seconds beeps unchanged. A long press (0.8 s, no movement) on the picture resets the targets, never during a round; a double tap starts a round if "Double tap starts a round" is on (off by default); a single tap never does. App-only prefs `countdownSec`, `spoken`, `doubleTapStart` are stored beside the others.
4. **Audit.** Every tappable at least 48 dp (checked with the layout inspector or a Compose test), TalkBack labels and order, target colors that do not rely on red against green, fold and unfold during practice and during a round (by hand and a device test), `docs/android.md` and the live test section. *Status (2026-12-19, built; not run on a phone):* a static audit of `LiveScreen.kt` found every tappable at least 48 dp: rail buttons and the length chip 48 dp, Start/Stop 72 dp, Skip and the summary's Done at least 48 dp (Done was 40 dp and is fixed), the wizard's buttons, the sheet's steppers and Close 56 dp. Each settings switch row is now one toggleable row (56 dp, role Switch, the label and state read together) rather than a small switch. TalkBack: every rail button has a content description (the toggles read their state), the picture has a description of its gestures, and the status message is a polite live region. Colors: a hit flashes blue and a miss orange (the web's green and red are not used), and a miss also draws a cross at its peak, so hit and miss differ by shape too. `PostureTest` (JVM) covers the layout choice (cover, inner, tabletop, and a vertical or flat hinge). Not done: a Compose or instrumented test of touch-target sizes and of a fold during a round needs the Fold attached; the by-hand checks are in `LIVE-TESTS.md`. Review fixes: the TTS language is set once the engine is ready (no English voice means silence), `options` is volatile, the tabletop hinge position is clamped to 25 to 75% of the window height, and the ball count is fixed during a round. A vertical half-open fold (book posture) uses the inner layout, whose side panel may sit across the hinge; not handled yet. The detector-class ball colors (red and green among them) are the balls' own colors, drawn as the web does, and are not changed.

*Done when:* a full setup and round is done with the phone propped, using only the on-screen controls, on both Fold screens and in tabletop posture; a touch-target audit finds none under 48 dp; a fold or unfold during practice and during a round leaves the app working (a device test and by hand).

### N7 Round dashboard and history (L)
The round dashboard (scatter of peaks over the still, tempo, spread, drops, thirds, comparison with earlier rounds) and the time-series charts on Compose `Canvas`, as swipeable cards with pinch-zoom on the charts. Round history on Room (SQLite): rounds and their details, totals, filters by length, balls and pattern, editing the ball count and pattern, delete and clear. Export and Import use the web app's JSON. `docs/data-formats.md`.
*Done when:* a history exported from the PWA imports into the app and the reverse, with identical totals; a round's dashboard matches the web numbers for the same peaks.

### N8 Modes, audio, trails and effects (L)
Beat (metronome) mode with sample-accurate scheduling (`AudioTrack` in low-latency mode; Oboe only if measurement says so) and output-latency compensation including Bluetooth, with the visual pulse as the fallback; Sniper and Basic modes; arcade popups and the sound pack (reuse `public/sounds/`); the trail looks (comet, ball color, beads, neon, psychedelic) on Canvas with a frame-time budget check; Auto-correct targets; 3, 4 and 5 balls with pattern or siteswap entry.
*Done when:* Beat mode is usable on the phone with the speaker and is measured on Bluetooth (the limit is written down if it is not), and each mode and look matches the web behavior in a side-by-side check.

### N9 Performance, heat and robustness (L)
Turns the 9.2 measurements into guarantees. Thermal-aware cadence using `PowerManager.getCurrentThermalStatus` and the thermal headroom API (more frames per detection, or a fall back to `ball-320`, as the phone heats; the HUD says so); thread counts tuned (4 against 2); a time-boxed look at a GPU or NPU path (ONNX Runtime QNN on the Snapdragon NPU, or the LiteRT GPU delegate with the model converted), kept only if it beats 36 ms cold and does not slow when hot; frame-drop and camera-error handling; interruption flows (a call, backgrounding, another app taking the camera); a heat notice before a long session; JankStats for the UI.
Budgets (to confirm from a first measured run): capture 60 fps; at least 20 detections per second median over a round; the tracker under 2 ms per frame; no UI frame over 16 ms in a round.
*Done when:* a 10-minute off-charger session on the Fold holds the budgets in its last minute, or the heat limit is measured and written in the user guide.

### N10 Packaging and release (M)
The application ID and name decided; an adaptive icon from `tools/makeIcons.ts`; release signing (the keystore never in the repo); R8 with the ONNX Runtime JNI kept; arm64-only splits or an App Bundle (the ONNX Runtime library is 36 MB and a model about 10 MB); an About screen with the source link and the AGPL, ONNX Runtime (MIT) and model-weights notices; docs: a README section, an Android section in `docs/user-guide.md`, `docs/android.md`, and `android/DEPLOYMENT.md` brought from "planned" to as built.
*Done when:* a signed release APK installs on the Fold from a clean state and passes N11.

### N11 Parity acceptance (M)
The web app's acceptance, on the phone: peak error on the fixture-clip replays (clips A1, G3, J1, K1, L2) within the web numbers; ID stability on a live 3-ball round; the 5-minute heat run; feedback lag measured; a written list of the web features not yet in the app.
*Done when:* the numbers are in this file and the user signs off.

## 7. Non-goals (for now)

- Replacing or changing the PWA; iOS (the web app on iOS is the PWA, web SPEC 9.13).
- A server, accounts or any network use.
- The back camera and a camera or lens picker (a v2 question).
- Phones other than the Fold verified in v1 (they may work).
- Everything in the web SPEC's non-goals (depth hardware, multi-person, siteswap recognition).

## 8. Tech stack

- **Language and UI:** Kotlin; Jetpack Compose and Canvas drawing; Material 3 components where they meet the touch-size rules.
- **Camera:** Camera2 (YUV_420_888 `ImageReader`), `MediaExtractor` and `MediaCodec` for the video-file source.
- **ML:** ONNX Runtime for Android (MIT), the web app's `.onnx` models.
- **Storage:** DataStore for settings; Room (SQLite) for rounds, details and history.
- **Audio:** `AudioTrack` (low-latency); Oboe only if measured to be needed. `TextToSpeech` for the setup cues.
- **Foldables:** Jetpack WindowManager.
- **Build:** Gradle (Kotlin DSL), R8, an `android/core` JVM module for the pure logic.
- **Tests:** JUnit on `core` (the translated web tests plus the golden replays); instrumented tests on the device for the camera, lifecycle and folding.
- **License:** AGPL-3.0 for the repo. Allowed: Kotlin, AndroidX, Compose, Room, DataStore (Apache-2.0), ONNX Runtime (MIT). kotlinx-serialization-json (Apache-2.0) in `core`, which reads and writes the web app's JSON (settings, history, track logs); its types stay out of the module's public API (only text-in, text-out functions are public). Anything else is checked against CLAUDE.md before it is added.

## 9. Acceptance criteria

The first release (N5) and the full port (N11):

- **N5:** a 1-minute round of 3 balls on the Fold scores correctly, at 60 fps capture and at least 20 detections per second, and its log scores with `eval:peaks`.
- **N11:** on the fixture-clip replays, peak error and recall are within the web numbers; stable IDs on a live round; a 5-minute heat run holds the N9 budgets or the limit is documented; feedback appears within 100 ms of the peak (as on the web); every setup action and round works by touch alone on both Fold screens and in tabletop posture.

## 10. Open questions

1. **Distribution:** sideload APKs only, or a store? It affects signing, a privacy policy and N10.
2. **Application ID and app name.**
3. **Minimum Android version** (assumed 26), and whether phones other than the Fold are verified in v1.
4. **Camera choice** (back camera, wide lens): v1 is the front camera, as decided in web M9; revisit in v2.
5. **GPU or NPU path** (N9): worth the conversion work, or is the CPU enough with thermal-aware cadence?
