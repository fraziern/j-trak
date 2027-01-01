# J-Trak web app — Product & Technical Spec

A browser web app that watches a person juggling balls through a camera, tracks every ball in real time, and lets the juggler set two symmetrical virtual **targets** at the top of the pattern and try to hit them with each throw's peak.

*Compacted 2027-01-01: this file keeps current behavior, decisions, key results and open work. The full development log (every measurement and superseded attempt) is in git: `git show 7448d1a:SPEC.md`.*

**Paths:** since 2027-01-01 the web app is in `web/`, and `src/`, `test/`, `tools/` and `public/` here are relative to it. The models, sounds and ball class list that the Android app also uses are in the repo's `shared/`; `training/`, `docs/`, `android/` and `fixtures-private/` are at the repo root.

## 1. Decisions locked in

| # | Decision | Rationale |
|---|----------|-----------|
| D1 | **Must work with normal room lighting on** (dim room is a bonus, not a requirement) | Real-world practice happens with lights on |
| D2 | **ML-based detection**, no special hardware (no Kinect) | Keeps it a true zero-install web app |
| D3 | **Hybrid tracking**: periodic ML detection + per-frame cheap tracker (LED color + gravity-model motion prediction) | ML robustness with high frame rate; parabolic flight is highly predictable |
| D4 | **Pose-based auto target placement is a later feature** (MediaPipe Pose) | Nice-to-have; manual placement first |
| D5 | **Open source under AGPL-3.0; detector is Ultralytics YOLO** | Project is public, so AGPL obligations are met; Ultralytics gives the best training + ONNX export tooling |
| D6 | **Baseline machine: the dev Windows PC with a discrete GPU.** WebGPU is the primary inference path; WASM is a fallback that only needs to work, not hit 50 fps | Benchmark on the hardware actually used for practice |
| D7 | **3 balls at MVP**; 4–5 later (now M7, see `docs/multi-ball-plan.md`). Tracker code stays N-generic, but tests and acceptance cover only 3 until M7 | Keeps M2/M3 scope tight |
| D8 | **LED mode: each ball a distinct fixed color** for MVP. Same-color and color-cycling/flashing modes come later | Color gives ball identity cheaply; the balls are configurable, so this is a practice setting, not a limitation |
| D9 | **Hit = peak inside the target circle, plus a graded 0–100 score** (see §4) | Binary hit for streaks, score for finer feedback |
| D10 | **Front-facing camera only** (roughly perpendicular to the throwing plane) | Symmetrical L/R targets only make sense in this view |
| D11 | **Practice stats + timed drills** in M5; a full game layer later, designed when we get there and built on existing capabilities | Ship the useful core first |
| D12 | **Recorded footage stays private**: clips and their ground-truth logs live in gitignored `fixtures-private/`. Public unit tests use synthetic trajectories. Fine-tuned weights are published (AGPL), the footage they were trained on is not. The same holds for clips that players send in (2026-12-26, `android/SPEC.md` A-D11) | Privacy, while still meeting AGPL obligations |
| D13 | **Accuracy matters most on clips where the balls are far away and small in the image**, less on close clips where the balls fill more of the frame | Far, small balls are the hard case for detection, color search, tracking and peak positions (a few px of error is a large share of the ball), and a juggler may stand back to fit a big pattern; close, large balls are comparatively easy, so a gain there says little |
| D14 | **Indoor performance comes before outdoor.** A change to the default models or the tracker must not make indoor accuracy worse for an outdoor gain; outdoor gets an alternative the user picks (the `ball-outdoor-*` models, the Color search switch), not a new default | The usual use case is indoor practice (D1); the outdoor test clip is one wall and a few minutes of footage, while the indoor clips span several rooms and cameras |

## 2. Defaults chosen

- **Platform:** desktop Chrome or Edge with a webcam first; phone support is M9 (Android Chrome on a Samsung Galaxy Z Fold 7, front camera, landscape only; iOS later). A separate native Android app (Kotlin, 60 fps camera, touch-first UI) is planned beside the web app, which it does not replace: see [android/SPEC.md](../android/SPEC.md).
- **Balls:** 3-ball cascade first; support up to 5 later (D7).
- **Camera:** fixed (tripod/desk), facing the juggler, whole pattern in frame (D10).
- **Display:** mirrored "selfie" view by default (toggle).
- **Ball size in the image (D13):** judge detector, tracker and peak changes on the far clips with small balls first. When a change helps close clips but hurts far ones, it does not ship. Report pixel errors with the ball's size beside them (px and as a share of the ball's diameter), and report fixture results per clip, not as one average over close and far clips, so a close-clip gain cannot hide a far-clip loss. Pixel thresholds already scale with the frame height; where a limit should scale with the ball's size instead, prefer that.

## 3. Core user flow

1. Open app → grant camera → live mirrored preview.
2. **Calibrate:** stand in position; drag a rectangle to set the **pattern box** (later: auto from pose).
3. **Targets:** two circles appear at the top corners of the pattern box, mirrored around the box's vertical center line. Dragging one moves both symmetrically; a slider sets radius (difficulty).
4. **Juggle:** each ball's throw peak is evaluated against the targets. Hit → flash + sound + score; miss → subtle marker where the peak actually landed.
5. **Session stats:** hits, accuracy %, mean score, current/best streak, left vs right accuracy, peak-height consistency.

## 4. Hit definition

- A **peak** is the apex of a ball's flight: where predicted vertical velocity crosses zero, interpolated between frames using the tracker's fitted parabola (sub-frame precision; don't rely on the raw frame).
- A **hit** = peak position falls inside a target circle.
- Each peak is attributed to the **left or right** target by which side of the center line it's on.
- A peak outside both targets counts as a miss for the target on its side.
- Only peaks above a configurable minimum height (default: bottom of target − 1 radius) count, so low passes/carries are ignored.
- **Score** (D9): `score = round(100 × (1 − dPx / radiusPx))` for a hit, where `dPx` is the distance from the peak to the target center; a miss scores 0. *(Default chosen: linear falloff. Revisit if it feels wrong in practice. Scoring that does not depend on the target size is on trial in the Android app: `android/SPEC.md` N12.)* Each peak also records its signed offset `(dxPx, dyPx)` from the target center for consistency stats.

## 5. Tracking architecture

```
camera frame ──► Frame scheduler (requestVideoFrameCallback)
                    │
       every N frames / on track loss
                    ▼
              ML detector (worker) ──► detections
                    │
every frame         ▼
   ─────────► Tracker: per-ball Kalman filter, gravity motion model
              + color/brightness blob refinement in a small ROI
                    │
                    ▼
              Track manager (assoc., birth/death, ID stability)
                    │
                    ▼
              Peak detector ─► Hit evaluator ─► UI / audio / stats
```

### 5.1 Detector
- Small object detector with one class per ball color (red, green, blue, unknown; *decided 2026-12-01*, see 4.3) exported to **ONNX**, run with **ONNX Runtime Web** (WebGPU backend, WASM fallback) inside a **Web Worker**.
- Model: **Ultralytics YOLO nano** (benchmark YOLO26n vs YOLO11n; pick the faster one at acceptable recall). Export with `yolo export format=onnx`.
- Start from the COCO-pretrained weights (has a "sports ball" class) to benchmark; **fine-tune on own footage** of LED balls (lit and unlit, lights on/off, motion blur at peak) with the ball colors as classes (lit balls by color; unlit or other colors as `unknown`).
- License: Ultralytics code and all trained weights are AGPL-3.0, so the whole project is AGPL-3.0 and its source (including fine-tuned weights) must stay publicly available.
- Input resolution: benchmark 320 vs 416px (the dGPU baseline makes 416 realistic); run every N frames (start N=3, adaptive to measured inference time) and immediately when a track is lost.

### 5.2 Per-frame tracker
- State per ball: position, velocity; motion model = constant gravity in screen space (estimate g in px/s² during calibration from observed parabolas).
- Each frame: predict → search a small ROI around the prediction for the ball using HSV color/brightness thresholding of that ball's learned LED color → update. *(The color search is off by default since 2026-12-07, see 3.9: detections alone drive the tracker.)*
- Association: Hungarian matching on predicted position + color similarity (distinct colors per D8 make color a strong ID cue).
- Track lifecycle: born from detector hits, killed after M frames unmatched; caught/held balls (in hand) are allowed to go "dormant" rather than die.

### 5.2a Literature review (2026-12-02)
Compared against a report on real-time ball tracking (TrackNet, 3D methods, YOLO + ByteTrack + Kalman, SAHI): **no change of architecture**. Rejected: TrackNet (one ball, no identity, heavier than YOLO on WebGPU), 3D or multi-camera (D2, D10), server-side inference.
- **ByteTrack-style low-score second pass: tried, not merged** (branch `experiment/bytetrack-low-score`). Faint boxes are rare (1–6% of boxes), and live on G1 stable IDs fell from 98.7% to 68.6% (real swaps, probably because it matched on position only). G3 looked better, within the spread between runs. If revisited, gate faint boxes on the model's color class first; reopen if a weaker model makes faint boxes common.
- **Track-following detector crop** for far clips (D13): only if far-clip recall or center error proves the limit (4.3).
- **Peaks from a least-squares parabola** with g fixed to the learned gravity: adopted in 3.1.

### 5.2b Tracking zone (2026-12-05)
To cut false tracks from lamps, detector boxes and color-search blobs centered outside the pattern box grown by 0.6 box widths at each side, 0.75 box heights above and 1.5 below are kept from the tracker (`src/game/trackingZone.ts`). The zone stretches to take in the targets (3 radii around each center). Off without a box and between rounds; it comes on with the Start countdown. The detector still sees the whole frame, and the track log keeps every box and blob plus the zone (`z` records), which the replay tools apply. Dev: `?zone=off`, `?zone={"side":0.3,"top":0.5,"bottom":1}`, `?idlezone` (on between rounds; `live:round` uses it). The tracker HUD draws it dashed amber.
- *Result:* with no balls in view, a log with 20,346 boxes on lights gave no births, tracks or peaks (zone off: 9 IDs, 1 peak). Offline, peaks are unchanged on all five ball clips. The side margin is the tight one: it was widened from 0.5 to 0.6 after a live box came close to the edge.
- *Known limits:* a lamp inside the zone still gets through; a saved box that no longer fits hides balls outside it in a round until a new Suggest, which only moves the box sideways (**Clear box** first after a big change).

### 5.3 Performance budget
- Target ≥ 50 fps processing on the baseline PC (D6); never block the main thread on inference.
- Measure and display: capture fps, tracker ms/frame, detector ms/inference, detector backend, detector cadence.

## 6. Milestones & steps

Each step is small, self-contained, and ends with a **Done when** check that can be verified before moving on. Work in order; don't start a step until the previous one passes. Outside M9, steps without a *Pending*, *Done when* or *in progress* note are done. Step numbers are cited in code comments and docs: never renumber them.

### M0 — Skeleton

*Done 2026-11-30.*

- **0.1 Scaffold.** Vite + TypeScript (strict), ESLint + Prettier, Vitest, AGPL-3.0 `LICENSE`, npm scripts.
- **0.2 Video-file source.** A local clip drawn on a canvas at native resolution, with play/pause, seek and rate.
- **0.3 Frame scheduler + HUD.** A `requestVideoFrameCallback` loop emits `{ frameIndex, mediaTimeSec, width, height }`. A frame is a **discontinuity** (don't diff across it) from `seeking` until the first frame after `seeked`, or when media time goes backwards or jumps forward by > 0.5 s (`DiscontinuityDetector`). HUD: *clip fps* is only measured at rate ≤ 1; *missed* = callbacks the page never saw; *seeks/jumps* counts events (one slider drag = one); *frame cpu* = main-thread time. Firefox is not a target (~25 capture fps against Chrome's ~58 on 1080p60).
- **0.4 Camera source + mirror.** `FrameSource` with `VideoFileSource` and `CameraSource`. The camera asks for the front camera at 1280×720, 60 fps as *ideal* constraints. Mirror is one display-only toggle for both sources, on by default: a canvas transform that the overlays share (`mirror.test.ts`).
- **0.5 Record fixtures.** Clips in `fixtures-private/` following [docs/recording-fixtures.md](../docs/recording-fixtures.md), listed in `fixtures-private/README.md`.

### M1 — Detection

*Done 2026-12-01.*

- **1.1 Model export.** `training/export.py` exports the pretrained YOLO11n and YOLO26n to ONNX at 320 and 416 (opset 17, fp32, static input). They are not committed; regenerate them. Shapes: `training/README.md`.
- **1.2 Pre/post-processing (pure).** `src/detect/` (`letterbox`, `decode`, `nms`, `postprocess`): score ≥ 0.25, NMS IoU 0.7 per class, ≤ 300 detections. The output layout (raw or end-to-end) is picked from the tensor dims. Boxes come out in unmirrored video pixels, clamped to the frame.
- **1.3 Detector worker.** `Detector` interface; ONNX Runtime Web in a worker, WebGPU falling back to WASM; the `.wasm` is self-hosted (no CDN). WASM is single-threaded unless the page is cross-origin isolated, so no COOP/COEP headers are required. The main thread resizes each frame to the letterbox size and transfers it as an `ImageBitmap`. One detection in flight; results are dropped across seeks and source or model switches. *Finding:* the COCO models do not detect lit LED balls (best score ≤ 0.08 on A1), hence M4.
- **1.4 Benchmark mode.** `benchmark.html` (dev only). Baseline PC: **NVIDIA GeForce RTX 3070 Laptop GPU** (8 GB) through `npm run open:gpu`; WASM on its CPU. G3, 100 frames, 2026-12-01 (model ms mean / round trip ms mean / detections per second):

  | Model | WebGPU | WASM | Balls/frame |
  | --- | --- | --- | --- |
  | ball-416 | 22.8 / 26.6 / 37 | 126.4 / 131.1 / 7 | 2.79 |
  | ball-320 | 23.8 / 27.0 / 36 | 75.8 / 79.8 / 12 | 2.88 |
  | yolo26n-416 | 24.7 / 28.1 / 35 | 134.3 / 140.0 / 7 | 0.03 |
  | yolo26n-320 | 24.8 / 27.7 / 36 | 86.9 / 91.7 / 10 | 0.00 |
  | yolo11n-416 | 16.6 / 21.3 / 46 | 149.7 / 155.2 / 6 | 0.13 |
  | yolo11n-320 | 14.1 / 17.7 / 56 | 89.8 / 94.2 / 10 | 0.05 |

  *Findings:* on WebGPU the input size barely matters for YOLO26 (per-run overhead), so the architecture (YOLO11n) is the speed lever; on WASM 320 is ~1.7× faster than 416; nothing reaches 60 detections/s, so cadence control (1.5) is needed. *Decided:* **`ball-416` is the default on WebGPU; WASM runs `ball-320` instead** (`wasmModelId`, `modelForBackend` in `src/detect/models.ts`). A ball model trained from YOLO11n is deferred.
- **1.5 Cadence control.** `src/detect/cadence.ts`: detect every N = ceil(round trip / frame interval) frames (1–8), by wall clock, so it is right at any clip speed. `request()` forces the next frame, as does a discontinuity; a paused frame is always detected. Results carry their frame's `mediaTimeSec`. Baseline PC: 60 fps capture, every 2nd frame (~30 detections/s).

### M2 — Tracking

*Built; the 2.8 criterion is met on every clip checked since 2026-12-03 (3.9).* Judge tracker changes by ring error as well as ID and line counts, per clip, with several runs: the same settings vary up to 2× between runs in line counts.

- **2.1 Synthetic trajectories (pure).** `test/synth/cascade.ts`: `generateCascade` gives sampled frames and exact peaks; `observe` turns them into noisy, dropped, decimated detections (seeded). Extended in 7.2.
- **2.2 Gravity Kalman filter (pure).** `src/track/gravityKalman.ts`: state `[x, y, vx, vy]`, gravity as control input, variable `dtSec`. At 2 px noise the position RMSE is 0.91 px.
- **2.3 Track manager.** `src/track/trackManager.ts`, `hungarian.ts`; overlay `src/ui/trackOverlay.ts`.
  - Pixel gates and gravity scale with the frame height (`trackerOptionsForFrame(heightPx)`). Births need score ≥ 0.7; a tentative track has no ID until 3 matched rounds; a second box next to a matched or newborn one is ignored.
  - Late detections are applied at their own frame (filter snapshots, then replay to now).
  - A ball at rest is "held" (gravity off); a track that misses while slow goes dormant and wakes on a detection in a gate that grows with time; a measurement far off the prediction restarts the filter (throw or catch).
  - *Known limit:* a leftover detection near a lost track's last position can be re-attached to it even if it is another ball (the class gate, 2.6, now refuses another color).
- **2.4 Color learning.** `src/track/color.ts`: `sampleBoxColor` (HSV of a box's bright, saturated pixels, sampled in the detector worker) and `ColorLearner` (running mean per track). On G3 green and blue are only ~25° of hue apart.
- **2.5 ROI color refinement.** `src/track/roiBlob.ts`, `roiSearch.ts`, `src/capture/roiWorker.ts`: between detections, find the track's hue (±20°) plus the white-hot core near the prediction and use it as a measurement at its own frame. **Off by default since 2026-12-07** (the **Color search** switch; see 3.9).
  - *Why a worker:* reading the video frame back on the main thread costs 10–23 ms whatever the region size; `createImageBitmap` on the main thread and reading in a worker costs 0.3 ms there and ~8 ms in the worker.
  - *White core:* lit balls are almost saturated white with a colored fringe; counting the core brings the median center error to 1.7 px.
  - *Runaway rings, fixed:* `maxFlightSpeedPxPerS` (3,300 px/s at 720 px) bounds guessed and filtered velocity: a blob that would exceed it is ignored, a detection restarts the track. A track unseen for `coastTrailSec` (0.2 s) stops extending its trail, and one falling below `maxYPx` (1.3 frame heights) is dropped. A blob more than `blobReachSizes` (2.5) ball sizes plus 4 sigma off the path is ignored.
  - *Brightness floor:* `brightMinValue` 0.8 for hues 8–45° and 190–260°, because skin and the blue glow on clothes passed as the ball. Off-ball blobs on the red track fell from 22–39% to 1%, on the blue from 8–11% to 1–2%.
  - *Ring error* (`src/track/liveError.ts`, HUD): the ring as drawn against the detector's centers for that frame. Live it was 14–21 px on A1 and G3, mostly one-frame-ahead prediction during throws and catches; the corrected trail, which scoring uses, is within 3–4 px (median).
  - *Tried and dropped (no gain or worse):* confirming a far blob before restarting, Huber weighting, blocking restarts after a blob, a tighter detection gate, larger restart radii or `restartSigmas` (fewer restarts, worse rings on A1), a blob-size noise model.
  - *Accepted:* a few short sideways jumps when two balls of the same hue are close together and only one is detected.
- **2.6 Color-aware association.** Identity comes from the model's color class, not the box hue.
  - *Hue cost* (`colorAssociation`): **off**. Box hue is unreliable (all of G3 reads about 149°), so correct boxes were refused and G3 got worse.
  - *Parked IDs:* a confirmed track of a color class that dies is parked for `parkSec` (5 s), and the next confirmed track of that class takes its ID. It assumes one ball per color. Most of G3's churn was balls leaving through the bottom of the frame and returning. Live on G3, one ID per color went from 66–68% to 88%.
  - *Class gate* (`classGate`): **on since 2026-12-03**. Tracks keep decayed votes of the color class; a box of another class scoring ≥ `classVetoScore` (0.5) is not matched. Stable IDs live, on / off: A1 100 / 100%, A2 99.3 / 94.9%, G3 99.1 / 94.1%. An earlier run had A2 worse with it, so repeat if A2 regresses.
- **2.7 Gravity estimate.** `src/track/gravityEstimate.ts`: parabola fits over 0.35 s windows of each track, median of the last 40 (used from the 8th), fed to every filter and to the peak detector; reset on a source change, not on a seek. Within 2% on synthetic data. It differs by camera setup: G3 11,400 px/s², A1 4,600.
- **2.8 Track log + ID-stability metric.** **Save track log** (any build) downloads the frames, detections, blobs, tracker decisions and peaks. `npm run eval:tracks` (`src/track/idStability.ts`) reports the share of in-flight track-frames whose ID follows its usual color (stable), *one ID per color* (also counts rebirths), and a check against labeled frames. Identity is the model's color class, or hue for logs with fewer than two classes; balls of one color cannot be told apart. *Criterion:* ≥ 95% on the lights-on clips.

### M3 — Targets & hits (MVP)

- **3.1 Peak detector (pure).** `src/track/peakDetector.ts`. Fits each active track's corrected trail with g fixed to the learned gravity; the apex time is sub-frame. Each peak is reported once, a median 8 ms after the apex on synthetic data. Current rules:
  - windows of 0.4 to 0.12 s, the longest whose residual is close to the best; at least 4 samples (7.3); residual limit `max(4 px at 720p, 0.18 × ball size)`. The fixed limit alone rejected 40% of live throws.
  - the track was seen rising within `maxSinceRisingSec` (0.45 s) of the apex, and at most one peak per 0.3 s. A track that lost its fits while rising may still report at its first clean fit, under stricter limits.
  - held, dormant and unconfirmed tracks, and trails more than 0.1 s old, report nothing.
- **3.2 Pattern box.** `src/game/patternBox.ts`, `src/ui/patternBoxInput.ts`, `patternBoxOverlay.ts`. Draw, move and resize; stored in unmirrored video px and scaled to a new frame size; Escape abandons a drag. Unchecking only hides it.
- **3.3 Symmetrical targets.** `src/game/targets.ts`, `src/ui/targetInput.ts`. The one stored target is **relative to the pattern box** (`xFrac` in half box widths from the center line, `yFrac` in box heights below the top, `radiusFrac` in box widths), so targets follow the box; `targetCircles` derives both circles. Default radius 0.1 box widths, touching the box's top and side edges. Centers stay in the frame. The pattern box owns the pointer while it is being edited.
- **3.4 Hit evaluator + score (pure).** `src/game/hits.ts`, `evaluatePeak`: per §4. A peak exactly on the edge is a hit that scores 0; one on the center line goes to the right; one more than `belowTargetRadii` (1) radii below the target's bottom edge is a low pass (null). **`Side` is video-space**, not what the player sees.
- **3.5 Feedback.** `src/game/feedback.ts`, `src/ui/feedbackOverlay.ts`, `audioFeedback.ts`. A hit flashes the target, floats the score, draws a dot at the peak and plays a tone (440 Hz at the edge to 880 Hz at the center); a miss leaves a red cross for 2 s, with an optional **Miss sound**. HUD `peak lag` read 10–15 ms live, a lower bound (no camera exposure, delivery or display time).
  - *Slow detector:* on battery or a Silent power plan detection takes ~5× longer and tracking collapses. The HUD shows a `warning` when the round trip is over 80 ms (`src/detect/slowWarning.ts`).
- **3.6 Live stats.** `src/game/stats.ts` (pure reducer). Hits are counted by `hit`, not `score > 0`. Stats keep video-space sides; `ui/` maps them to left and right as drawn, so toggling Mirror relabels without losing data.
- **3.7 Peak labeler (dev).** `peaks.html`: step by exact frames and click each ball at its apex; saved to `fixtures-private/peaks/<clip>.json` (format in `docs/data-formats.md`). **Convention:** label a stretch with every apex marked; evaluation scores only peaks between the first and last mark.
- **3.8 Regression runner.** `npm run eval:peaks -- <track-log.json>` (`src/peaks/peakEval.ts`) matches a live log's peaks to the marks (within 0.15 s and 2.5 ball diameters) and compares with the previous run. Extras are split into peaks the app ignores as low passes and those it counts.
- **3.9 MVP acceptance** (§9; baseline PC, Chrome, WebGPU).
  1. **Stable IDs ≥ 95%: met** since the class gate and the brightness floor (G3 99.3%, A1 100%, A2 99.6%, B1 100%). G3 still issues 1–2 spare IDs per pass (rebirths).
  2. **Peak error ≤ ~1 ball diameter: met**, 0.08–0.15 diameters on G3 and A1.
  3. **Feedback within 100 ms: met as a lower bound** (10–15 ms); camera-to-screen was not measured.
  4. **≥ 50 fps: met**, 60 fps headless on G3. The live camera was not measured in this step.

  *Open:* end-to-end latency. Transient 150–290 ms stalls seen live on A1 and G3, without script activity (probably GPU or decoder contention); not reproduced headless.

  *Color search off by default (2026-12-07, D14).* Matched of 50 (G3: 51) / extra, mean of 3 headless runs, model of that date:

  | Setup | L2 (dim) | K1 | J1 (overcast) | G3 | A1 |
  | --- | --- | --- | --- | --- | --- |
  | Color search on, old detector | 42.7 / 0.3 | 49.7 / 0 | 25.3 / 12 | 50.3 / 4 | 47.0 / 0 |
  | **Off + late fit (the default)** | **50 / 0** | 50 / 2.3 | 26 / 9 | 50.7 / 4 | 47.3 / 0 |

  - *Why:* blobs mislead on washed-out balls (on J1 they pulled tracks off the ball and cost restarts near the apex), and no clip did better with them on once the late fit was in. J1's recall was fixed by retraining the model (4.4).
  - *Tried and reverted:* `restartGuess: 'detections'` and `blobRestartNeedsDetection`. A replay reuses the live blobs, so it cannot judge a blob change. Not built: switching the search by light (the blob found rate, 73% on J1 against 98% on G3, is a candidate signal).
  - *Settings version:* `settingsVersion` 2 resets `colorSearch` once for older saves. Bump it and list the field in `resetOnNewVersion` whenever a key default changes.

  *Peaks only after a throw (2026-12-08):* `maxSinceRisingSec` (3.1) stops the small parabola of a ball carried to the hand from being reported and blocking the real apex (L2 48.3 → 50, K1 49 → 49.7). Latest 3-ball regression: see 7.3.

  *Open:* A1's startup misses (throws in the first 1.6 s, before the detector is up to speed); G3's extras at 19–20 s (possibly unmarked throws).

### M4 — Custom model

*Done 2026-12-05; brought forward to after 1.3 because the pretrained models don't detect the balls. All scores and commands are in `training/README.md`.*

- **4.1 Ball labeler (dev).** `labeler.html`: box each ball with an identity and accept the frame; exact stepping from the MP4 index (`src/labeler/mp4Index.ts`; MP4/MOV only). Saves `fixtures-private/labels/<clip>.json` and frame JPEGs through a loopback, same-origin dev API (`tools/labelerPlugin.ts`). `training/build_dataset.py` makes the YOLO dataset, split by clip; `--exclude` leaves clips out of both splits, `--preview` draws the boxes. Suggestions are never saved until accepted.
- **4.2 Labeling + dataset.** Label with a stride; hold out whole clips. Suggestions merge the model's boxes (`fixtures-private/models/ball-416.onnx`, `M` re-runs it) with boxes carried over from accepted frames (`mergeDetections`), never matching a box of another color.
  - *Clip colors:* once an accepted frame has the clip's ball count (`_Nb_`, else 3) and no `unknown`, its colors are the clip's palette (`clipPalette`, `maskToPalette`, `fitPalette`), which suggestions and new boxes follow.
  - *Labeled area:* after 5 accepted frames with boxes, suggestions outside the rectangle around all accepted boxes, widened by 1 median box size, are dropped (`labeledArea`).
- **4.3 Fine-tune.** `training/train.py` (from YOLO26n, offline) and `training/evaluate.py` (recall and precision on held-out clips). *Decided:*
  - **Color classes**, not one `ball` class: identity at about the same detection quality. Other colors become `unknown`.
  - **Whole-frame input.** A crop mainly buys speed and must follow the tracks with a full-frame fallback, so only if the 320 input becomes necessary.
  - **Empty-frame clips only from places that also have ball clips:** H1 alone taught the model to ignore balls at that wall (G3 recall 0.925 → 0.269; fixed by adding ball clip G4). `H1_lights-dim_02` is held out for that reason.
  - **Ship the one-to-many head (2026-12-22):** `train.py` exports the raw head (NMS in `src/detect/postprocess.ts` and its Kotlin port), because the NMS-free one-to-one head finds far fewer balls on hard clips (70% against 95%, same weights). `evaluate.py` scores a `.pt` with the one-to-many head; give it the `.onnx` to score what ships. `ball-320` and `ball-outdoor-*` are still end-to-end exports.
- **4.4 Ship the model.** The ball weights are public, committed in `shared/models/`, listed in `src/detect/models.ts` and served in every build; the service worker caches `ball-416` and `ball-320` on install. A retrained model replaces the files. Acceptance (first shipped weights): recall 0.898–1.000 on A2 and G1–G3, where pretrained finds 5 of 478 balls; 58–60 fps median.
  - *Default `ball-416` over time (user decisions):* `ball-color-f1` (2026-12-04) → `m1-55550`, 7 classes (12-09) → `m1-07` (12-09) → `n1`, phone rooms (12-19) → `white2-s1` → `white3-s0`, raw head (12-23) → **`backlit1-s0`**, balls in front of a bright window (2027-01-01). `ball-320` (WASM) is still `ball-color-f1-320`.
  - *Outdoor alternative (D14):* `ball-outdoor-416` and `-320` (the J1 retrain) are in the Detector menu, not the default. To become the default, the indoor test clips must show no loss.
  - *GPU:* Chrome on Windows ignores the high-performance adapter request (crbug.com/369219127), so `npm run open:gpu` opens Chrome with `--force_high_performance_gpu`, and the HUD hints when the GPU looks integrated. Ball models merge overlapping boxes across classes at IoU 0.5. A lost WebGPU device turns the detector off.

### M5 — Polish + timed drills

- **5.1 Settings persistence.** `src/game/settings.ts` (`parseSettings` falls back per field), `src/ui/settingsStore.ts` (localStorage `juggle-targets.settings`); saved 250 ms after a change and on `pagehide`. A camera source restarts on load; a clip cannot. `tools/smokeRestore.mjs` checks a restore in headless Chrome.
- **5.2 Target setting aids.** `src/game/practice.ts`: throws between rounds leave apex dots that fade (30 s by default, 5–120); **Suggest targets** (`suggestSetup`) splits the apexes into a left and a right group, moves the box so its center line is halfway between them, and places the targets at the median distance and height; **Start** runs a 5 s countdown. There is no Practice mode any more (6.12).
- **5.3 Difficulty presets.** Removed in 6.10.
- **5.4 Timed drill.** `src/game/drill.ts`: a **Round** menu (Untimed, 30 s to 3 min; default 60 s), the timer at the top left. Wall time, standing still while a clip is paused. Beeps at 3, 2, 1 and the end; throws are scored for 0.4 s after zero, because peaks are found a little late. A clip's loop or seek does not reset a running round. Dragging a target, a new Start or a source change cancels it. *Pending:* cross-check a full round's summary against a saved track log.
- **5.5 Feedback trails.** `src/game/trailShape.ts`, `src/ui/feedbackTrail.ts`: a **Trails** menu with Off and five looks (Comet, Ball color (default), Beads, Neon, Psychedelic), only for balls in flight. Looks 1–4 end a ball width behind the ball.
- **5.6 Session history.** `src/game/history.ts`: a record per finished round with at least one scored throw. Extended in 8.2 to 8.4; storage is now IndexedDB (8.3).
- **5.7 PWA.** `public/manifest.webmanifest`, `tools/serviceWorker.ts`, `tools/pwaPlugin.ts` (writes `dist/sw.js`), `src/ui/offline.ts`. Caches the shell, the ONNX Runtime engine and the default models on install, other models on first use. The cache name is a hash of the files' content. Files come from the cache first; page loads try the network first. A new build takes over once every tab of the old one is closed.
- **5.8 Round dashboard.** A round ends with a full-screen dashboard (`src/ui/dashboard/`, `src/game/roundLog.ts`, `roundMetrics.ts`): every peak on a dimmed still from the start of scoring, offsets over time, tempo, and metrics (accuracy, score, spread, change from the first to the last third, comparison with up to 5 earlier rounds of the same length). *Rules:*
  - only scored throws; offsets in the target radius each was scored with; sides as drawn on screen; time in footage seconds.
  - *Tempo:* a peak is a beat; peaks within 0.1 s are one; gaps over 1.75× the median gap, across a loop or in a drop do not count; rolling window of 6 gaps.
  - *Drop* (`src/game/drop.ts`): 2 s or more without a scored throw; shaded red. A quiet end counts, the wait before the first throw does not.
  - The **Start** button reads **Stop** during a round and ends it, as a click on the video does.
- **5.9 Auto-correct targets.** `src/game/autoCorrect.ts`, on by default. **Once, at the beginning of a run** (2026-12-10; it no longer re-arms after a drop): 5 s of footage after the first scored throw, with at least 4 scored throws and 1 on each side, both targets shift by the average of the sides' median offsets (not under 0.1 radius), and the earlier throws are scored again at their own radius. A drop before the correction restarts the wait; a manual change or the switch ends it for that run. Targets far above the throws are not corrected, since low passes don't count.
  - *All throws on one side* (`oneSidedShift`, 2026-12-28): with at least 8 throws, fewer than half of them hits, that split into two groups (each at least a quarter of the throws, at least half a radius apart), the center line goes between the groups; otherwise nothing moves. Same rule in the Android app.
- **5.10 Metronome rounds.** `src/game/metronome.ts`, `src/ui/metronome.ts`. Rewards a throw **rate** near the BPM, not landing on the beats (user, 2026-12-07). Tempo 40–420 BPM, default 120; **Match my throws** sets it from the dots.
  - A throw is **on tempo** while the last 6 beat gaps are within 5% of the BPM and vary at most 15%; 5–15% off is fast or slow. A drop empties the window. On-tempo throws are counted, with no bonus points.
  - Pulse, ripple and reverb tail each have a switch. Hit tones are off while it runs. Ticks are scheduled on the AudioContext clock.
  - The dashboard, the history and the scoreboard show the on-tempo results.
- **5.11 Arcade popups.** `src/game/arcade.ts`, `src/ui/arcadePopups.ts`, `soundPack.ts`. Messages at throw milestones (10, 25, 50, 100, then every 50), hit streaks (every 50) and tempo streaks (10, then every 25). Hit-streak and tempo-streak messages give **+100 bonus points**, counted in the total and the history even with popups off, but not in a side's score or the mean, so left and right need not add up to the total. Sounds in `shared/sounds/` are from a CC0 pack; a missing file is silent.
- **5.12 Round modes and sniper rounds (*experiment, branch `experiment/round-modes`*).** `src/game/roundMode.ts`: buttons **Basic**, **Beat** (the metronome) and **Sniper**, with an icon in a bottom corner. In Sniper the radius falls evenly to half (`sniperMinScale`) in the last 20 s of a timed round; hits use the radius at that moment, while the low-pass line and the analysis use the full radius. History does not record the mode.
  *Done when:* each button switches the mode and survives a reload, the icon follows it, and in a sniper round the targets visibly shrink with hits judged against what is drawn. *Pending: a live check.*

### M6 — Clean UI

Goal: while juggling, the screen shows only the video, the targets and their feedback, a large score and the timer. Dark UI only, CSS tokens, system fonts (no downloads), one amber accent, no app title.

- **6.1 Layout and hidden settings.** The stage fills the window. The settings drawer slides out when the mouse is within 32 px of the left edge, a clip's playback bar at the bottom edge; both hide after ~2.5 s (`src/ui/idleReveal.ts`, `chromeReveal.ts`). A tap in an edge strip works on touch. Short messages are toasts.
- **6.2 Tracker HUD toggle and score.** HUD off by default, **H** toggles it. Trails, rings and detector boxes of the tracker are drawn only with it. Big score at the top right while the targets are on.
- **6.3 Visual polish.** Focus states, `prefers-reduced-motion`, works from phone width up.
- **6.4 Score modes and breakout.** **Points** (default) or **Hits only**, with a per-side breakout as drawn on screen.
- **6.5 Start from the video.** A click on the video (a press that moves under 5 px) starts a run, or stops it; not while the pattern box is being edited.
- **6.6 Drag the radius.** Dragging a circle's edge resizes both targets; the body moves them. *Changed (user, 2027-01-01):* a resize (edge or slider) keeps the **gap between the two circles' inner edges**, not their centers, so smaller targets do not end up farther apart (`xFracForRadius`). The gap is the one from when the targets were last placed, so resizing back and forth does not drift; growing gives it up only where the centers reach the frame edge.
- **6.7 Setup without drawing a pattern box.** With no box, Suggest makes one from the apexes (`autoBox`); it stays hidden as the targets' reference frame. **Shift-drag** moves the box and both targets together.

### UI tweaks for later
Small changes to the clean UI (M6), collected here until someone picks them up. All of these are built.
- **6.8 Drawer and video tweaks.** Drawer order Practice, Targets, Display, Source; less-used settings in a collapsed **Advanced**.
- **6.9 Dashboard split.** Time series by **Direction** (default: a Height and a Sideways chart with both sides' lines) or by **Side**. Sideways offsets and dot tooltips show screen direction (right is positive) for both circles; stored rounds keep the away-positive offset and are converted for display. Dev `?demodash` shows made-up data.
- **6.10 No difficulty setting.** Presets removed; one `radiusFrac`, set by dragging an edge or the **Target radius** slider under Advanced. Rounds are compared by length only. The **Targets** switch is in Display, with a reset button.
- **6.11 Source buttons.** **Clip** and **Camera** icon buttons; Clip returns to the last opened clip or opens the file dialog.
- **6.12 No Practice mode (*decided by the user, built 2026-12-19, both apps*).** Two states, a round or no round:
  - *Between rounds:* every throw leaves a fading dot, and with targets set it also flashes hit or miss with its sound, but without the score popup, and counts toward nothing (`RoundScorer.judge`). The score is hidden, Suggest targets always works, and the tracking zone is off (so a far lamp can leave a stray dot).
  - *Start:* the countdown judges nothing; then the dots clear and the round scores from zero with the zone on.
  - *Pending: the web app's live check, in `android/LIVE-TESTS.md`* (Android passed 2026-12-19).

### M7 — 4–5 balls and plain balls (*requested 2026-12-07*)
Full plan: `docs/multi-ball-plan.md`. Any N-ball pattern, the player picks 3/4/5; LED balls in distinct colors, plus plain (unlit) balls in distinct colors. M7 covers 4 and 5 **plain** balls only; 4 and 5 LED balls are in Later (2026-12-09, user). 5-ball work is set aside for now.
- **7.0 Labeler colors.** `shared/ballClasses.json` (red, green, blue, unknown, purple, white, lightblue) is shared by the labeler (keys 1–7), training and the app. **Append only.** A plain ball gets its own color; an unlit LED ball stays `unknown`.
- **7.1 Ball-count setting.** `src/game/ballCount.ts`; a **Balls** menu, default 3. HUD line `balls` with a hint after the count has been off for 2 s. `TrackManager.expectedBalls` with `fullBirthBoost` is a soft cap on new tracks, **off by default (0)**: on J1 it cost real balls their track (22.7 → 17.0 matched) and no clip gained. Re-test on 4 and 5 balls before turning it on.
- **7.2 Synthetic N-ball, any pattern.** `test/synth/cascade.ts` makes cascades, fountains and sync patterns, `test/synth/siteswap.ts` any async siteswap. 4- and 5-ball patterns keep their IDs at 30% dropped detections, plain or colored. IDs are less steady in 534 and 552 (a ball is re-born in about 1 of 6 seeds) and 5 5 5 5 0 (about half), never swapped.
- **7.3 Data-driven classes and tracker identity for N balls (*in progress*).** Done so far:
  - *Lost apexes of straight-up throws:* a nearly still ball at its apex was taken for held after one missed detection. A track that was rising fast a moment ago now keeps flying (`lastRisingSec`, `risingRecently`).
  - *Class list:* `src/detect/ballClasses.ts` reads the JSON, and `identityClasses` is every class but `unknown`. Before, purple, white and light blue were thrown away before tracking.
  - *Tentative gate grows with time* (`tentativeReachPxPerS`, 900 px/s at 720p): a fast fresh throw seen every other frame used to be born again and again and never confirmed.
  - *Peaks from 4 samples* (was 6), for balls picked up in flight. Cost: more raw extras (most are low passes that scoring ignores) and mean error 0.162 → 0.189 diameters.
  - *3-ball regression after all of it (2026-12-09; matched of ~50 / extra, mean of 3):* L2 50 / 0, K1 50 / 0, J1 50 / 1, G3 50.7 / 4.7, A1 45.7 / 0.7.
  - *Not done, and why:* several parked IDs per class (distinct colors make one enough; revisit if two balls share a color); more motion-only identity (waits for a real clip that needs it); limiting the color search to LED balls (it is off, and unlit balls have no hue signature).
- **7.4 Fixtures and baseline.** M1 4 plain (recorded), M2 5 plain, M3 3 plain; the clip name has type and count (`M1_plain_4b`). *Pending: M2 and M3 to record.*
- **7.5 Detector retrain (branch).** Open question: plain balls by color class or one `plain` class (default: by color; decide on eval). *Pending.*
- **7.6 Acceptance for 4/5 balls (plain only).** *Pending for 5 balls.*
  - *4-ball peak goals (2026-12-09, user): recall and precision each ≥ 98%*, pooled over `_05`, `552_02` and `_07` (`live:round --eval peaks --runs 3`). `552_06` is not used for peaks (balls leave the frame). Precision covers the peaks the app counts; low passes don't. **Both met: recall 99.8%, precision 98.6%** (`_07` was trained on, which flatters it a little).

### M8 — Enhanced analysis and a history dashboard (*requested 2026-12-09*)
- **8.1 Visible arcs.** `src/game/throwArcs.ts`, `src/ui/throwArcs.ts`; a toggle, off by default. During rounds, each **counted** throw (hit or miss, not low passes) shows its whole arc, launch to catch, from the peak detector's fit; it fades over 4 s after the catch. Color by the direction of travel as seen on screen: left to right cyan, right to left orange. Arcs are recorded whether or not the toggle is on (the newest 1000), and the dashboard's Peaks panel has a **Peaks | Trails** switch.
  *Done when:* arcs follow the balls' real paths and fade, low passes, held balls and throws between rounds draw nothing, and Trails shows the whole round. *Pending: the user's live check.*
- **8.2 History dashboard.** `src/game/roundAnalysis.ts` works out each round's metrics when it ends (saved as `analysis`; the history format stays version 1, and older rounds show "–"); `src/ui/historyView.ts` shows key numbers, charts and a table, filtered by **Length** and **Balls**.
  - *Metrics:* spread from the target (RMS) and about the throws' own center, with height and sideways parts, in target radii; longest and average run without a drop, drops per minute, time juggling, total throws; change from the first to the last third (accuracy, spread); average BPM and beat steadiness over the gaps between throws.
  - *Ball count:* `balls` is detected, not set: the number of identity colors tracked on most frames (`BallColorCounter`, 3–5, falling back to the Balls setting). Two balls of one color count once.
  - *Not done:* grouping by day or week, moving averages, goals.
  *Done when:* a round saves its metrics, Round history shows them, older rounds still load, and the numbers match the round dashboard's. *Pending: the user's live check (which metrics and charts are useful, the layout).*
- **8.3 Rounds kept on the device.** IndexedDB `juggle-targets` v1 (`src/ui/roundStore.ts`), keyed by the round's end time: `rounds` (records, always loaded) and `details` (`src/game/roundDetail.ts`: everything the dashboard shows, about 0.1–0.3 MB). **Open** on a row shows that round's dashboard again; rows can be deleted. Limit 1000 rounds, oldest dropped first. The app asks for persistent storage and shows whether it was granted.
  - *Migration:* old `localStorage` rounds are copied over, and only then is the key removed. Without IndexedDB the history stays in `localStorage`, without details.
  - *Export and import:* `j-trak-history-<date>.json`, made and read on the device; import skips rounds already here and checks every field, so a bad record cannot break the dashboard.
  *Done when:* a round reopens from Round history after a reload, old rounds move over, and Export then Import on a cleared history restores everything. *Pending: the user's live check.*
- **8.4 Pattern name per round.** An optional free-text **Pattern**, saved in the settings and the record (`pattern`), with a column and filter in Round history. Separate from Balls, which the tracker uses. A valid siteswap (`src/game/siteswap.ts`) sets the ball count (3–5) and overrides the detected one. A saved round's balls and pattern can be edited. *Not done:* editing several rounds at once; comparing by pattern on the dashboard.
  *Done when:* "552" shows up and filters in Round history after a reload, entering it sets Balls to 4, and an edit to an older round survives a reload. *Pending: the user's live check.*

### M9 — Mobile (*requested 2026-12-18; branch `experiment/mobile-app`; 9.2 measured, the other steps not started*)

Goal: the whole app works on a phone, held or propped in **landscape**, with the **front camera**, everything on the device. *Decided (user):* test device Samsung Galaxy Z Fold 7 (Android Chrome); front camera only for v1; landscape only. iOS Safari comes after it works (9.13). No desktop behavior changes. The Fold's two screens (a long, thin cover screen and a nearly square inner one) behave as two devices, and folding mid-session resizes the window and may change the camera; check each step on both.

*Native Android app (decided 2026-12-18, after 9.2):* it gets 60 fps where Chrome gives 30, so the phone's best experience is a native Kotlin app, specified in [android/SPEC.md](../android/SPEC.md) and [android/DEPLOYMENT.md](../android/DEPLOYMENT.md). It does **not** replace the PWA; steps 9.3 to 9.12 stay valid for the PWA on a phone, within Chrome's 30 fps.

- **9.1 Mobile test setup (no phone needed).** A dev tool like `live:round` that opens the app in headless Chrome with a phone viewport and touch emulation, plays a fixture clip, and takes screenshots of the drawer, a round and the dashboard at both Fold sizes in landscape, and across a resize.
  *Done when:* one command writes those screenshots for each size.
- **9.2 Feasibility on the Fold.** Measured 2026-12-18 on the cover screen; the inner screen and a repeat round were skipped (user). To serve the phone: `npx vite --host 127.0.0.1` and `adb reverse tcp:5173 tcp:5173` (Vite's default `[::1]` gives `ERR_EMPTY_RESPONSE`).
  - *Chrome caps capture* at 30 fps (front) and 24 fps (back) under every constraint set (`fpstest.html`), though the track settings say 60. Native Camera2 gives 60.0 fps on all four cameras with the AE range `[60 60]` (`android/spikes/android-fps/`), so the limit is Chrome's.
  - *In Chrome:* `ball-416` on WebGPU takes ~35 ms, ~13 detections/s, and finds about **2.2 of 3 balls**; the round still scored. Probable cause: Chrome exposes for ~33 ms, native 60 fps for 8.3 ms. `ball-320` was dropped (user).
  - *Native detector* (`android/spikes/android-detect/`, ONNX Runtime on 4 CPU threads): 36 ms, 26 detections/s at 60 fps capture, 3 boxes in 82% of detections. XNNPACK slows as the phone heats; NNAPI is unusable (178 ms).
  - *Heat:* skin 42 °C after a 12-minute session on the charger, too hot to be comfortable; no slowdown in the browser.
  - *30 fps alone costs little* on the desktop's clean detection (error 0.07–0.10 diameters; recall drops only on A1, 94 → 88%). The user does not accept that as proof for the phone, which finds fewer balls.
  - *Layout:* Chrome's bars take a third of the height, the drawer a third of the width, and the HUD is cut off (9.3, 9.7).
  - *Hybrid option:* the tracker, peaks, scoring and stats read no pixels (only detections with their color sample, and frame times), so native detection could feed the web app without sending frames.
- **9.3 Landscape only.** Lock to landscape where the browser allows it (manifest `orientation`; `screen.orientation.lock` after fullscreen); elsewhere a "Rotate your phone" overlay in portrait. Check the letterboxing, box and targets on the near-square inner screen. Folding must not lose the setup, the tracker or a running round.
  *Done when:* portrait shows only the overlay, and a fold or unfold between rounds and during a round leaves the app working.
- **9.4 Front camera on a phone.** Keep `facingMode: 'user'` and Mirror on; ask for 720p at 60 fps and take what the phone gives; show the real fps in the HUD and in a toast when it is under 50. A clear message when the camera cannot be opened.
  *Done when:* the camera starts on both Fold screens and the HUD shows its resolution and fps.
- **9.5 Keep the screen on.** Screen Wake Lock while the camera is on or a round runs, asked again when the page becomes visible.
  *Done when:* the screen does not dim during a 5-minute round.
- **9.6 Touch controls.** A visible menu button opens the drawer and one toggles the playback bar, replacing the edge strips (they collide with Android's back gesture); the mouse behavior stays. Controls at least 44 CSS px; a big Start and Stop; a tap on the video no longer starts a round by accident; `touch-action` and overscroll set so the stage does not zoom, scroll or pull to refresh. Check dragging and resizing with a finger, and what replaces Shift-drag.
  *Done when:* every control and setup action works by touch alone, in 9.1's screenshots and on the phone.
- **9.7 Phone layouts and safe areas.** `viewport-fit=cover`, safe-area insets, `100dvh`; the drawer, score, timer, toast and arcade popups sized for a short, wide screen; the dashboard and Round history readable and scrollable on the cover screen.
  *Done when:* nothing is cut off or overlapping in 9.1's screenshots at both sizes, and on the phone.
- **9.8 Performance on the phone.** Choose the default model by backend and speed; make the slow-detector warning say what to do; a lower camera resolution setting; ease the cadence when frames fall behind.
  *Done when:* a 1-minute round on the phone holds 3 balls with detect ms and fps within a budget set from 9.2.
- **9.9 Audio on a phone.** Check the metronome and hit sounds for latency through the speaker and Bluetooth, and whether the visual pulse is enough when audio lags.
  *Done when:* Beat mode is usable on the phone, or the limit is written in the user guide.
- **9.10 Installing and offline.** Manifest `orientation: landscape`, a maskable icon with safe padding, the model's download size stated before the first download, persistent storage for the history.
  *Done when:* the app installs from Chrome's menu, opens offline and keeps its history.
- **9.11 Phone setup flow.** Start, Stop and Suggest targets reachable by one tap each, a countdown long enough to step back, and spoken or visual cues at start and end.
  *Done when:* a full setup and round is done with the phone propped, touching only the buttons shown.
- **9.12 Docs and review.** A mobile section in `docs/user-guide.md`, phone testing in `docs/development.md`, HTTPS and model size in `DEPLOYMENT.md`; the `code-reviewer` agent on the step's commits.
- **9.13 iOS Safari (after the above).** WebGPU, camera, audio and wake lock in Safari and the home-screen app. Scope to be decided once Android works.

### Later

- **Catch up with the Android app** (user, 2027-01-01): bring the web app up to the features of the native app, which leads now ([android/SPEC.md](../android/SPEC.md) A-D12, N11). Starts with a written list of what it has and the web app does not.
- **Sending in videos from the web app** (*2026-12-26, user; Android first*): pack a clip and its track log into the same zip as the Android app (`android/SPEC.md` A-D11, N10b), with the same terms; the app still sends nothing.
- **Long-term logging and dashboarding of rounds** (*2026-12-09, user*; storage, export and import are done in 8.3): record the model and app version, trends by day, week or ball count, personal bests and goals, CSV export. To settle: which charts earn their place.
- **Dashboard axis switch** (*2026-12-05*, deferred by the user): split the time-series graphs from a shared axis into separate ones, with a smooth transition. To settle: what it splits.
- **Off-screen warning** (*2026-12-09*): a sound when balls seem to go off screen during a round (fewer tracked than `expectedBalls` with a last position near or past the edge, or an apex above the frame). To settle: telling it from a drop or a held ball, the rate limit, an on-screen cue, a setting to turn it off.
- **Count-up timer for untimed rounds** (*2026-12-18, user*): show the elapsed time where a timed round counts down. To settle: whether paused or dropped stretches count, and whether it is saved.
- **Game layer** (D11): levels, timers, leaderboard; designed in a dedicated discussion, building on drills and stats.
- **MediaPipe Pose** (D4): auto pattern box and target placement from head and shoulders.
- **Stand-in-the-same-place aid** (*2026-12-04*): show where the player stands against a saved reference position (pose or face detection, on-device), so the saved box and targets still fit.
- **Practice modes** (*2026-12-04*): alternate L/R and N-hits-in-a-row challenges on the stats reducer. Done when the mode logic is unit-tested and playable live.
- **More trail looks and options** (follow-up to 5.5): per-ball colors, trail length, trails that react to a hit.
- **Trails mode** (*2026-11-30*): a trail behind each ball with a length slider in seconds of history, cut by frame `mediaTime`, in the track's learned color; display only.
- **Trail effect framework** (*2026-12-04*): one small module per effect with a common interface (recent path, color, frame time, view, canvas context; optional options and per-track state), a registry that builds the Trails menu, and a guide in `docs/` covering the coordinate and time rules, previewing and the draw budget. Done when the five built-in looks run on it unchanged, a sixth takes one file plus a registry line, and the guide has an end-to-end example.
- **Free play** (*2026-12-04*): trails without targets or scoring, optionally reacting to music from the microphone (Web Audio `AnalyserNode`, on-device; can reuse 5.10's pulse). Done when it runs without targets and the trails visibly follow the music.
- **Voice commands with Whisper** (*2026-12-04*): "start", "stop", "suggest targets" from a small on-device model (Whisper is MIT); check its size and speed on the baseline PC.
- **Same-color and color-cycling/flashing LED modes.**
- **4 and 5 LED balls** (*moved out of M7, 2026-12-09, user*): record shots M4 and M5, label with one color per ball, retrain, and run the 7.6 acceptance. The tracker and class list already allow them.
- **Phone: back camera and a camera choice** (v1 is the front camera, M9).
- **Replay of the last N seconds** with peak markers.

## 7. Non-goals (for now)

- Kinect or other depth hardware.
- Siteswap recognition / pattern classification.
- Multi-person tracking.
- Side or strongly angled camera views (D10).
- Server-side processing — everything runs locally in the browser; no video leaves the device.

## 8. Tech stack

- **Build:** Vite, TypeScript (strict).
- **UI:** vanilla TS + Canvas 2D for overlay (no framework needed for MVP; revisit if settings UI / game layer grows).
- **ML:** onnxruntime-web (WebGPU → WASM fallback); later @mediapipe/tasks-vision for pose.
- **Tests:** Vitest for pure logic (Kalman, association, peak/hit math) using synthetic trajectories; private fixture-video regression runs that output hit/peak logs.
- **Training (M4):** separate `training/` folder, Python + `ultralytics` package, not shipped in the web bundle (but committed — it's open source).
- **License:** AGPL-3.0 for the whole repo (`LICENSE` at root); fine-tuned `.onnx` weights published in the repo or a linked release. Training footage stays private (D12).

## 9. Acceptance criteria for MVP (M3)

- On a recorded 3-ball cascade clip with lights on, tracker keeps stable IDs through ≥ 95% of flight frames.
- Peak position error ≤ ~1 ball diameter vs hand-labeled ground truth.
- Hit/miss feedback appears within 100 ms of the actual peak.
- Runs ≥ 50 fps on the baseline PC (D6) in Chrome.

## 10. Open questions

All original questions resolved on 2026-11-29 (see D6–D12). Remaining:

1. ~~Exact GPU model of the baseline PC~~ — NVIDIA GeForce RTX 3070 Laptop GPU (recorded in 1.4, 2026-12-01).
2. Score falloff curve (linear by default, §4) — revisit after M3 playtesting.
3. Game layer specifics — discuss before starting it (D11).
