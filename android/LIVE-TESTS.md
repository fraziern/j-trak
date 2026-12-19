# Android live tests

Hand tests for the native app that need a person with the phone: touch handling, juggling in front of the camera, feel of the controls. Clip runs and adb checks cover the rest and are not listed here.

Each step in `android/SPEC.md` that needs a live test adds a section below when the step is built. Do the open sections in one sitting, tick the boxes, and write what you saw under **Result**. Tell Claude when you are done and it will fix what failed.

**Setup:** the phone plugged in or well charged (a warm or low-battery phone slows the detector; check the HUD's thermal line), a debug build installed (`android/app/build/outputs/apk/debug/app-debug.apk`), the Fold open, about 2 m from the phone in front of the front camera, three lit balls.

---

## N5 slice 2: setting up the targets (built, not yet tested)

Commits `54781e5` to `8e9e57b`. The right edge of the screen has an icon rail: pin (Practice), star (Suggest targets), pencil (Edit targets), circular arrow (Reset targets).

1. **Start state.** Open the app. [ ] The pin is purple (Practice starts on). [ ] No target circles are drawn.
2. **Practice marks.** Juggle for 20 to 30 seconds. [ ] A white dot fades in at the top of each throw. [ ] The score stays 0.
3. **Suggest targets.** Tap the star. [ ] A message says how many throws it used. [ ] Two circles appear at your throw peaks, big enough to touch in the middle.
4. **Edit.** Tap the pencil. [ ] It turns purple (same pencil icon). [ ] Drag one circle: it moves and its mirror follows. [ ] Drag from a circle's edge: it resizes. [ ] Drag on the video between or outside the circles: both circles move together.
5. **Pinch.** Still editing, pinch with two fingers (start on a circle, then start on the background). [ ] Both circles grow and shrink smoothly, without jumping or moving. [ ] You can make them big enough to overlap by about half a diameter.
6. **Done.** Tap the pencil again. [ ] It turns back to its normal color. [ ] Touching the screen no longer moves anything.
7. **Scoring.** Tap the pin to turn Practice off and juggle. [ ] A hit flashes the whole circle green with a score popup. [ ] A miss flashes it red. [ ] Both are easy to see from where you stand. [ ] The score line on the HUD counts up.
8. **Reset.** Tap the circular arrow. [ ] The circles go back to the top corners of the pattern area.

Also note: does the rail get in your way (should it be on the left)? Any icon you could not tell apart?

**Result:** (write here)
