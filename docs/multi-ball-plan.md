# Plan: 4- and 5-ball tracking, plus plain (non-LED) balls — new milestone M7

## Context

SPEC D7 deferred 4–5 balls ("tracker stays N-generic, tests/acceptance cover only 3"); "Later" (SPEC.md:438) lists it.
User decisions (2026-12-07):

- **Any N-ball pattern** — no pattern logic; peaks are scored by side as today (works for fountain and cascade alike).
- **Player picks ball count** 3/4/5 in settings.
- **LED balls: one distinct color each** (so 4–5 LED colors, more than today's red/green/blue).
- **Plain balls**: a separate, unlit set, also distinct colors; must be detected and tracked too.
- User will record 4- and 5-ball clips (LED and plain).

What exists: nothing in `src/` caps track count (`trackManager.ts:769-780`). The 3-ball limits are elsewhere:

- 3 color classes hardcoded: `src/detect/models.ts:23`, `identityClasses: [0,1,2]` (`trackManager.ts:1251`), labeler `src/labeler/labels.ts:10`, `src/labeler/boxEdit.ts:139-145`, `training/build_dataset.py:39`, `tools/detectionEval.ts:26`, `src/track/idStability.ts:312`.
- Unlit balls are `unknown` (class 3), which has no identity, class gate or ID parking.
- Synthetic generator only does odd cascades with apex on the center line (`test/synth/cascade.ts:95-97, 172`).
- Metronome caps 300 bpm "for a 3-ball cascade" (`src/game/metronome.ts:8-11, 92`).

Work goes into SPEC.md as **M7 (steps 7.0–7.6)**; D7/D8 updated, D-entry added for plain balls. Each step: update docs (user-guide, development, DEPLOYMENT if models change), then run `code-reviewer` on the step's commits. Model experiments go on a branch.

## Steps

### 7.0 Labeler: more ball colors (first, so labeling can start)

Goal: the user can label unlit/plain balls in more than 3 colors right away. The app's detector and tracker are untouched in this step.

- **One shared class list**: new `src/detect/ballClasses.json`:
  `["red","green","blue","unknown","purple","white","lightblue"]` (the user's balls, 2026-12-07).
  New colors go **after** `unknown`, so existing label files and keys 1–4 keep their meaning; keys 5–7 are purple, white, light blue. More colors can be appended later (up to key 9).
- Watch-outs for later steps:
  - **blue vs light blue** are close in hue, so the detector may confuse them; 7.5 eval reports that pair's confusion.
  - **white** has no hue (low saturation). The tracker's color learner and color association skip low-saturation samples (`trackManager.ts:656-669`, `color.ts`), so a white track gets identity from its class only. 7.3 checks this.
- `src/labeler/labels.ts:10`: `ballIds` comes from the JSON. `BallId` becomes `string`, validated against the list in `parseLabels` (:96). `modelBallIds` (:146) is unchanged, so names a model doesn't know still map to `unknown` and today's models keep working for suggestions.
- `src/labeler/main.ts`:
  - :77 draw colors: add a CSS color per new class (white gets a dark outline; light blue must be visibly different from blue).
  - :682 build the counts record from `ballIds`, not the hardcoded 4 keys.
  - :977 digit keys 1–N index `ballIds`.
- `src/labeler/boxEdit.ts:5, 140`: `ballColors` and `nextBallId` derive from the list. This is still first unused color; distinct colors mean one ball per color still holds.
- `labeler.html:62, 85`: generate the ball legend and key help from the list (or list all 9).
- `training/build_dataset.py:39`: read `COLOR_CLASSES` from the same JSON, so frames with the new colors aren't skipped (:171-175). Add a flag (default on) to drop classes with zero boxes in the dataset, so a retrain on today's data still gives the same 4 classes in the same order.
- **Labeling rule** (record in `training/README.md` and SPEC 7.0): a **plain** ball is labeled with its own color. An **unlit LED** ball stays `unknown`, so E1 is unchanged. Plain clips are known by their shot letter (N), so boxes need no lit/plain flag.
- Tests:
  - `labels.test.ts`: parse a new color, reject an unlisted name.
  - `boxEdit.test.ts`: `nextBallId` goes on past blue to the new colors.
  - `modelBallIds` with an unknown name still maps to `unknown`.
- Docs: `training/README.md` class table and labeling keys, `docs/recording-fixtures.md` the shot rows M1–M5 (below), and SPEC M7 header + 7.0.
- Done when: test/lint/build pass, and the user labels a plain 4/5-ball clip in `http://localhost:5173/labeler.html` with keys 5–7. Then run the code-reviewer on 7.0.

### 7.1 Ball-count setting (pure + UI)

- `src/game/settings.ts`: add `ballCount: 3 | 4 | 5` (default 3), bump `settingsVersion` to 3 (no reset list change), parse/clamp; test in `settings.test.ts`.
- `index.html` Practice group: 3/4/5 selector; wire in `main.ts` (`currentSettings`, `persistSoon`, as `colorSearch` does at :307-312).
- `TrackManager`: new option `expectedBalls`. When active+held tracks ≥ N, births need a higher score (e.g. `minBirthScore + 0.15`) — a soft cap that rejects spurious tracks without blocking a re-acquire. No hard kill.
- HUD: "4/5 tracked"; turn the line amber if active tracks ≠ N for > 2 s while juggling.
- Metronome: `maxBpm` 300 → 420 and the halving threshold in `bpmFromApexes` scales with ball count (5-ball ≈ 6–7 throws/s). Fix the comment.
- Done when: unit tests pass; setting persists; HUD shows count.

### 7.2 Synthetic N-ball, any pattern (`test/synth/`) — built; see SPEC 7.2

- `cascade.ts` → generalize: `balls` 3–5 any parity, `crossing: boolean` per throw (cascade = cross, fountain = same-hand; sync option throws both hands together), apex x offset by side so peaks fall left/right of center (fixes "all synthetic peaks go right").
- Keep the apex in frame for 5 balls by deriving throw height from `beatSec`/frame (or lower `gPxPerS2` default for tests).
- 5+ colors in `defaultColors`; an `allUnknown` observe option to simulate plain balls (no class, low saturation).
- Tests: TrackManager keeps N stable IDs with 30% drops for 4 fountain, 4 sync, 5 cascade; PeakDetector recall/error; `pipeline.test.ts` hits on both sides; tracker ms < 3 ms at 5 balls (SPEC 2.5 budget).
- Done when: those pass, including with all-`unknown` classes (motion-only identity).

### 7.3 Data-driven color classes + tracker identity for N balls

- **Done (found in 7.2):** a straight-up throw is slow around its apex, and one missed detection there made `TrackManager` treat the track as held (dormant), so fountain and sync apexes were lost with dropped detections. A track that was rising fast a moment ago is at an apex, not at rest; see SPEC 7.3 for the numbers and the live regression.
- **Crossing patterns:** the real test clip `M1_plain_4b_552_02` is the siteswap 552 (a 4-ball drill for 5 balls), the training clips are fountains. `test/synth/siteswap.ts` now makes such patterns. Remaining weak spot: a ball is sometimes lost and re-born under a new ID (5 5 5 5 0 most).
- **Done:** the class list is `src/detect/ballClasses.json` (via `src/detect/ballClasses.ts`), not each model's `names`; `identityClasses` = all but `unknown`; `isBallClass`, the `idStability` and `detectionEval` label maps and the box colors follow it. On `_05` it lifted peak recall from 72-74% to 81-89% (the purple ball was thrown away before tracking). See SPEC 7.3.
- Several parked IDs per class: **not done**, not needed with distinct colors (SPEC 7.3 says why).
- Motion-only identity hardening: waits for a real clip (SPEC 7.3).
- Color search stays LED-only: disable `roiRequests` for tracks whose class is unlit/`unknown`.

### 7.4 Fixtures and baseline (user records; I measure)

- Shot list in `docs/recording-fixtures.md` and `fixtures-private/README.md` (next letter **M**):
  M1 4 plain (recorded), M2 5 plain, M3 3 plain; the type and count are in the name (`20261207_M1_plain_4b_01.mp4`); 45–60 s each; one of each kind to `fixtures-private/test/`. **M4 (4 LED) and M5 (5 LED) are moved to SPEC "Later" (2026-12-09, user decision).**
- Mark peaks (3.7 tool) on the test clips.
- Baseline with today's model: `npm run live:round -- <clip> --eval both --runs 3`; record peaks recall/error, detection recall per clip in SPEC.

### 7.5 Detector retrain for new LED colors + plain balls (branch)

- Classes: red, green, blue, unknown, purple, white, lightblue (from `ballClasses.json`).
- **Plain balls: label by their hue class** (a plain red ball is `red`), with unlit LEDs staying `unknown`. Reason: distinct plain colors then also give identity and the class gate. Fallback if this hurts LED precision in eval: one extra `plain` class (motion-only identity). Record the choice in SPEC (§10 open question until measured).
- Label the M-shot train clips in `labeler.html`; `build_dataset.py`, `train.py`, `export.py` → `ball-416/320` v-next; compare against current model on all test clips (no regression on A1/G3/K1/L2/J1).
- Model weights/datasets stay AGPL-compatible; DEPLOYMENT.md updated for new model files.

### 7.6 Acceptance for 4/5 balls

- Extend SPEC §9: stable IDs ≥ 95% flight frames, peak error ≤ 1 ball diameter, ≥ 50 fps — on the M1/M2 (plain) clips (the M4/M5 LED clips follow later). The `eval:tracks` one-ID metric is valid for balls of distinct colors; with repeated hue classes report it as n/a.
- Regression: 3-ball clips (L2, K1, J1, G3, A1) means across ≥ 3 live:round runs, not worse than before M7.
- Final: one live camera check per ball count (laptop plugged in, non-Silent plan).

## Verification

- `npm run test`, `npm run lint`, `npm run build` each step.
- Synthetic: new 4/5-ball and plain tests in `src/track/*.test.ts`, `src/game/pipeline.test.ts`.
- Fixtures: `npm run live:round -- fixtures-private/test/<clip>.mp4 --eval both --runs 3` (dev server running) on the M-shot clips and the five 3-ball peak-marked clips; compare means before/after.
- `npm run eval:tracks` on saved logs for ID stability.
