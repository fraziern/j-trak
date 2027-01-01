# Recording fixture clips

How to record the juggling clips used for development, regression tests (SPEC step 0.5, 3.7–3.8) and detector fine-tuning (M4).

**Clips are private** (SPEC D12): save them in `fixtures-private/` (gitignored). Never commit them or put them anywhere public. Still, keep other people and personal details (screens, documents, photos) out of frame, in case a frame is ever shared for debugging.

## 1. Camera settings

| Setting                          | Use                                                          | Why                                                                                                                                   |
| -------------------------------- | ------------------------------------------------------------ | ------------------------------------------------------------------------------------------------------------------------------------- |
| Frame rate                       | **60 fps** (30 only if 60 is impossible)                     | Peak timing and motion blur; the tracker needs many samples per throw                                                                 |
| Resolution                       | 1080p (720p OK)                                              | Balls near the top must stay several pixels wide                                                                                      |
| Format                           | **H.264 `.mp4`**                                             | Chrome often can't play HEVC/H.265. iPhone: _Settings → Camera → Formats → Most Compatible_. Android: turn off HEVC/"high efficiency" |
| Orientation                      | **Landscape**                                                | Pattern is wider than tall once throws are high                                                                                       |
| Stabilization                    | **Off**                                                      | Stabilization moves the frame; the tracker assumes a fixed camera                                                                     |
| Exposure / focus                 | **Locked** (tap-and-hold AE/AF lock on phones) after framing | Auto-exposure "pumping" changes LED colors between frames                                                                             |
| Shutter (if manual)              | 1/250 s or faster                                            | Less blur at the bottom of the arc; peaks are slow anyway                                                                             |
| HDR, beauty, night mode, filters | **Off**                                                      | They alter colors and add frame blending                                                                                              |

If you can, record at least one clip with **the webcam you'll practice with** (e.g. via the Windows Camera app). Phone clips are fine for everything else.

## 2. Framing

- **Tripod or a solid surface.** The camera must not move during a clip.
- **Front-facing** (SPEC D10): camera square to you, at about chest height, lens level (not tilted up).
- **Distance:** far enough that the _highest_ throw plus about one ball-height of margin fits in frame, and your hands at the bottom are visible. Usually 3–4 m. Do a test throw and check before recording.
- Center yourself left–right.
- **Background:** as plain as you can manage. Keep **lamps, windows, screens, reflections and colored lights out of frame**; they look like LEDs to the detector. Avoid clothing in the same colors as the balls.

## 3. Balls

- **Distinct fixed color per ball, solid (no flashing/fading)** for the main clips (SPEC D8). Pick colors far apart, e.g. red, green and blue.
- Fresh batteries, so all three are similarly bright.
- Note the color set in the clip log (section 6).

## 4. Shot list

Start every clip with **~3 s standing still, then show each ball to the camera one at a time** (hold it up near chest height for ~1 s), then juggle. This gives clean color samples and an easy start point.

| #     | Lighting                  | What to juggle                                                                                                                        | Length       | Used for                                    |
| ----- | ------------------------- | ------------------------------------------------------------------------------------------------------------------------------------- | ------------ | ------------------------------------------- |
| A1–A3 | Normal room lights **on** | 3-ball cascade, normal height. In A2 deliberately vary height; in A3 vary width (narrow ↔ wide)                                       | 45–60 s each | Main dev + MVP acceptance (SPEC §9)         |
| B1    | **Dim** room              | 3-ball cascade                                                                                                                        | 45 s         | Lighting robustness                         |
| C1    | Lights on                 | Cascade with **stops**: hold all balls ~2 s, restart; include 2–3 **drops** and pick-ups                                              | 60 s         | Track dormancy/death, re-acquiring balls    |
| D1    | Lights on                 | Mix in **very high throws that leave the top of the frame**                                                                           | 45 s         | Track loss + recovery                       |
| E1    | Lights on                 | Cascade with **LEDs switched off**                                                                                                    | 45 s         | Detector training: unlit balls (M4)         |
| F1    | Lights on                 | Cascade in **different clothing**, or another spot in the room                                                                        | 45 s         | Detector training variety (M4)              |
| G1    | Lights on                 | Cascade with the camera **closer or zoomed in** (throws fill the frame) and, in a second clip, **farther away**                       | 45 s each    | Detector at other ball sizes (M4)           |
| G2    | Lights on                 | Cascade with the camera **lower, higher or off to one side** (up to ~30°)                                                             | 45 s         | Detector at other viewpoints (M4)           |
| G3    | Lights on                 | Cascade in **another room** with a different background, ideally on another camera (the webcam)                                       | 45 s         | Detector in an unseen setup (M4)            |
| G4    | Lights on                 | Cascade at the **same place as an H1 clip** (here: G3's bookshelf wall), for training                                                 | 45 s         | Ball frames where the empty frames are (M4) |
| H1    | Lights on / **dim**       | **No balls**: put them out of sight, then mime the cascade with empty hands, walk in and out of frame. Two clips: lights on, then dim | 30 s each    | Detector training: empty frames (M4)        |

**A1–A3, B1, C1 and D1 are all required to finish step 0.5** (they record easily in one session). E1/F1 aren't needed until M4. G1–G3 relax section 2's framing on purpose: they test whether the detector works beyond the setup it was trained on (SPEC 4.3), so hold at least one of them out of training, as A2 is, and keep the rest of the settings above. H1 skips the ball-showing start (there are no balls) and the throw count below; its frames are labeled with no boxes, so the model learns what isn't a ball (hands, face, clothing, the room). When labeling H1, delete any suggested (dashed) boxes before accepting a frame. **Record H1 only where you also record a ball clip that goes into training** (same room, wall and camera): empty frames from a place the model never sees balls in teach it to ignore balls there (SPEC 4.3).

### More balls and plain balls (M7, see `docs/multi-ball-plan.md`)

Ball colors: red, green, blue, purple, white, light blue. Each ball in a pattern has its own color. Lights on, 45–60 s each; put one clip of each shot in `fixtures-private/test/`.

| #   | What to juggle                                                                                                             | Used for                          |
| --- | -------------------------------------------------------------------------------------------------------------------------- | --------------------------------- |
| M1  | **4 plain (unlit) balls** (recorded: `_01` and `_03` fountains for training, `_4b_552_02` the siteswap 552 as a test clip) | Plain-ball detection and tracking |
| M2  | **5 plain balls**                                                                                                          | As M1                             |
| M3  | **3 plain balls**                                                                                                          | As M1                             |
| M4  | **4 LED balls**, lights on (later: not needed for M7)                                                                      | 4-ball tracking, peaks            |
| M5  | **5 LED balls**, lights on (later: not needed for M7)                                                                      | 5-ball tracking, peaks            |

Any pattern is fine (fountain, cascade, ...). Each shot is one clip to start with; add a second clip of a shot as `_02`. The ball type and count go in the name, and the pattern too when it is not a fountain or a cascade (section 5). Put one of these clips in `fixtures-private/test/`, the others in `train/`.

In the labeler, label a plain ball with its own color (keys 5–7 for purple, white, light blue) and an unlit LED ball `unknown`.

For the peak ground truth (step 3.7), every clip just needs ≥ 50 clean throws. 45–60 s of cascade gives plenty.

## 5. Files

- **Name:** `YYYYMMDD_<shot>_<lighting>_<n>.mp4`, e.g. `20261201_A1_lights-on_01.mp4`. Lighting is `lights-on` or `lights-dim` (so H1 is `..._H1_lights-on_01.mp4` and `..._H1_lights-dim_01.mp4`). M-shot clips (more balls) also give the ball count, and `plain` replaces the lighting for unlit plain balls: `20261207_M1_plain_4b_01.mp4` (4 plain balls), `..._M5_lights-on_5b_01.mp4` (5 LED balls). For a pattern other than a fountain or a cascade, add its siteswap (or a short name) after the count: `20261207_M1_plain_4b_552_02.mp4` is the 4-ball siteswap 552.
- **Location:** `fixtures-private/` in the repo root (create it if needed; it's gitignored). Put each clip in a folder by what it is for: `fixtures-private/train/` (may be labeled and trained on) or `fixtures-private/test/` (test only: `build_dataset.py` leaves these out of training and validation, and the labeler marks them `[test]`). The name stays unique across both folders; labels, peaks and runs are named by the clip name and stay flat. Decide before labeling, because moving a clip afterward changes nothing already trained. A clip left loose in `fixtures-private/` counts as train. `?clip=/fixtures-private/<file>.mp4` still works with just the file name.
- Don't trim or re-encode in an editor unless it can **keep H.264 and the original frame rate**. Re-encoding can change frame timing.

## 6. Clip log

Create `fixtures-private/README.md` with one row per clip:

```markdown
| File                         | Device          | Resolution | fps | Lighting          | Ball colors      | Notes         |
| ---------------------------- | --------------- | ---------- | --- | ----------------- | ---------------- | ------------- |
| 20261201_A1_lights-on_01.mp4 | Pixel 8, tripod | 1920×1080  | 60  | ceiling lights on | red, green, blue | normal height |
```

## 7. Check each clip

1. `npm run dev` (from `web/`), then open the clip with the clip button in the drawer's Source group (or drop it on the page), or use `http://localhost:5173/?clip=/fixtures-private/<file>.mp4`.
2. It should play, pause and scrub. If it says the format isn't supported, re-record with H.264 (see section 1).
3. Scrub to the top of a throw: the ball should be visible and its color recognizable, not a white blob. If balls look white/blown out, lower exposure and re-lock it.
4. From step 0.3 onward, the HUD shows the clip's fps; confirm it's ~60.

## 8. Clips sent in by players

The Android app's **Help improve tracking** gives players a zip to send (contents: [data-formats.md](data-formats.md#clip-submission-j-trak-clip-idzip)). They are private like our own clips (SPEC D12). How to fetch them is in the submission page's own (private) repository. For each one:

1. **Treat it as a stranger's file.** Unzip it into a new, empty folder outside the repo and check that it holds only the files listed there. `submission.json` must have a `consentVersion`; without it, delete the zip.
2. **Watch the whole video.** Delete it if someone who looks under 18 can be seen, or if it shows anything besides juggling that the sender would not want kept.
3. **Move it in under a standard name with the ID in it**, for example `20261226_sent-k7m2xq9abc_phonecam_3b_01.mp4`, with its `.video.json` under the same name, in `fixtures-private/train/` or `test/`. Put the track log in `fixtures-private/logs/phone-rounds/` as `<the same name>.log.json`, so that a search for the ID finds it.
4. **Add it to the clip log** (section 6) with its ID, `consentVersion`, ball kind, lighting and note.

**When a sender asks for deletion** on the submission page, the page deletes its copy and keeps the ID for us. Look for new ones each time you fetch clips and before each training run. For each ID, delete every file with it in its name (video, sidecar, track log, labels, peak marks, dataset images), the zip, and its row in the clip log. Weights already trained with it stay (the sender agreed to that), but the next training run must not include it.
