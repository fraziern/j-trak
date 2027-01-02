# User guide

How each part of J-Trak behaves. To get started, see the [README](../README.md). This guide is about the web app; the Android app has [its own section](#android-app).

Use **desktop Chrome or Edge**. Firefox runs, but at about half the frame rate on 1080p60 clips.

## Best setup for tracking

For the phone app and the web app. This comes from our own test clips: one juggler, a few rooms and a few sets of balls. Treat it as a good place to start, not as rules.

- **Light:** turn the normal room lights on. Very dim rooms are harder, and so is dull, overcast light outdoors, where LED balls look washed out.
- **Windows:** don't stand with a bright window behind you. Face it, or keep it to one side.
- **Background:** a plain wall is best. Keep lamps, screens and small bright or colored objects out of the picture, because they can be mistaken for balls.
- **Clothes:** wear a plain shirt in a color unlike your balls. Checks, patterns and light patches make balls easier to miss. Dark or light matters less than the contrast with the balls.
- **Balls:** use a different color for each: red, green, blue, purple, white or light blue. Don't use blue and light blue together, because they get mixed up. Switch LED balls on and set them to a steady color; flashing ones are untested.
- **Camera:** prop it up so that it cannot move, sideways, facing you, at about chest height. Stand as close as you can with your hands and your highest throw still in the picture, usually 6.5 to 13 feet (2 to 4 m) away. Balls that look tiny are harder to find.
- **Throws:** very low, quick throws are the hardest to follow.
- **Phone:** start cool and unplugged, and rest between rounds ([more](#android-app-heat-in-long-rounds)). On a foldable, use the cover screen: on the one we tested, it found more of the balls than the inner screen.
- **Laptop:** plug it in and turn off power saving ([more](#troubleshooting)).

## Video sources

- **Open a clip** (file picker or drag-and-drop) and play, pause, scrub, or change speed (0.1×–2×). Space toggles play.
- **Live camera**: press the camera button in the drawer's Source group (front camera, up to 1280×720 at 60 fps). The clip button next to it resumes the last clip (or opens the file dialog when none was opened or the clip is already showing) and turns the camera off.
- **Mirror** toggle (on by default) flips the display only.

## The screen

- **The screen**: while you juggle, only the video, the targets and their feedback, and in a round a large score in the top-right corner are shown (the drill timer is in the top-left corner). Move the mouse to the left edge to slide in the settings drawer (Suggest targets, Start and the round settings, Display, Source first; the less-used settings, such as the pattern box, auto-correct, detection and the session stats, are under the collapsed **Advanced** heading) and, for a clip, to the bottom edge for the playback bar; each slides away after about 2.5 s without movement near it. The cursor hides after the same time without movement. On a touch screen, tap near the left or bottom edge. The score can count points or hits only (1 per hit): switch it with **Score** in the drawer; under it, the score of the left and right targets as drawn. The tracker HUD (frame rate, timings, tracks; it says "Press H to close" at the top) is off until you switch it on in the drawer or press **H**. The full session stats are in the drawer’s Session group.
- **Trails**: the **Trails** menu in the drawer (Off, 1–5) draws a short, smooth tail behind each ball in flight: 1 Comet, 2 Ball color (default), 3 Beads, 4 Neon, 5 Psychedelic. Looks 1–4 stay behind the ball. The tracker’s own debug drawing (its trails and rings, and the detector boxes) shows only with the tracker HUD on.
- **Visible arcs**: the **Visible arcs** checkbox under Trails (off by default, saved) draws the arc of every scored throw during a round, from the throw to the catch, as one thin smooth curve that stays at full strength while the ball is in the air and fades out over 4 s after the catch. Cyan arcs travel from left to right across the screen and orange ones from right to left (so a cascade shows both, one for each hand; the Mirror setting is accounted for). Only throws that count get an arc: a low pass, a ball carried in the hand and throws between rounds leave nothing. The round dashboard keeps all of them: its Peaks panel has a **Peaks | Trails** switch, and Trails shows every counted throw's arc of the round on the still.

## Setting up targets

- **Setting up** (no pattern box to draw): throw a few; whenever no round is running, each apex leaves a dot that fades over 30 s (the **Throw dots fade** slider under Advanced). Click **Suggest targets** (4 or more dots): the targets appear at the middle of those dots, mirrored about the middle of your pattern. Then move them if needed: drag a circle to move both (mirrored), drag its edge to resize, **Shift-drag anywhere to shift both targets together** across the screen. (You can also drag them during a round: it carries on, without auto-correct.) Once there are targets, throws between rounds also flash hit or miss and sound their tone, so you can warm up against them, but they earn no points and the score is hidden. To set the targets again, throw a few more and click **Suggest targets** again. **Start** counts down 5 s so you can get back in position, then clears the dots and starts scoring. Under the hood the targets hang on a pattern box that Suggest makes from your throws and keeps hidden (1.5 times as wide as their spread, which is what the radius is a fraction of); the **Pattern box** switch is optional, to draw or adjust one yourself.
- **Target size**: drag a circle's edge to resize both circles; the **Target radius** slider under **Advanced** does the same (10% of the pattern box width to start). The gap between the two circles stays the same, so their centers move as the size changes. It is saved with the setup. The **Targets** switch is in Display, with a reset icon (↺) that puts the targets back to their default place and size.
- **Auto-correct targets** (the **A** button next to Reset targets in the Display group; lit when on, on by default): once in each round or untimed run, 5 s after the first scored throw (later if there are fewer than 4; if they are all on one side of the middle between the circles, it takes at least 8 and centers the targets on your pattern, but does nothing if you really throw to one side only; a drop, 2 s without a throw, before then starts the wait over), both targets glide together to fit where your throws are peaking, with a “Targets adjusted” message. It does not run again after later drops. The throws it measured are scored again against the new position, which is saved. Spacing and size do not change, and only hits and misses are used: a throw more than a radius below a circle does not count, so targets set far above your throws stay put.
- **Tracking zone:** once there is a pattern box (drawn, or made by **Suggest targets**), the tracker ignores, from **Start** to the end of the round, balls and color blobs far from it: more than 0.6 box widths to a side, 0.75 box heights above or 1.5 below. The tracker HUD (H) draws the zone as a dashed amber rectangle (faded between rounds, when it ignores nothing) and counts what it dropped (`zone`); detector boxes outside it are drawn faintly. It also stretches to take in targets dragged away from the box. The box is saved across reloads and carries over to another clip or camera, so if you or the camera moved or the framing differs, balls outside the old zone are ignored in a round: click **Clear box**, throw a few and Suggest again.

## Rounds and results

- **Round mode** (three buttons at the top of the drawer): **Basic** scores your throws; **Beat** adds the metronome (below); **Sniper** shrinks the targets through the last 20 seconds of a timed round, evenly, to half their radius. A throw is judged, and its points worked out, against the size at the time it is scored; what counts as a low pass does not change. The dashboard draws the targets, and measures offsets and spread, at full size. In a round shorter than 20 s the shrinking would start at once; in an untimed run there is none. Beat and Sniper show their icon in the bottom-right corner. The mode can be changed during a round and is saved with your settings. Sniper rounds are not marked as such in Round history.
- **Start a round with the camera:** click the video or press Space to start the Start countdown (or the untimed run); the same click or Space cancels the countdown or ends a round in progress. With a clip, Space stays play/pause, so click or use Start.
- **Balls** (top of the drawer, 3, 4 or 5; default 3): set it to the number of balls you juggle. The tracker HUD has a `balls` line (for example `4 of 5 balls (1 missing)`) that adds `check the tracking` when the count has been off for 2 s while you juggle. Match my throws also allows faster rates for more balls: it halves a rate above 300, 360 or 420 BPM for 3, 4 or 5 balls. The setting is saved with the rest.
- **Timed drill**: the **Round** menu (top of the drawer) sets a round length (default 1 min, or Untimed). **Start** counts down 5 s, then scores for that long with a timer in the top-left corner, and ends with the **round dashboard** (below). Again or Close from it. While a round or an untimed run is going the button reads **Stop**: press it to end the round at once and open its dashboard (a click on the video does the same). An untimed run shows the same timer counting up from 0:00.
- **Pattern** (top of the drawer, optional): a name for what you are juggling, such as `552` or `Mills Mess`, saved with each round that finishes while it is filled in. It stays filled in until you change or clear it, and suggests the patterns already in your history (clear the box to see them all). If it is a siteswap, such as `552`, `[54]24` or `(4,2x)*` (throws 0 to 9), it gives the ball count: **Balls** is set to it when you leave the field (if it is 3, 4 or 5), and rounds are saved with it. Any other name is only a label, so set **Balls** yourself. Choosing a ball count that a siteswap in the field does not match clears the field. The app does not recognize what you juggle.
- **Round dashboard**: when a round (timed, or an untimed run) ends, a full-screen summary shows every scored peak on a dimmed still taken as scoring began, colored from pale yellow (early) to deep purple (late) with a tooltip per dot; the dots are added in the order the throws happened, a left and a right one at a time, about 50 a second and all within 5 s (shown at once if your system asks for reduced motion); beside it the score, accuracy and left/right numbers, tempo (average BPM, a peak being a beat, and its range), spread per circle, and how the last third compared with the first and the round with earlier ones of the same length; across the bottom, each circle's height and sideways offset from its target over the round (in target radii; sideways is positive to the right and negative to the left, as seen on screen) and the tempo, with a faint upright line at every peak. Drops (2 s or more without a scored throw) are shaded on those graphs and not counted in the tempo. It shows the latest round only: closing it discards the peaks and still, and only the totals go to Round history.
- **Metronome** (Beat mode): it ticks while you score, after the Start countdown. You are rewarded for a throw _rate_ close to its BPM, not for landing on the beats: when the tempo of your last 6 throws is within 5% of the metronome's and even, you are on tempo (a hit shows a ring, and the ticks get a soft reverb tail), and 5-15% off counts as fast or slow. Under Advanced, Metronome: **Tempo** sets the BPM (40–420); **Match my throws** sets it from your throws since the last round (4 or more). **Pulse**, **Ripple** and **Reverb tail** can each be switched off. The hit tones are off while it is on. The round dashboard adds a Metronome table and draws the BPM on the tempo graph, and Round history gets an "on tempo" column.
- **Arcade popups** (drawer, Metronome group, on by default): big colorful messages rise from the bottom of the screen with a sound: **10 / 25 / 50 / 100 TOSSES!** (then every 50) for scored throws, **N IN A ROW!** for hit streaks at every multiple of 50, and **IN THE GROOVE!** after 10 on-tempo throws in a row (then every 25). The last two each add **100 bonus points** to your total (also with the popups switched off); the left and right scores do not include them. The tempo ones need the metronome. Sounds follow the Sound switch.
- **Miss sound** (drawer, Metronome group): plays a short sound for each scored miss. It follows the Sound switch.
- **Round history**: every finished round with at least one throw is saved on this device (IndexedDB, the newest 1000, with its dashboard): date, length, points, hits and best streak. **Round history…** below them in the drawer shows the totals, the change in average points over the last 5 rounds against the 5 before, a chart for each metric over the rounds (points, accuracy, spread of the peaks from the targets and about their own center, longest run of throws without a drop, drops per minute, time juggling, throws, tempo, beat steadiness, and how accuracy and spread change from the start to the end of a round) and a table of the newest 30 rounds. **Length** buttons limit it to one round length, since totals only compare within a length, and **Balls** buttons (All, 3, 4, 5) to rounds juggled with 3, 4 or 5 balls (taken from the pattern if it is a siteswap, else found from how many ball colors the tracker followed during the round; the Balls setting is used only when that cannot tell). Once a round has a **Pattern**, **Pattern** buttons show one pattern’s rounds. Rounds saved by older versions lack the spread, drop and tempo numbers and show – for them. Hover a chart title or a table heading for what it means. **Open** on a row shows that round's dashboard again. **Edit** changes a round's ball count and pattern (a siteswap fills in the ball count; Enter saves, Escape cancels), and **Show all** lists the rounds older than the newest 30. **Export** saves every round to a file and **Import…** adds the rounds from one (rounds already here are skipped), so the history can move between devices or survive clearing the browser; both happen on the device. The line under the history says whether the browser has agreed to keep the data when space runs low. Rounds saved by older versions are moved over but have no dashboard to open. **Delete** on a row removes that one round (it asks first), and **Clear history** removes them all. Nothing leaves the device.

## Saving and offline use

- **Saved setup**: the mirror toggle, pattern box (with the frame it was drawn on), target position and radius, the auto-correct switch, which of the box and targets are shown, and the last source are kept in this browser’s localStorage and restored on reload. A reload goes back to the camera if that was the source; a clip has to be opened again. Nothing leaves the device.
- **Offline and install**: a production build (not the dev server), served over HTTPS or localhost, installs a service worker on the first visit; after that the app opens without a network, using the default models (`ball-416`, and `ball-320` for the WASM fallback; the pretrained models work offline once they have been used). Chrome offers to install it as an app.

## Detector

The detector (settings drawer) runs a YOLO model in your browser on WebGPU, falling back to WASM. The default, `ball-416`, is fine-tuned for ordinary and LED balls in red, green, blue, purple, white and light blue (it runs as `ball-320` on WASM, which is faster there). **`ball-outdoor-416`** (running `ball-outdoor-320` on WASM) is the same with an overcast outdoor wall added to its training: choose it in dull outdoor light, where the default often misses the washed-out balls or names the wrong color; it is a little worse on some indoor clips, so it is not the default. The other models in the menu are pretrained on general objects, don’t detect juggling balls well, and have to be [exported first](development.md#models).

**Laptops with two GPUs:** Chrome on Windows ignores the app’s request for the high-performance GPU. When the HUD’s GPU looks integrated (Intel other than Arc, or AMD `gcn-5`), the `detector` line adds a hint. Fix it once by setting the browser to _High performance_ in Windows Settings → System → Display → Graphics (or enabling `chrome://flags/#force-high-performance-gpu`) and restarting it.

### Known limitations

Measured with the web app on our own clips, filmed on a phone and a webcam in a few places. The default `ball-416` has been retrained since, so its numbers may differ now (details in [training/README.md](../training/README.md)).

- **Dull, overcast light outdoors.** In flat light LED balls wash out to white with only a colored rim. On an overcast outdoor clip `ball-416` found 80% of the balls and named the right color for 57% of those; `ball-320` found 88% and named 76% right. On a held-out clip from the wall it was trained on, `ball-outdoor-416` found 99% and named 99% right, and `ball-outdoor-320` 98% and 98%. Other outdoor scenes are untested; expect weaker results there.
- **Things that look like a ball.** On the outdoor clip `ball-416` boxed a bald head in a third of the sampled frames (`ball-320`: nearly all), and pale hands and a light patch of clothing have fooled earlier models. `ball-outdoor-416` does not on our clips, but boxes the end of a white downspout in every frame that shows it (the tracker did not start a track on it in our live run).
- **Low, quick throws.** On a clip where the balls looked small (about 40 px wide in a 1080p frame) and the throws rose only about 300 px, the app found about half the peaks (26 of 50) with the default models and 94% with `ball-outdoor-416`, against 100% on three of our indoor clips. The tracker is slow to settle on the speed of a ball just thrown, so a short flight can end before there is enough of it to fit.
- **Small balls.** The smallest balls we tested (about 35 px wide in 1080p) were found 91% of the time, the lowest of the indoor clips; we have too few clips to say whether the size is the cause.
- **Not tested:** real five-ball juggling, flashing LEDs, and most makes of ball.

The color search has its own entry under [Troubleshooting](#troubleshooting).

## Troubleshooting

- **Balls are not tracked, or the HUD shows `detect ms` far above about 25–35 ms and `cadence every 8 frames`:** on a laptop, check that it is plugged in and that the Windows power mode is not a power-saving one. On battery with the Silent plan the GPU slows the detector about 5× (24 ms became 110–145 ms on an RTX 3070 Laptop), detections then arrive too rarely to follow a throw, and the tracker finds no balls. The same laptop plugged in tracked normally. The HUD's first line, `version`, is the git commit the app was built from (`+dirty` when tracked files have uncommitted changes); a running dev server shows the current commit after a page reload. The HUD shows a `warning` line (`detector slow (N ms a round): …`) when the smoothed detection round trip is over 80 ms after the first 15 rounds.
- **Color search (settings drawer, Advanced, Detection) is off by default.** It refines each ball's position between detections by its color, so the rings update more often, but it can pull a track off its ball when the balls look washed out (LEDs near white, in dim or flat light) and then throws lose their peaks. On our indoor clips with it on, the app found 86% of the peaks on a dim one and 94-100% on bright ones; with it off, 100% on the dim one and about the same on the others, and it was better on our overcast outdoor clip (94% against 70%). With it off only the detector measures, so the rings move a little less smoothly. Switch it on if you want to try it on your setup; the choice is saved with your other settings. When an update changes a key tracking default like this one, it is reset once to the new default, even if you had chosen otherwise; your layout and other settings are kept.
- **The installed app shows `ERR_CONNECTION_REFUSED`:** it was probably installed from the dev server (`localhost:5173`), which has no offline cache, or its cache is missing. Install it from a production build as in the [README](../README.md#installing).
- **Reporting a bad track:** with the tracker HUD on or off, **Save track log** in the settings drawer downloads a JSON record of what the tracker saw and decided (positions only, no video). Press it right after the problem, so the moment is easy to find.

## Android app

The native app does what the web app does, with controls made for touch. It has been tested on one phone, a Galaxy Z Fold 7, mostly on its cover screen. To install it, see the [README](../README.md#installing).

### Setting up

The app starts with a short tutorial, spoken as well as shown (**Skip** ends it). A thin white line marks the button to tap next:

1. **Prop up the phone** in landscape, with the front camera aimed at where you will juggle, and allow the camera. Tap **Ready**.
2. **Start with 3 balls and throw a few times.** Between rounds nothing is scored; each throw leaves a dot at its peak, which fades.
3. **Tap Suggest** once there are at least 4 dots. The two targets go where your throws peaked; dashed circles show where beforehand.
4. **Adjust them** if you like: tap **Edit targets**, then drag a circle to move both, drag its edge or pinch to resize them (the gap between them stays the same), or drag elsewhere on the picture to shift them together. Tap **Done**.
5. **Tap Start** and step back while it counts down.

You can also place the targets from where you juggle. With **Edit targets** on, hold a ball in each hand where you want your throws to peak, in the upper half of the picture, and keep still for a second. A tone sounds and the targets move there, both level with the higher ball. With three or more balls up, the targets only change height, to the highest ball. To try again, move the balls and hold still. Lower your hands before you tap **Done**; the targets stay.

Holding a finger still on the picture for four seconds between rounds puts the targets back at their default place. To start over completely, use **Reset app** at the end of the settings: it clears the targets and settings and shows the tutorial again, and keeps your saved rounds.

### Playing a round

- **Mode:** **Basic** scores your throws. **Beat** adds a metronome and rewards an even throw rate close to its tempo, not landing on the ticks. **Sniper** shrinks the targets over the last 20 seconds of a timed round.
- **Balls and length:** tap the ball icon to change between 3, 4 and 5 balls, and the clock icon for the round length: 30, 60, 90, 120 or 180 seconds, or untimed (∞), which runs until you tap **Stop**.
- **In a round,** only **Stop**, the clock and the score show. Each scored throw leaves a dot at its peak, or a cross for a miss, which fades over 30 seconds. Milestones, such as "10 throws", slide out under the score.
- **Points:** each throw earns up to 100 points by how close its peak is to the target's center, in real centimeters: about 88 at 4 cm, 61 at 8 cm and 32 at 12 cm. Near misses earn too, and the size of the targets makes no difference.
- **Multiplier:** juggle 10 seconds without stopping and every throw counts double (**2x**); after 20 seconds, four times (**4x**). It shows under the score. A stop of 1.5 seconds takes it one step down, and the next step needs 10 seconds again. You never lose points you have.
- **Interruptions:** a phone call, leaving the app or losing the camera ends the round early. The dashboard says why.

### After a round

The top shows the pattern you set, or the number of balls. The points count up as the dots appear, beside your longest streak without a stop and the multiplier it reached. The dashboard has three tabs:

- **Picture:** each scored peak on a still from the round, lighter early and darker late, or the path of every counted throw (**Trails**). It is cropped to your throws and the targets, and all of it fits on the screen. Tap a dot or path for its details.
- **Numbers:** score, accuracy, left and right, spread and tempo, and how the round compares with earlier ones.
- **Charts:** height, sideways offset and tempo over the round. Pinch to zoom the time, drag to move, double tap to reset.

### Round history

Tap **History** on the main screen. The newest 1000 rounds are kept on the phone.

- Tap a round to open its dashboard again. The menu on its card edits its ball count and pattern, or deletes it.
- The buttons at the top limit the list, for example to one round length or ball count.
- **Customize** chooses the charts: spread, accuracy and a practice calendar to start with, and tempo, longest run and beat steadiness if you want them.
- **Export history** saves every round to a file you choose, and **Import history** adds the rounds from one; rounds already there are skipped. Files from the web app work too, and its rounds are then listed under **The web app**.

**Uninstalling the app deletes its history.** Export it first.

### Settings

The settings button opens a panel; tap outside it to close it. Besides the round settings above:

| Setting                       | What it does                                                                                                                              | At first   |
| ----------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------- | ---------- |
| Tempo, Match my throws        | Beat mode only: the metronome's BPM (40 to 420), or set from your last throws                                                             |            |
| Pattern                       | A name or siteswap saved with your rounds. A siteswap for 3 to 5 balls also sets **Balls**. Shown under the ball count on the main screen | empty      |
| Text size                     | The clock, score and countdown: Normal, Large or Huge                                                                                     | Normal     |
| Countdown                     | 3, 5 or 10 seconds before a round                                                                                                         | 5 s        |
| Spoken cues                   | Speaks the countdown, "Go", "Time" and the tutorial                                                                                       | on         |
| Double tap starts a round     | Double tap the picture instead of **Start**                                                                                               | off        |
| Auto-correct targets          | Once early in each round, moves the targets to where you are throwing                                                                     | on         |
| Milestone messages and sounds | "10 throws", "2x points" and on-tempo runs                                                                                                | on         |
| Sound on a miss               | A sound for each scored miss                                                                                                              | off        |
| Trails behind the balls       | Off, Ball color, Beads or Neon                                                                                                            | Ball color |
| Mirror the picture            | Shows the picture as a mirror does                                                                                                        | on         |
| Buzz on hit and miss          | A short vibration for each                                                                                                                | on         |

Under **Advanced**:

- **Tracker details** shows the frame rate, detection rate, temperature and the detector's boxes.
- **Beep delay** (150 ms at first) plays each hit or miss sound that long after the top of the throw, so the sounds keep a steady time. With less delay, peaks that are found late sound late.
- **Shutter** (automatic at first) sets a faster shutter, which blurs the balls less but makes the picture grainier. Pick it in the light you will juggle in.
- **Record the camera in rounds** saves a video of each round on the phone, about 120 MB a minute. It is meant for development; leave it off otherwise.

### Troubleshooting

- **"The camera is off for J-Trak":** tap **Allow the camera**, or **Open settings**, then Permissions, then Camera.
- **"another app is using the camera"** or **"the phone has the camera switched off":** close the other app, or turn camera access back on in the phone's quick settings.
- **Balls are missed:** go through [Best setup for tracking](#best-setup-for-tracking), and check for the yellow gauge (next section), and that **Balls** is right. The detector knows ordinary and LED balls in red, green, blue, purple, white and light blue. LED balls need to be switched on; unlit ones are not found reliably.

### Sending in a video

If the app misses throws or mixes up balls, a video of it helps to improve the detection. The app sends nothing by itself: it saves a file, and you send it.

1. In Settings, **Help improve tracking**, switch on **Record the camera in rounds** and play a round of about a minute (about 120 MB, without sound). The page takes files up to 500 MB, about four minutes.
2. Open **Help improve tracking** again, press **Choose** beside the round, watch what you are about to send, and choose the number and kind of balls and the light (the file cannot be saved without them). You can send 3 to 7 balls: for more than 5, leave **Balls** in the app at 5 and pick the real number here.
3. Read and tick both terms, then **Save the file** and **Open the page**, and add the file there.
4. Keep the ID in the file's name: with it you can delete the video on the same page, https://submit.jtrak.app.

Recordings stay on your phone until you press **Delete** beside them, so switch recording off when you are done.

### Privacy

The app has no network permission, so no video, picture or round can leave the phone through it. A file leaves the app only when you export the history or save a recorded round to send in.

## Android app: heat in long rounds

Tracking works the processor hard, so the phone gets warm in a round and then looks for the balls less often. Measured on a Galaxy Z Fold 7, on battery and starting cool: about 19 times per second at first and about 15 after three to four minutes. In a 12-minute round limited to 15 per second it was still 14 at the end. Rounds at 12 to 14 per second still caught nearly every throw.

- **Start cool, and unplug the phone.** Charging warms it, and a warm phone slows down sooner.
- **Rest between rounds.** While no balls move between rounds, the app looks for them only 5 times per second, which lets the phone cool down.
- **A yellow gauge at the top left during a round** means detection has become too slow to follow throws well, so some may be missed. End the round and let the phone cool.
