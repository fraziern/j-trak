# J-Trak

A browser app that watches you juggle LED balls through a webcam, tracks every ball, and scores your throws against two virtual **targets** at the top of your pattern. Aim each throw's peak at a target, then use the **analysis dashboard** after each round to see how accurate and consistent you were, and what to work on.

Everything runs on your device: no video or frames leave the browser.

## Features

- **Analysis dashboard** after every round: where each throw peaked, how your accuracy, drift and tempo changed, and how you compare with earlier rounds ([details below](#analysis-dashboard)).
- **Custom-tuned ball detector:** a YOLO model fine-tuned specifically on LED juggling balls (red, green and blue), which general-purpose models mostly miss. It identifies each ball's color, runs in your browser, and its weights are included ([training details](training/README.md)).
- **Ball tracking** from a live camera or a video file, combining that detector with a motion tracker. No special hardware beyond LED balls and a webcam.
- **Targets that fit your pattern:** make a few throws and the app suggests two symmetrical targets. Drag to move or resize them.
- **Instant feedback:** each throw is scored at its peak, with a target flash, score and tone on a hit and a marker on a miss.
- **Auto-correcting targets** that shift to where you are actually throwing early in a round.
- **Timed or untimed rounds**.
- **Round history** with simple trends, stored in your browser.
- **Ball trails** in several styles, and a mirrored view.
- **Installable and works offline** once loaded.

## Analysis dashboard

When a round ends, a full-screen dashboard breaks it down:

- **Peak map:** every scored throw's peak plotted on a still of you from the round, colored from pale yellow (early) to deep purple (late), so you can see how tightly your throws group and where they wander. Hover over a dot for its details.
- **Accuracy and score:** overall, and for the left and right targets separately, to show which side needs work.
- **Spread:** how consistent your peaks are around each target.
- **Height and sideways drift:** each side's offset from its target over the whole round, to catch a pattern that creeps up, down or apart.
- **Tempo:** your average beats per minute and its range, graphed over the round. Drops are shaded and left out of the tempo.
- **Metronome:** with the metronome on, how close your throw rate was to its BPM and how even.
- **Progress:** the last third of the round compared with the first, and the round compared with earlier ones of the same length.

The detailed dashboard covers the latest round, so look it over before closing it. Totals for every round are kept in **Round history**, with a points chart and your recent trend.

## Known limitations

These come from our own test clips, all filmed with one make of LED balls, on a phone and a webcam, in a few places (details in [training/README.md](training/README.md)). Treat them as what we have measured so far, not a full list. Indoor use comes first: the default models are the ones that did best indoors.

- **Dull, overcast light outdoors.** The default models were trained on indoor footage. On an overcast outdoor test clip `ball-416` found 80% of the balls and named the right color for 57% of those; `ball-320` found 88% and named 76% right. In flat light the LEDs wash out to white with only a colored rim. For that light, choose **ball-outdoor-416** in the Detector menu (it runs `ball-outdoor-320` on WASM): trained with one overcast outdoor wall added, it found 99% of the balls and named 99% right on a held-out clip from that wall, and `ball-outdoor-320` found 98% and named 98% right. It is slightly worse on a few indoor clips (a close-up one, for instance), so it is not the default; other outdoor scenes are untested, and expect weaker results there.
- **The color search.** It refines each ball's position between detections, but it can mislead the tracker when the balls are washed out (dim or flat light), so it is off by default: on an overcast clip the app found 70% of the throw peaks with it on and 94% off, and on a dim indoor clip 86% against 100%. The **Color search** switch (settings drawer, Advanced, Detection) turns it on.
- **Things that look like a ball.** On the outdoor clip the default `ball-416` boxed a bald head in a third of the sampled frames (`ball-320`: nearly all), and pale hands and a light patch of clothing have fooled earlier models. `ball-outdoor-416` does not on our clips, but boxes the end of a white downspout in every frame that shows it (the tracker did not start a track on it in our live run). Similar objects may fool any of them.
- **Low, quick throws.** The app scores each throw at its peak, and on a clip where the balls looked small and the throws rose only about 300 px (balls about 40 px wide in a 1080p frame), it found about half the peaks (26 of 50) with the default models and 94% with `ball-outdoor-416`, against 100% on three of our indoor clips. When a ball is just thrown the tracker is slow to settle on its speed, so a short flight can end before there is enough of it to fit.
- **Small balls.** The smallest balls we tested (about 35 px wide in 1080p) were found 91% of the time, the lowest of the indoor clips; we have too few clips to say whether the size is the cause.
- **Other balls and cameras.** Other makes of LED ball, other colors, more than three balls and flashing LEDs have not been tested.

## Requirements

- Desktop **Chrome or Edge**. A GPU with WebGPU support is strongly recommended; without it the app falls back to a much slower mode.
- **LED juggling balls** in red, green and blue. The detector was trained on one set of balls in a few indoor rooms (and, for the outdoor model, one outdoor wall), so other balls and setups may track less well.
- A webcam (60 fps is best) or video clips of your juggling.
- To install from source: [Node.js](https://nodejs.org/) 22.18 or newer, and git.

## Installing

```bash
git clone https://github.com/fraziern/j-trak.git
cd j-trak
npm install
npm run build
npm run preview    # serves the app at http://localhost:4173
```

Open <http://localhost:4173> in Chrome or Edge. The ball detection models are included.

To install it as an app, wait for **Ready to work offline**, then use the browser's install option. After that it opens without the server running. To update, pull the latest code, run `npm run build` and `npm run preview` again, open the app, wait about a minute, then close all its windows and reopen it.

To host it for others, see [DEPLOYMENT.md](DEPLOYMENT.md).

## Android app

There is also a native Android app with the same tracking, targets, round modes, dashboard and history, and controls made for touch. It is new: it has been tested on one phone (a Galaxy Z Fold 7), and there is no download yet, so you build it yourself.

It needs a 64-bit ARM phone with Android 8.0 or newer and a front camera, ideally one that records at 60 fps. To build it you need JDK 21 and the Android SDK ([setup](docs/android.md)). With USB debugging on and the phone plugged in:

```bash
cd android
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

The app has no network access: nothing leaves the phone. See the [Android section of the user guide](docs/user-guide.md#android-app).

## Quick start

1. **Pick a source:** move the mouse to the left edge of the window to open the settings drawer, then press the camera button in the Source group and allow access. Or open a video file (or drop one on the page).
2. **Warm up:** juggle for a bit. Between rounds each throw's peak leaves a dot, and nothing is scored.
3. **Set targets:** click **Suggest targets** (it needs at least 4 dots). Drag a circle to move both, drag its edge to resize, or Shift-drag to shift them sideways or up and down together.
4. **Play:** click **Start** (or click the video). After a 5-second countdown, throw so that each ball peaks inside a target. The score is at the top right.
5. **Review:** when the round ends (1 minute by default, set with the **Round** menu), study the [analysis dashboard](#analysis-dashboard), then choose **Again** to try to improve on it.

Press **H** for a performance readout if tracking seems poor, and see [Troubleshooting](docs/user-guide.md#troubleshooting).

## More information

- [User guide](docs/user-guide.md): every feature and setting, and troubleshooting, for the web app and the [Android app](docs/user-guide.md#android-app)
- [Deployment](DEPLOYMENT.md): hosting your own copy
- [Development notes](docs/development.md): project status, setup, testing and dev tools
- [Training](training/README.md): the detector models and how to train your own
- [Specification](SPEC.md): design decisions and plan

## License

[AGPL-3.0](LICENSE). The detector uses Ultralytics YOLO (AGPL-3.0). If you host a modified version, you must offer its source to its users; see [DEPLOYMENT.md](DEPLOYMENT.md#4-agpl-30-obligations).
