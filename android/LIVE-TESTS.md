# Android live tests

Hand tests for the native app that need a person with the phone: touch handling, juggling in front of the camera, feel of the controls. Clip runs and adb checks cover the rest and are not listed here.

Each step in `android/SPEC.md` that needs a live test adds a section below when the step is built. Do the open sections in one sitting, tick the boxes, and write what you saw under **Result**. Tell Claude when you are done and it will fix what failed.

**Setup:** the phone plugged in or well charged (a warm or low-battery phone slows the detector; check the HUD's thermal line), a debug build installed (`android/app/build/outputs/apk/debug/app-debug.apk`), the Fold open, about 2 m from the phone in front of the front camera, three lit balls.

---

## N5 slice 2: setting up the targets (built, not yet tested)

Commits `54781e5` to `8e9e57b`. The right edge of the screen has an icon rail: pin (Practice), star (Suggest targets), pencil (Edit targets), circular arrow (Reset targets).

1. **Start state.** Open the app and tap Skip tutorial. [x] The pin is purple (Practice starts on). [x] No target circles are drawn.
2. **Practice marks.** Juggle for 20 to 30 seconds. [x] A white dot fades in at the top of each throw. [x] The score stays 0.
3. **Suggest targets.** Tap the star. [x] A message says how many throws it used. [x] Two circles appear at your throw peaks, big enough to touch in the middle.
4. **Edit.** Tap the pencil. [x] It turns purple (same pencil icon). [x] Drag one circle: it moves and its mirror follows. [x] Drag from a circle's edge: it resizes. [x] Drag on the video between or outside the circles: both circles move together.
5. **Pinch.** Still editing, pinch with two fingers (start on a circle, then start on the background). [x] Both circles grow and shrink smoothly, without jumping or moving. [ ] Growing them stops, or pushes them apart, when the two circles touch: they never overlap.
6. **Done.** Tap the pencil again. [x] It turns back to its normal color. [x] Touching the screen no longer moves anything.
7. **Scoring.** Tap the pin to turn Practice off and juggle. [x] A hit flashes the whole circle blue with a score popup. [x] A miss flashes it orange, with a cross at the peak. [x] Both are easy to see from where you stand. [x] The points in the side panel (inner screen) count up. [x] Each ball in the air has a short tail in its own color that does not cover it.
8. **Reset.** Tap the circular arrow. [x] The circles go back to the top corners of the pattern area.

Also note: does the rail get in your way (should it be on the left)? Any icon you could not tell apart?

**Result:** passed

---

## N5 slice 3: rounds, sounds and saved setup (built, not yet tested)

The rail (right edge) now also has a play button (Start) and, under it, a chip with the round length (∞ = untimed, otherwise `m:ss`). Tap the chip to step through the lengths. Use a 1-minute round for this test.

1. **No targets, no round.** With a fresh install (or after clearing the app's data) tap Start. [x] A message tells you to use Practice and Suggest targets first. [x] No countdown starts.
2. **Set up.** Practice, juggle, Suggest targets (as in the section above), then tap the pencil to finish editing if it is purple.
3. **Length chip.** Tap the chip. [x] It steps through ∞, 0:30, 1:00, 1:30, 2:00, 3:00 and back. Set it to 1:00.
4. **Countdown.** Tap Start. [x] A big 5, 4, 3, 2, 1 shows with a tick for each number. [x] The rail shows only an X (Stop). [x] Throws during the countdown are not scored.
5. **Round.** [x] Two rising notes, then the clock at the top right counts down from 1:00 and the points and hits go up. [x] Each hit plays a tone (higher for a throw nearer the center). [x] The last 3 seconds beep and two falling notes end it. [x] The targets may move a little early on (auto-correct says "Targets adjusted").
6. **Summary.** [x] After about half a second a "Round over" card shows points, hits of throws, accuracy, best streak and the length. [x] It says "Log saved: rounds/round-<time>.log.json". Tap Done: [x] the rail comes back.
7. **Stop early.** Start another round and tap X after 10 seconds. [x] It ends with the falling notes and shows the summary.
8. **Untimed.** Set the chip to ∞ and Start. [x] The clock counts up (with an up arrow) and keeps going until you tap X.
9. **Saved setup.** Close the app completely (swipe it away) and open it again. [x] The circles are where you left them, the pin is not purple (Practice is off), and the chip shows your length. Tap Start: [x] it counts down without Practice first.
10. **Fold.** Start a 1-minute round, then fold and unfold the phone mid-round. [ ] The camera, the round clock and the score carry on (a brief flicker is fine).

Back at the PC, Claude pulls the newest log with `adb pull /sdcard/Android/data/net.nickfrazier.jtrak/files/rounds/` and scores it with `npm run eval:peaks`; that is the N5 "Done when" number.

**Result:** passed, skipped the fold test to do later.

---

## N6 slice 1: controls, settings sheet, feedback (built, not yet tested)

The rail now ends with a menu (three bars) button. Start is larger than the other buttons.

1. **Immersive.** Open the app. [x] No status or navigation bar. Swipe from the top edge: [x] the bars show briefly and hide again.
2. **Rail.** [x] Start (play) is clearly the biggest button. [x] You can hit each button with a thumb without touching its neighbor. [x] Dragging a circle toward the screen edge does not trigger the Android back gesture.
3. **Tracker details.** [x] By default the top-left numbers (camera, fps, detect ms), the boxes and the rings on the balls are not shown. Open the menu, switch **Tracker details** on: [x] they appear. Switch off: [x] they go. If the phone gets hot and slow: [ ] a warning still shows with details off.
4. **Sheet.** Tap the menu button. [x] A bottom sheet opens with Round length, Balls, Text size, Countdown, Spoken cues, Double tap starts a round, Auto-correct targets, Trails behind the balls, Mirror the picture, Buzz on hit and miss, Tracker details. [x] Every row is easy to hit. [x] − and + step Round length (0:30, 1:00 ...); Balls (3, 4, 5).
5. **Text size.** Step Text size to Huge, close the sheet, start a round. [x] The countdown, clock and score are large enough to read from 2 m without covering the targets.
6. **Mirror.** Switch Mirror off. [x] The picture flips and the circles stay on the same balls' throws (the targets follow the picture).
7. **Haptics.** With Buzz on, play a round. [x] A short buzz on a hit, a double buzz on a miss. Switch it off: [x] no buzz.
8. **Saved.** Change Text size, Mirror and Balls, close the app completely and reopen. [x] All kept.

**Result:** passed

---

## N6 slice 2: foldable layouts (built, not yet tested)

1. **Inner screen.** Open the Fold fully. [ ] The picture is on the left, a panel on the right with the clock or "Practice"/"Ready", points, hits and streak, and the rail buttons beside it. [ ] Touch editing of the circles still lines up with the picture (drag a circle: it follows your finger).
2. **Cover screen.** Close the phone and use the cover display. [ ] The picture fills the screen with the rail on its right edge, no side panel. [ ] The buttons stand in two columns and none is cut off.
3. **Tabletop.** Open the phone halfway and stand it on a table (hinge horizontal). [ ] The picture fills the top half, stats and a row of buttons the bottom half. [ ] The camera is on the half you want (note which one the front camera sits on).
4. **Practice across a fold.** Start Practice and juggle, then fold and unfold twice. [ ] Marks keep appearing, no restart, the circles stay.
5. **Round across a fold.** Start a 1-minute round, change posture once. [ ] The clock, score and round carry on; the summary still shows at the end.
6. **Sheet.** In each posture open the menu. [ ] The sheet is usable and closes.

Note anything that is cut off, too small, or on the wrong half.

**Result:** starting folded, then unfolding, then folding again stops the round and it says the app lost the screen. This is acceptable though. Skip this till later.

---

## N1 to N6 review fixes (built, not yet tested)

1. **Which camera.** Tracker details on. Note the camera number on the HUD's first line (1 or 3) on the cover screen, then on the inner screen. [x] On each screen the picture is from the camera that faces you. Fold or unfold with the app open: [x] still the one that faces you. If not, write down which screen and which number.
2. **Half turn.** Turn the phone from one landscape to the other. [x] The picture is the right way up both times, on both screens.
3. **Landscape on the inner screen.** Hold the open phone in portrait. [ ] The app stays in landscape.
4. **Cover layout.** On the cover screen: [x] no side panel; [x] the rail is clear of the camera hole; [x] points, hits and streak show at the top right during a round.
5. **Leaving in a round.** Start a 1-minute round, go to the home screen after 10 seconds and come back. [x] "Round over" shows with "Ended early: the app left the screen" and the log's name. Do the same during the countdown: [x] no round starts, and a message says the start was canceled.
6. **Camera taken.** Put the app and the Camera app side by side in split screen and tap the Camera app. [x] The app says the camera was taken. Close the Camera app: [x] within about half a minute the picture is back and the message is gone.
7. **Trails off.** Turn off Trails behind the balls. [ ] The tails go. Reopen the app: [ ] still off.

**Result:** with both the cover screen and the inner screen, the tracker details say "camera 1 front"

---

## N6 slice 3: setup wizard and gestures (built, not yet tested)

Tap **Reset app** at the bottom of the settings menu and confirm, so there is no saved setup. [x] It asks first, and the tutorial starts again at step 1.

1. **Wizard.** Open the app. [x] A translucent card at the bottom is tagged TUTORIAL, shows "Step 1 of 5" and "Prop up the phone" (and says it aloud; only step 5 tells you to step back). Tap **Ready**: [x] Practice turns on and the card says "Throw a few times" with "0 of 4 throws", counting up as you juggle. [x] A pulsing ring and the label "Practice mode is on" point at the Practice (pin) button, on the cover and the inner screen. [x] After 4 throws it changes to "Now set the targets"; [x] the ring moves to the star and a label says "Tap Suggest targets". [x] From here on the card has no button of its own. Tap the star. [x] Step 4, "Move or resize the targets", with the ring on the pencil and "Tap Edit targets". Tap the pencil: [x] the label says "Tap again when done", and you can drag a circle to move it and drag its edge or pinch to resize, with the card not in the way. Tap the pencil again. [x] Step 5, "Ready. Press start", with the ring on the Start button and "Tap Start". Tap it: [x] the tutorial goes away and the countdown starts.
2. **Countdown.** [x] It counts 5, 4, 3, 2, 1 aloud with ticks, then a rising two-note sound and "Go". Round over: [x] a falling two-note sound and "Time".
3. **Settings.** In the menu, set Countdown to 3 s: [x] the next countdown is 3 s. Turn Spoken cues off: [x] silence apart from sounds.
4. **Skip.** Bring the tutorial back with Reset app; tap **Skip tutorial**. [x] The card goes away and the rail works as before.
5. **Long press.** With targets set, hold one finger still on the picture for about a second. [x] The targets go back to the default place and a message says so. [x] Dragging a circle does not reset it. [x] Holding during a round does nothing.
6. **Double tap.** In the menu turn on Double tap starts a round. Double tap the picture. [x] The countdown starts. With the switch off: [x] a double tap does nothing, and a single tap never starts a round.
7. **Saved.** Close and reopen. [x] With saved targets the tutorial does not stay up (it may flash for a moment; note how it looks).

**Result:** passed

---

## N6 slice 4: audit (built, not yet tested)

1. **Hit and miss colors.** Play a round. [ x] A hit flashes the target blue with a score; a miss flashes it orange with a cross at the peak. [x ] You can tell them apart at 2 m.
2. **Touch targets.** Settings Developer options, "Show layout bounds" or, better, tap each control with a thumb. [ x] Nothing is hard to hit: rail, wizard buttons, sheet rows (tap anywhere on a switch row's line), Done on the summary.
3. **TalkBack.** Turn it on (Settings, Accessibility). [ x] Each rail button reads its name (Start, Practice, Suggest targets, Edit targets, Reset targets, Settings), toggles say on or off. [ x] A switch row reads as "Mirror the picture, switch, on". [ x] Steppers read "Balls: less" and "Balls: more". [x ] A new status message is announced. Note anything unlabeled or in a strange order. Turn TalkBack off again.
4. **Fold in practice.** Practice on and juggling; fold and unfold three times, also into tabletop. [ ] Marks keep coming, nothing restarts or crashes.
5. **Fold in a round.** Start a 1-minute round and fold or unfold once mid-round. [ ] The round finishes, the summary shows and the log is saved. Repeat in tabletop.
6. **Full run, no keyboard.** Propped on a table on the inner screen, then on the cover screen and in tabletop: [ ] wizard, setup and a whole round using only the on-screen controls.

**Result:** skip fold tests for now

---

## No Practice mode (built, not yet tested)

The pin (Practice) button is gone. This replaces every Practice step in the sections above, and in "N6 slice 3" step 1 the ring on the pin button and its label.

1. **Tutorial.** Tap Reset app in the settings menu, confirm, then tap **Ready**. [x ] The card says "Throw a few times" and counts your throws, with no ring on any button. [x ] After 4 throws the ring moves to the star.
2. **Rail.** [ x] On the cover screen the buttons stand in one column and none is cut off.
3. **Between rounds.** Set the targets with the star, skip or finish the tutorial, and juggle without pressing Start. [x ] Every throw leaves a white dot that fades. [x] Hits flash blue with a tone and a buzz, misses flash orange with a cross. [x] No number floats up from a hit. [x] No points, hits or streak show, on the cover or the inner screen.
4. **Suggest again.** Move a step to one side, wait until the old dots are gone (30 s), throw 4 or more and tap the star. [x] The circles move to where you throw now.
5. **Round.** Tap Start. [x] The dots go when the countdown ends. [x] In the round the score shows, and a hit floats its number up.
6. **After the round.** Tap Done and juggle on. [x] The dots and flashes are back, and the score is hidden.
7. **Feel.** Are the tones and buzzes welcome while you warm up, or too much? Do lamps or other lit things leave stray dots?

**Result:** passed

---

## N6 last part: camera permission, Back, split screen (passed)

Cover screen only. Step 1 needs the app without its camera permission: in Android's Settings, Apps, J-Trak, Permissions, Camera, choose "Ask every time" or "Don't allow", then open J-Trak.

1. **Permission.** [ ] A card says why the camera is needed before Android asks. Refuse: [ ] the card offers to ask again, or to open settings. **Round history** on the card: [ ] opens, and Back returns to the card. Allow the camera: [ ] the picture appears.
2. **Back in a round.** Start a round and go Back after 10 seconds (swipe in from the side edge; the first swipe may only bring up the system bars). [ ] The round ends with its summary. [ ] Back again closes the summary. Note how many swipes it took, and whether that is all right.
3. **Back in the countdown.** Press Start, then Back. [ ] The countdown stops and no round starts.
4. **Back elsewhere.** [ ] It closes the settings sheet, a past round's dashboard (to the history) and the history (to the picture). [ ] Between rounds it leaves the app.
5. **Split screen.** Put J-Trak beside a music or clock app. [ ] No button is under the system bars or cut off. Play a short round: [ ] it scores, and the summary and its tabs are readable.
6. **Split screen with the Camera app.** Tap the Camera app and wait 20 seconds. [ ] It keeps the camera, and J-Trak says to touch it. Tap J-Trak: [ ] the picture comes back within a few seconds.

**Result:** passed (reported 2027-01-01, user: all of these areas are passing; not reported step by step)

---

## Web app: no Practice mode (built, not yet tested)

On the PC, not the phone: laptop plugged in, non-Silent power plan, `npm run dev`, then http://localhost:5173 with the camera as the source.

1. **Drawer.** Move the mouse to the left edge. [ ] There is no Practice button, only Suggest targets with Start below it. [ ] The **P** key does nothing.
2. **First run.** In a private window (no saved setup) pick the camera. [ ] The drawer says "Throw a few, then Suggest targets".
3. **Between rounds.** Juggle. [ ] Every throw leaves a dot that fades. Click **Suggest targets** and juggle on. [ ] Hits flash with a tone, and no number floats up. [ ] No score shows.
4. **Moving targets.** Drag a circle. [ ] Both move, and nothing else changes.
5. **Round.** Click **Start**. [ ] The dots go when the countdown ends; the score and the floating numbers are back. [ ] Suggest targets is grayed out.
6. **After the round.** Close the dashboard and juggle on. [ ] Dots and flashes, no score.
7. **Stray dots.** The tracking zone is off between rounds. [ ] Lamps and other lit things leave no, or few, stray dots or flashes. Note what caused any. [ ] In a round there are none.

**Result:** (write here)

---

## N7 slice 2: saved rounds, Export and Import (passed)

On the Fold. Needs a file manager that can show the Downloads folder (the system "Files" app is enough). This checks what Export and Import say, and the files; the history screen itself is slice 5, below.

1. **Save.** Play a 30 s round and tap Done. Play a second one but tap **Stop** at once, before any throw counts (a round with no scored throw is not kept).
2. **Export.** Tap **History** on the main screen, then **Export history** (at the bottom), save to Downloads. [ ] The picker opens, the screen says "Exported 1 round". Open the file size in Files. [ ] It is a few hundred KB (the still is in it).
3. **Import the same file.** In the history, tap **Import history** and pick that file. [ ] It says "Nothing new: all 1 rounds are already here".
4. **Import from the PC.** On the PC play a round on the web app, open Round history, **Export**, copy the file to the phone (cable, or any file share). Tap **Import history** and pick it. [ ] The screen says how many rounds it added. Export again. [ ] The new file holds the phone's rounds and the PC's.
5. **Back to the web.** Copy the phone's export to the PC. In the web app, Round history, **Import…**. [ ] The phone's round is added; its totals match. Open it. (The dashboard opens, the throws are there. Known: the phone's coordinates and the picture are the phone's.)
6. **A wrong file.** Import a photo or a text file. [ ] "No rounds found in that file", and nothing breaks.
7. **Reset app** in the settings menu. [ ] Export history still exports the earlier rounds: the history is not part of the setup.

**Result:** passed (reported 2027-01-01, user: all of these areas are passing; not reported step by step)

---

## N7 slice 3: the round dashboard (passed)

On the Fold, cover screen first, then the inner screen. Play three rounds of 30 s or longer so the comparison has something to compare with.

1. **After a round.** [ ] The dashboard replaces the old summary a moment after the round ends. The header says in large text the pattern, or the ball count, then the points and hits, and has **Picture**, **Numbers** and **Done**.
2. **Peaks.** [ ] The picture is the frame from the start of the round, dimmed, cropped to your throws and the two circles. [ ] Both circles are fully in sight without scrolling, also in **Trails**. Dots go from pale yellow (early) to deep purple (late). [ ] The circles and the guide line between them are where you set them. [ ] **The sides are right:** the dot cluster over the circle you threw to is where you threw (the picture is mirrored like the live one). Tap a dot: [ ] it says the time, left or right, hit or miss and the offset ("0.4 high, 0.2 left").
3. **Trails.** Tap **Trails**. [ ] Every counted throw is a path: cyan for left to right on screen, orange for right to left. They match how you threw. Tap a path: [ ] it says its time and direction.
4. **Swipe.** Swipe left on the picture, or tap **Numbers**. [ ] Blocks: Accuracy and score, Tempo, Consistency, Change over time. Scroll down to see all. [ ] The score, hits, accuracy and drops agree with what the screen showed during the round.
5. **Earlier rounds.** After the second and third round: [ ] "Change over time" compares with the earlier rounds of the same length ("Against the average of 2 earlier rounds").
6. **Done.** Tap **Done**. [ ] The live screen is back, with no score showing.
7. **Interrupted.** Start a round and switch to another app, then come back. [ ] The dashboard (or the old summary, if you threw nothing) says "Ended early".
8. **Inner screen and text size.** Unfold, and set the text size to Huge in the settings. [ ] Nothing is cut off; every button is easy to hit.
9. **Against the web.** Export the history, import it on the PC (web, Round history, Import…), open the round there. [ ] The web dashboard's numbers equal the phone's. (The picture differs: the web draws the phone's coordinates.)

**Result:** passed (reported 2027-01-01, user: all of these areas are passing; not reported step by step)

---

## N7 slice 4: the time-series charts (passed)

On the Fold, after a round of 60 s with a few deliberate drops (let a ball fall, wait 3 s, go on). Open the dashboard's **Charts** tab (swipe left twice, or tap it).

1. **Direction.** [ ] Two charts, Height and Sideways, each with a purple line for the left circle and a gold one for the right, and a Tempo chart (green) under them with the time axis. [ ] Your drops are shaded red-brown. [ ] The lines break at a drop instead of running across it. [ ] Height: your throws going high of the target are above 0.
2. **Side.** Tap **Side**. [ ] A chart for each circle, with height (blue) and sideways (orange) lines.
3. **Pinch.** Put two fingers on one chart and spread them. [ ] All charts zoom together, the time axis follows (finer ticks), and nothing flickers. Pinch back. [ ] It stops at the whole round.
4. **Move.** While zoomed, drag one finger along a chart. [ ] All charts move together and stop at the ends of the round. Unzoomed, drag a finger along a chart. [ ] The page turns (to the picture), the charts do not move.
5. **Reset.** Double tap a chart. [ ] The whole round is back. Zoom with **Zoom +** twice, then **Zoom −** and **Reset**. [ ] Each does what it says; **Zoom −** and **Reset** are grayed out when the whole round shows.
6. **Tap a mark.** Tap a dot. [ ] The line under the charts says its time, hit or miss and its offset ("0.4 low, 0.3 right"), or the BPM on the tempo chart. [ ] A throw far off the target is a hollow mark at the edge of the chart.
7. **Mirror.** [ ] "right" in the sideways chart means to the right of the circle on the screen, as you saw it in the live picture.
8. **Text size and inner screen.** Huge text on the inner screen. [ ] Labels do not overlap; the buttons are easy to hit.

**Result:** passed (reported 2027-01-01, user: all of these areas are passing; not reported step by step)

---

## N7 slice 5: the history screen (passed)

On the Fold. Needs at least 5 rounds of different lengths (some 30 s, some 60 s), and ideally a history exported from the web app on the PC (copy the file over, import it as in slice 2). Open it with **History** on the main screen.

1. **Totals.** [ ] The tiles say rounds, best points, average points, accuracy, last 5 rounds (with the trend) and longest run. [ ] The round count is the rounds you played on the phone. If you imported web rounds, a **Played in** switch shows **This app** and **The web app**: [ ] tapping each changes every number, and the two are never added together.
2. **Filters.** Tap a length (**0:30**), a ball count, a pattern. [ ] Tiles, line charts and rounds all follow; the practice calendar does not change. A ball count with no round is grayed out. Tap **All** to clear.
3. **Charts.** [ ] There are three: Spread of peaks, Accuracy and the Practice calendar. [ ] The first two have a faint dot per round, oldest at the left, and from the third round a bold line for the average of the last 5; the latest average and the range are under it. Tap a point: [ ] that round is marked in every line chart, and the chart says its date, value and average. Tap it again: [ ] the mark goes.
   - **Practice calendar.** [ ] It is three rows of squares, about 40 to 50 days, and today is the outlined square at the bottom right; the days you played are blue, lighter for more minutes. Tap a day: [ ] the line under the title says the date, minutes and rounds, and they are right; tap it again for the summary. [ ] The right day is easy to hit with a finger.
   - **Choosing charts.** Tap **Settings** at the top, turn **Tempo** on and **Accuracy** off, swipe the sheet away. [ ] Tempo is there and Accuracy is gone. Close the app fully and open it again. [ ] The choice is kept.
4. **Rounds.** [ ] The newest rounds are listed first, with date, length, balls, pattern, points, hits and the other numbers. [ ] With more than 30 rounds, **Show all** and **Show the newest 30 only** work.
5. **Cards and Open.** [x] Each round card has a small plot of its peaks around the two targets, orange on the left and cyan on the right, then points, % hit and throws, then length, balls, pattern and stops/drops, then date and tempo (BPM). [x] The plot looks like the Picture on that round's dashboard (same sides, as tight or as loose). [x] Scrolling the list stays smooth while the plots appear. Tap an older card: [x] its dashboard opens with the round's date at the top (Picture, Numbers, Charts all work) and **Done** returns to the history. A round imported without a dashboard says "No plot" and does not open.
   - **Best.** [ ] **★ Best** is on the round with the most points of its length, balls and pattern, once there are two such rounds; never on an untimed round.
   - **Peak thumbnails off.** Tap **Settings** at the top, turn **Peak thumbnails** off, swipe the sheet away. [x] The plots are gone and the text takes their place. Close the app fully and open it again. [x] They are still off. Turn them on again.
6. **Edit.** Tap **⋮** on a round, then **Edit**, tap another ball count, change the pattern (type 531). [ ] The count follows a siteswap you type once; a count you tap afterwards stays. **Save**. [ ] The card and the filters show the new values. **Cancel** leaves it as it was.
7. **Delete.** [ ] **⋮**, then **Delete** asks first; **Keep it** does nothing; **Delete** removes the round and the totals update.
8. **Delete all rounds.** Export first. [ ] **Delete all rounds** asks, then the screen says "No rounds yet". Import the file you exported. [ ] Everything is back.
9. **Storage.** [ ] The line at the bottom gives the rounds and MB.
10. **Inner screen, Huge text.** [ ] Nothing is cut off; every button is easy to hit.

**Result:** 2026-12-23, on the Fold: the peak thumbnail cards and the switch passed; scrolling was smooth. The rest passed too (reported 2027-01-01 by the user, not step by step).

---

## N8 slice 1: modes and pattern (passed)

On the Fold, in the settings menu (the menu button on the rail).

1. **Mode row.** [ ] **Mode** shows **Basic** and **Sniper**; Basic is picked at first. Both are grayed out during a round.
2. **Sniper needs a time.** Set **Round length** to untimed, then tap **Sniper**. [ ] The picture says "Sniper needs a timed round: pick a Round length".
3. **Sniper round.** Pick Sniper and 60 s, set targets, and play a round. [ ] When the clock reaches 20 s the two circles shrink slowly to half their radius at 0:00. [ ] A throw that lands in the old circle but outside the shrunk one is a miss. [ ] The summary shows the circles at full size again.
4. **Basic round.** Pick Basic. [ ] The circles never shrink.
5. **Saved.** Close the app and open it again. [ ] Mode and pattern are as you left them.
6. **Pattern.** Type **531** in **Pattern** and press Done. [ ] Balls goes to 3 ("Balls set to 3" on the picture). Type **5**. [ ] Balls goes to 5. Type **7**. [ ] Balls stays and the picture says it goes from 3 to 5. Type **cascade**. [ ] Balls stays.
7. **Balls clears a siteswap.** With the pattern **531**, change Balls to 4. [ ] The pattern clears. With the pattern **my box**, change Balls. [ ] The name stays.
8. **History.** Play a round with a pattern. Open **Round history**. [ ] The round's card shows the pattern and balls.

**Result:** passed (reported 2027-01-01, user: all of these areas are passing; not reported step by step)

---

## N8 slice 3: Arcade popups and sounds (passed)

On the Fold, speaker. Menu button first: **Arcade popups and sounds** is on, **Sound on a miss** off.

1. **Tosses.** Run a 1-minute round with a steady 3-ball cascade. [ ] At the 10th throw a blue "10 TOSSES!" pops up at the bottom, rises and fades in about 2 seconds, with its sound, and again at 25 and 50.
2. **Streaks.** Hit 50 in a row if you can (or turn the targets up large). [ ] A pink "50 IN A ROW! +100" and its sound; the points go up by 100.
3. **Groove.** Play a Beat round on tempo. [ ] A green "IN THE GROOVE! +100" after 10 throws on tempo.
4. **Readable.** [ ] The text is big enough to read from 2 m and does not hide the circles for long; two popups at once come one after the other, not on top of each other.
5. **Off.** Turn **Arcade popups and sounds** off and play. [ ] No popups and no pack sounds, but the score still gets the bonus.
6. **Misses.** Turn **Sound on a miss** on. [ ] A thud on each missed throw (also between rounds), none on hits; off again, none.
7. **Loudness.** [ ] The pack sounds are not much louder or quieter than the hit tones and ticks. Write down if they are.

**Result:** passed (reported 2027-01-01, user: all of these areas are passing; not reported step by step)

## N8 slice 2: Beat mode (passed)

On the Fold, speaker first; then a Bluetooth earbud or speaker. Menu button, then **Mode**.

1. **Beat settings.** Tap **Beat**. [ ] **Tempo** (BPM), **Match my throws** and the Pulse, Ripple and Tail switches appear. Tap the tempo **+** and **-** buttons. [ ] The tempo moves by 5 BPM (40 to 420).
2. **Match my throws.** Throw one ball (or three) for about 10 seconds between rounds, then tap **Match my throws**. [ ] The picture says "Tempo set to N BPM from your throws" and N is about your throw rate (for a 3-ball cascade 150 to 250). With almost no throws it says to throw a few more.
3. **A round.** Pick 60 s, set the tempo to your rate, and play. [ ] No ticks during the countdown; they start with "Go", even, with no stutter. [ ] The target circles light up and swell a little with each tick, once per tick from the first one on. [ ] Hits make no tone (the ticks are the sound); misses still do their thing.
4. **On tempo.** Throw steadily at the tempo. [ ] After a few throws the ticks get a soft tail (a little echo), and a hit shows a light-blue ring growing out of the circle. Slow down or drop. [ ] The tail stops within about 3 seconds.
5. **Switches.** Turn off **Pulse**, **Ripple**, **Tail**, one at a time. [ ] Each effect is gone and the others stay.
6. **Fast tempo.** Tempo 240. [ ] The ticks stay even.
7. **Stop and end.** Stop a round early, let one run out, and press Home mid-round. [ ] The ticks stop every time, within a moment.
8. **Dashboard and history.** [ ] The round's dashboard and history card show the tempo (BPM) and the on-tempo counts. Then play a **Basic** round. [ ] Its dashboard has no Metronome block.
9. **Music.** Play music in another app, then run a Beat round. [ ] The music keeps playing (it is not paused); the ticks sound over it.
10. **Bluetooth (measure).** Connect Bluetooth audio, run a round at 120 BPM and watch the target circles pulse against the sound. [ ] The first tick has one pulse, not two. [ ] Write down whether the light comes **before**, with or **after** the tick, and by about how many tenths of a second. (The pulse uses the system's own timing; if Bluetooth delay is not in it, this is the limit to write down in SPEC.)

**Result:** passed (reported 2027-01-01, user: all of these areas are passing; not reported step by step)

## N8 slice 4: trail looks (built, not yet tested)

1. **Looks.** In the settings sheet, under Trails behind the balls, try each look between rounds while juggling. [ ] There is no Comet or Psychedelic (the web has them). [ x] Ball color: a tail in the ball's color. [x] Beads: dots in the ball's color, smaller away from the ball. [x] Neon: a thin bright line in a faint halo. [x] Off: none.
2. **The ball stays visible.** [x] They all end just behind the ball.
3. **Saved.** Pick Neon, close the app and open it again. [ x] Still Neon.
4. **Beat.** In a Beat round, [ ] the trails stay the same with each tick; only the circles pulse.
5. **Beside the web app.** Open the web app with the same looks (its Trails menu). [ ] They look alike. Note any that do not.
6. **Frame time.** [x] Measured 2026-12-23 in a release build: within the 16 ms budget (numbers in SPEC.md, N8).

**Result:** some trails were problematic or not useful so got rid of them.

---

## N9: release build and screen work (branch `feature/android-n9-performance`, tested 2026-12-23)

Build and install the shrunk release build over your app (setup and history stay). From `android/`, in PowerShell:

```powershell
./gradlew :app:assembleRelease -PjtrakLocalRelease
adb -s RFCY715QAPR install -r app/build/outputs/apk/release/app-release.apk
adb -s RFCY715QAPR shell cmd package compile -m speed -f net.nickfrazier.jtrak
```

1. **It runs.** Open the app. [x ] Your setup and history are still there. [ x] The picture shows, and balls get boxes or trails (the detector works in the shrunk build). [ x] No line starting with `error:`.
2. **The controls keep up.** Play a one-minute round with sound on. [ x] Points, hits, tempo and the clock change as they did before. [ x] Hits flash and sound at once. [x ] Stop shows the summary.
3. **Settings while the camera runs.** Open the menu, change a trail look, and move a target. [ x] Each shows at once.
4. **Leave and return.** Go Home during a round, wait 10 s, come back. [x ] The picture returns.
5. **Speed.** Let the phone cool for 5 minutes, then start a round, run `adb -s RFCY715QAPR shell dumpsys gfxinfo net.nickfrazier.jtrak reset`, and after 30 s of juggling run `adb -s RFCY715QAPR shell dumpsys gfxinfo net.nickfrazier.jtrak` and `adb -s RFCY715QAPR logcat -d -s jtrak`. Before: 1.06% janky, p90 8 ms, p95 9 ms, preview 37 to 38 per second, conversion 11 to 16 ms, detections 20 falling to 14 per second.

**Result:** (2026-12-23, on the Fold) Steps 1 to 4 passed. Step 5, 63 s with a round and three balls, phone at "moderate": 2,741 frames, 0.47% janky, p90 7 ms, p95 9 ms, p99 13 ms; camera 60 fps; preview 44 to 50 per second, conversion 7 to 10 ms; detections 12 to 16 per second. The phone went from "none" to "moderate" in 45 s, before the round began.

## N9: slower detection between rounds (branch `feature/android-n9-heat`)

Install the build as in the N9 section above. Settings: Tracker details on, targets set. Let the phone cool for 5 minutes first.

1. **It rests.** Open the app and put the balls down or hold them still. [x] After a few seconds the `detect` line says about 5/s and "(resting)".
2. **It wakes.** Juggle without starting a round. [x] "(resting)" goes away. [x] Throws leave dots and make their sounds as before; at most the first one or two are missing. [x] About 5 s after you stop, it rests again.
3. **Match my throws.** Juggle about 10 throws, then use Match my throws in the settings. [x] It sets a sensible tempo.
4. **Setting targets.** Turn Edit targets on. [x] It does not rest. Turn it off. [x] It rests again.
5. **A round.** Play a one-minute round. [x] It never rests during the countdown or the round. [x] The first throws count. [x] With the summary up, it rests.
6. **Heat.** Let the phone cool again, then leave the app open for 2 minutes with no balls moving. Heat after 45 s: [ ] and after 2 minutes: [ ] (the `thermal` value; before, "moderate" after 45 s).

**Result:** (2026-12-23, on the Fold) Step 6, on battery, no balls in view, from the app's log: "none" from the start until 145 s, "light" at 150 s; it rested at 4 to 6 detections per second the whole time (step 1). Steps 2 to 5 passed (2026-12-24).

## N9: preview cap and heat comparison (branch `feature/android-n9-heat`)

Install the build as in the N9 section above. Tracker details on, targets set. In the settings, hold the title **Advanced** for a second: Preview, Detections and Detector threads appear below it.

1. **The picture.** Juggle with Preview at 30/s, then at "No cap". [x] 30/s looks smooth enough, trails and hit flashes too.
2. **Threads.** Set Detector threads to 2. [x] The picture stops for a moment and comes back. [x] Close the app and open it again: the setting is still 2. Set it back to 4.
3. **Heat, preview.** On battery, `thermal` at "none", no balls moving: open the app for 3 minutes with Preview at "No cap". Cool down for the same time, then again with 30/s. Plug the phone in after each run, so the log can be read.
4. **Heat, rounds.** No juggling needed: a round runs the detector at full speed with no balls in view. Round length off, Record the camera in rounds off, Preview at 30/s. After 15 minutes of cooling, unplugged with the screen off, start a round, leave it for 8 minutes, press Stop and plug the phone in. Once with Detections at "No cap", once at 15/s.

**Result:** (2026-12-24, on the Fold) Step 3: no difference between "No cap" and 30/s at rest (about 1,020 and 1,010 mA, 38.3 °C skin temperature after 8 minutes in both, always "none"). Step 4: the 15/s cap saves little: about 4% less power over the first 5 minutes, and the same warming (+5.8 °C without the cap, +5.7 °C with it); details in SPEC N9. Detection in rounds stays uncapped _(user, 2026-12-24)_. Step 1: 30/s looks smooth enough. Step 2 passed.

## N9: slow icon and beep delay (branch `feature/android-n9-heat`)

1. **Icon.** Play rounds until the phone is hot, or with Detector threads at 1 (hold the title **Advanced**). When detection is slow in a round, [ ] a yellow gauge shows at the top left, and [ ] you can tell what it is from where you juggle. [ ] No yellow text about a slow detector during the round.
2. **Between rounds.** [ ] The warning is text again.
3. **Beep delay.** **Advanced** shows the value you had saved; after **Reset app**, or on a new install, [ ] 150 ms.

**Result:** (2026-12-24, on the Fold) Step 1 passed: the gauge can be recognized from where the user juggles. Steps 2 and 3 were not reported.

## N9: interruptions (branch `feature/android-n9-heat`)

Install the build as in the N9 sections above. Targets set, Round length off. A second phone is needed for steps 1 to 3.

1. **A declined call.** Start a round, let the other phone call this one, and decline it in the pop-up. [x] The round goes on.
2. **An answered call.** The same, but answer in the pop-up. [x] Within a second the round is over and its summary says "Ended early: a call started".
3. **After the call.** Hang up and press Done. [x] The picture is there and a new round starts.
4. **Screen off.** Start a round and press the power button, then unlock the phone. [x] The summary says "Ended early: the app left the screen", and the picture is back within a few seconds.
5. **Camera switch.** Start a round, pull down the quick settings and turn off "Camera access" (add the tile if it is missing). Write down what J-Trak shows. Turn it on again: [x] the picture comes back without closing the app.

**Result:** (2026-12-24, on the Fold) All five steps passed. What J-Trak showed while Camera access was off (step 5) was not written down.

## Trail colors (branch `fix/android-trail-colors`, tested 2026-12-23)

Same room, balls and shirt as the rounds of 2026-12-23 16:52 to 16:58 (red, blue and purple). Install the build as in the N9 section above. Settings: a trail look that uses the ball's color.

1. **Each ball keeps its color.** Play a one-minute round. [ ] The purple ball's trail is purple, not red or orange. [ ] The blue ball's is blue. [ ] The red ball's is red.
2. **No flicker.** [ ] A trail does not change color during a throw. (A rare short change, when the detector misnames a ball, can still happen.)
3. **White balls.** Play a short round with the white ones. [ ] Their trails are white.

**Result:** (2026-12-23, on the Fold) The user: "trail colors look right now".

## Settings tray closing early (branch `fix/android-tray-early-close`, tested 2026-12-24)

1. **Quick flicks.** Open the settings, scroll to the bottom, and flick back up fast, several times, a few more than needed. [ ] The tray stays open.
2. **The edges.** Scroll down a bit and swipe down with your thumb at the very left or right edge of the tray. [ ] The list scrolls and the tray stays.
3. **Small scrolls.** Open the settings (they now open all the way at once), flick up a little and straight back down. [ ] The tray stays open.
4. **Closing it.** At the top of the list, wait a second and swipe down. [ ] It closes. [ ] Tapping outside and Back still close it.
5. **Right after a glide.** Flick the list and, the moment it stops, swipe down, at the bottom and part way. [ ] The list scrolls and the tray stays.
6. **History.** Open the history, tap **Settings**, and repeat 1 to 5. [ ] The same.

**Result:** (2026-12-24, on the Fold) Still closed early. A recording showed why: step 5, which is new, and the fix for it are in the SPEC under "Settings tray". With that fix, 33 swipes replayed on the Fold partway down and at the bottom of the live settings all scrolled the list, and the tray closed only from the top. The user, after trying it: "the tray works now".

## Settings tray (branch `fix/android-settings-tray`, tested 2026-12-23)

1. **Scrolling back up.** Open the settings and scroll to the bottom. Pull the list back to its top, slowly and then with quick flicks. [ ] The swipe that reaches the top does not move the tray.
2. **Closing it.** With the list at its top, lift your finger and swipe down in the middle of the tray. [ ] It closes (it may stop half open first). [ ] Android's own panel stays out of it. [ ] Tapping outside and Back each still close it.
3. **History.** Open the history, tap **Settings**, and repeat 1 and 2. [ ] The same.

**Result:** (2026-12-23, on the Fold) The user: "the tray closes right now".

## Beep delay (branch `exp/android-tracker-rise`, tested)

Menu button, scroll to **Advanced**.

1. **Slider.** [ ] **Advanced** has **Tracker details** and **Beep delay**, reading "Off". Drag the slider: [ ] it moves in 10 ms steps up to 250 ms and the value follows.
2. **Steady tones.** Set about 150 ms and juggle between rounds, then in a round. [ ] The hit tones come a little after the top of each throw, at about the same time each throw, without the odd extra-late one. The hit flash still comes at once.
3. **Buzz and miss.** With **Buzz on hit and miss** and **Sound on a miss** on: [ ] the buzz and the miss sound come with the delayed tone, not before.
4. **Off.** Set it back to Off. [ ] Tones come as soon as each peak is found, as before.
5. **Saved.** Set 120 ms, close the app completely and reopen. [ ] It still reads 120 ms.

**Result:** passed

## Record the camera in rounds (branch `exp/android-tracker-rise`, tested)

Menu button, scroll to **Advanced**. Tracker details on.

1. **Switch.** [ ] **Record the camera in rounds** is off. Turn it on: [ ] the picture blinks as the camera restarts, the size note appears under it, and the HUD's camera line ends in "records rounds" (or "cannot record": report that). [ ] During a round the switch is grayed out.
2. **Cost.** Note the HUD's capture fps and detections per second between rounds, then during a 1-minute round. [ ] About the same as with the switch off (about 55-60 fps and 13-15 detections a second in room 1).
3. **Files.** After the round: `adb shell ls -l /sdcard/Android/data/net.nickfrazier.jtrak/files/rounds/`. [ ] A new `round-<start>.mp4` (about 120 MB for a minute), `round-<start>.video.json` and the round's `.log.json`.
4. **Video.** Pull the folder and play the MP4 on the computer. [ ] Upright, not mirrored, smooth, the whole round from the first counted frame to the end, sharp enough to see the balls.
5. **Background.** Start a round, then press Home mid-round. [ ] On return the files for that round are there and the MP4 plays (it ended cleanly).
6. **Off.** Turn it off. [ ] The camera restarts, the HUD line no longer says "records rounds", and the next round makes no MP4.

**Result:** passed

## Shutter (branch `exp/android-tracker-rise`, built, not yet tested)

Menu button, scroll to **Advanced**. Tracker details on.

1. **Auto.** [x] **Shutter** reads Auto; the panel's last line reads "exposure 1/.. s ISO .. auto". Note the numbers in room 1.
2. **1/100.** Step it to 1/100 and wait a second. [ x] The panel reads "exposure 1/100 s ISO .. fixed" with a higher ISO (about the auto ISO times the auto exposure over 1/100 s), and the picture is about as bright, a bit grainier. If it adds "this camera has no manual shutter", report that.
3. **Sharper.** Juggle. [ ] The balls blur less than at Auto. Try 1/250 too: [ ] sharper still; note whether the picture gets darker (ISO at its top).
4. **Round.** Play a round at 1/100 with **Record the camera in rounds** on. [ ] Capture fps stays near 60. The round log's `meta.camera` says 1/100.
5. **Saved and back.** Close the app and reopen. [ ] It still reads 1/100 and the panel says fixed within about a second. Set Auto: [ ] the panel says auto again.

**Result:** passed. Room 1 shutter 1/120s, iso 3926 auto.

## Recording: no leftover frame from the last round (branch `exp/android-tracker-rise`, tested 2026-12-22)

A round's video used to begin with one frame of the round before it (see the 2026-12-22 note in `android/SPEC.md`). Menu button, **Advanced**: **Record the camera in rounds** on. Before you start, `adb logcat -c` (or skip it and tell Claude the time of the rounds); do not restart the phone until the log is read.

1. **Two rounds.** Play a short round (juggling not needed), and start a second one soon after the first ends, pointed at something else if you can (turn the phone or step aside), so a leftover frame would show. [ ] Both rounds save as usual.
2. **First frames.** Pull `/sdcard/Android/data/net.nickfrazier.jtrak/files/rounds/` and open each MP4 in `http://localhost:5173/labeler.html` (or any player that steps frames). [ ] The first frame of the second video shows its own round, not the end of the first, and the next frame follows about 1/60 s later (no jump to tens of seconds).
3. **Sidecar.** [ ] Each `round-<start>.video.json` has an `fps` near 60 (a leftover frame made it far lower: 26 or 41).
4. **Log.** `adb logcat -d | grep "recorder: dropped"`. [ ] At most one pair of lines per round: how many ms before the start the leftover frame was (seconds, after a short gap between rounds), then how many frames were dropped before the first key frame (a few); none is fine too.

Claude can check 2-4 from the pulled files: tell it when the two rounds are saved.

**Result:** (2026-12-22, checked by Claude from the pulled files) Three rounds back to back outdoors, 8 and 10 s apart: each video's first frame is its own scene, every gap is 1/60 s (at most 2/60), and the sidecars' `fps` are 59.6-59.9. Step 4 not checked: the phone's log was cleared before it was read, so whether a leftover came and was dropped is unknown (before the fix, 2 of 9 rounds had one: watch new recordings). Recorded with the first version of the fix (no cap on the samples checked), which drops the same frames whenever there is a leftover.

## Camera-style controls (branch `feature/android-camera-controls`, built, not yet tested)

1. **Cover screen.** [ ] Settings, balls and round length are left of the picture; the modes, Edit targets, Start and Suggest right of it. [ ] Nothing covers the picture, and no label is cut off.
2. **Tap each.** [ ] Balls steps 3, 4, 5, 3, and its icon shows that many balls. [ ] The round length steps through its choices. [ ] The chosen mode turns white. [ ] Edit targets turns white and reads Done until tapped again.
3. **Settings.** Open them and scroll down and up fast, several times. [ ] They never close by themselves. [ ] The cross, Back and a tap beside the panel each close them. [ ] The Pattern field can still be read with the keyboard up.
4. **A round, from where you juggle.** [ ] Stop is where Start was. [ ] You can read the clock and the score. [ ] They do not cover your throws or the targets.
5. **Unfold.** [ ] The picture fills the width, with the controls under it. [ ] In a round the clock and score are large under the picture. [ ] The dashboard afterwards fills the screen.
6. **Half folded on a table.** [ ] The picture is above the hinge and all the controls below it, also in a round.
7. **Fold and unfold during a round.** [ ] The round goes on, and its clock and score stay.
8. **Tutorial.** Replaced by "Tutorial as hints" below.
9. **Placeholder (cover screen).** [ ] Between rounds a faded "0:00" and "0000 pts" are at the top right, where the clock and score come in the round. [ ] A target under them can still be dragged.
10. **Milestones.** Play a round of 10 throws or more, on the cover screen and unfolded. [ ] "10 throws" slides out from under the score and back up, with its usual sound. [ ] You can read it from where you juggle. [ ] It does not hide a ball or target you were watching. [ ] You like the mint sticker look (or not), and its letters are not pale against their white border from where you juggle. [ ] The clock, score and milestones, now without a background, still read against a bright wall.

**Result:**

## Tutorial as hints (passed)

Settings, **Reset app**, then follow the tutorial, on the cover screen and again unfolded.

1. **Step 1.** [x] One line in a dark pill low on the picture, with Ready and Skip. Tap Ready.
2. **Step 2, from where you juggle.** [x] The pill does not hide your hands or the balls. [x] You can read the line, or the spoken cue is enough. [x] The four dots fill as you throw.
3. **Step 3.** [x] Two dashed white circles are around your peaks, and a white line fades in and out around Suggest. [x] They follow new throws. Tap Suggest: [x] the green targets are where the dashed circles were.
4. **Step 4.** [x] The line is around Edit targets. Tap it: [x] arrows and labels show the three drags. Try each: [x] in a circle moves it and its mirror, [x] its edge resizes, [x] outside the circles moves both. [x] The labels follow without jumping about, and none covers the clock's place or the pill. Tap Done.
5. **Step 5.** [x] The line is around Start, whole at the screen's edge too. Tap it: [x] the hint goes away and the countdown starts.
6. **Later.** Tap Edit targets with the tutorial over. [x] No arrows or labels.

**Result:** (2026-12-27, on the Fold) The user: all steps passed.

## N10: icon, About and the signed build (branch `feature/android-about`, built, not yet tested)

The new application ID makes this another app than the J-Trak from before 2026-12-25: that one stays, with its history.

1. **Icon.** Install the debug build. [x ] The J-Trak with the green ring is in the app list and on the home screen, and reads well at that size. [ x] It also looks right with themed icons on, if you use them.
2. **About.** Settings, scroll down, **About and licenses**. [ x] It shows the version and a commit. [ x] **Source code** opens that commit on GitHub (only for a pushed commit). [x ] Every license opens, and the long "Software inside ONNX Runtime" scrolls smoothly. [ x] Back closes the license, then the screen, and the camera picture is there.
3. **History.** Export the history in the old app and import it in the new one. [ x] The rounds are all there.
4. **Signed build.** Android does not install it over a debug build: export the history, uninstall the debug build, then `adb -s RFCY715QAPR install android/app/build/outputs/apk/release/app-release.apk`. [ x] It installs, the camera starts, and a round plays with sounds and is saved. [x ] The imported history is there.

**Result:** passed

---

## N10b: Help improve tracking (branch `feature/android-contribute`, passed 2026-12-29)

A debug build shows it without a submission page. Use one with an application ID of its own (`-PjtrakIdSuffix=.contribute`, [docs/android.md](../docs/android.md)), or it replaces your J-Trak and its history. Allow 10 minutes; one juggled round of about a minute.

1. **Record.** Settings, **Help improve tracking**. Switch on **Record the camera in rounds**, press Done and play a round of a minute. [x] The camera restarts, and the round plays as usual.
2. **List.** Open the screen again. [x] The round is there with the right time and about 120 MB.
3. **Watch.** **Choose**, then **Watch what you will send**. [x] The video plays upright and smoothly, and music from another app keeps playing. [x] The live camera still works after you close the screen.
4. **Agree.** [x] **Save the file** is gray until both terms are ticked. [x] The keyboard does not cover the note field.
5. **Save.** Save to Downloads. [x] It says that the file is saved but not sent, and shows an ID that is also in the file's name. [x] The zip opens on a computer, and holds the video, its `.video.json`, the round's `.log.json` and `submission.json`.
6. **Delete.** Back to the list, **Delete**, and confirm. [x] The round is gone from the list but still in Round history.
7. **Fold and flip.** Once while the video plays and once with the form half filled in: fold, unfold, and turn the phone end over end. [x] The screen stays open on the same clip, and your answers, note and ticks are kept. [x] The video still shows upright (it may start again).
8. **Reset stops recording.** With **Record the camera in rounds** on, Settings, **Reset app**, then play a short round. [x] The switch is off, and the round is not in the list. (Until 2026-12-27 it was still recorded.)

**Result:** passed on the Fold (2026-12-29, user: "everything checked out").

---

## N12: points in cm and the nonstop multiplier (accepted 2026-12-28; the unticked items were not tried or not reported one by one)

Use the same balls, pattern and phone place throughout.

1. **Multiplier.** Play a 60 s round without a stop. [ ] After 10 s "2x points" slides out like "10 throws", with its own sound, and 2x stays under the score. [ ] After 20 s the same for 4x, with another sound. [ ] You can read it from where you juggle, and it covers nothing you need.
2. **One drop at 4x.** Drop once and go on. [ ] 4x falls to 2x about 2 s after the drop. [ ] It is back at 4x, with a popup, 10 s after you go on. [ ] If it stays at 4x, picking up the ball made false peaks: note it here.
3. **Many stops.** Stop often in one round. [ ] The points never go down, and the total feels fair. Points:
4. **Target size.** Play two 30 s rounds with small targets and two with large ones, juggling the same way. [ ] The points are close, while the hits differ. Points:
5. **Length.** Play 30 s and 60 s the same way. [ ] The longer one is worth clearly more. Points:
6. **The number over the target.** [ ] It gets larger at 2x and 4x. [ ] Near misses add points too.
7. **Dashboard, Numbers.** [ ] Points from the throws and from 2x and 4x add up to the total.
   - **Counting up.** When a round ends, [ ] the points count up from 0 as the dots appear on the picture, and end at the round's score with the last dot. [ ] The large number is easy to read and the pace feels right (up to 10 s for a long round). [ ] The longest streak beside the points ("0:26.2 Streak (4x)") is right. [ ] Going to another tab and back does not start them over.
8. **History.** [ ] The Points chart has only the new rounds (if it is missing, switch it on in the history's chart settings).

**Result:** (2026-12-27, the first trial's 0 to 100 score) A round with 17 stops got 0; the scoring was changed twice, see SPEC N12. (2026-12-28) Six 30 s rounds with one or more stops: "everything felt good" (user). 4x was not reached, and the targets were all 10 to 15 cm in radius.

---

## N13: place the targets by holding up balls (branch `claude/kind-knuth-ec9epk`, passed 2027-01-02)

Open **Holdup J-Trak**, a test build with its own settings and history. Skip its tutorial. Allow 5 minutes, with three lit balls.

1. **Two balls.** Tap **Edit targets** and step back. Hold a ball in each hand, level, in the upper half of the picture, and keep still. [x] After about a second a tone sounds, "Targets set" shows, and the circles are centered on the balls.
2. **Hands down.** Lower your hands. [x] The targets stay.
3. **Again.** Hold the balls up somewhere else. [x] The targets move there, once.
4. **One hand higher.** [x] Both targets are level with the higher ball, and centered between your hands.
5. **Near a side.** Stand near the left or right edge of the picture and hold up two balls. [x] The circles are still on the balls.
6. **Three balls.** Hold up two in one hand and one in the other. [x] The targets only change height, to the highest ball, and "Target height set" shows. If they moved sideways, the camera saw only two balls: note how you held them.
7. **Third ball low.** Hold two up with the third on the floor or a table in view, in the lower half. [x] It works as with two balls.
8. **Juggle with Edit targets on.** [x] The targets do not move.
9. **Done.** Tap **Done**, then hold up two balls. [x] Nothing happens. Close and open the app. [x] The targets are where you left them.
10. **Feel.** Is a second the right time, and can you hold still enough? Notes:

**Result:** passed on the Fold (2027-01-02, user: "everything passed"). Found on the way: a long press reset the targets too fast (0.8 s) while they were being adjusted, so it takes 4 s now.
