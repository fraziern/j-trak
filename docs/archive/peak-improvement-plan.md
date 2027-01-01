# Peak detection improvement plan (from the L2 tests)

Status: **archived 2027-01-01; the work is done** (written 2026-12-07). The outcome is in [web/SPEC.md](../../web/SPEC.md) step 3.9.

## Why

Peak recall on `20261206_L2_lights-dim_01` (50 marks over 3.0–17.3 s, ball 76 px) is well below the lights-on clips. L2 is an indoor clip (user decision, 2026-12-07), so under SPEC D14 (indoor performance comes first) it counts as a regression to fix, not an outlier.

| Run                                             | Matched of 50 | Extra   | Mean error (diameters) |
| ----------------------------------------------- | ------------- | ------- | ---------------------- |
| Live, first log (with stutters)                 | 32            | 1       | 0.19                   |
| Live, second log (stutters mostly gone)         | 37            | 0       | 0.14                   |
| Headless, published `ball-416`, 3 runs          | 42, 41, 38    | 1, 2, 0 | 0.12, 0.17, 0.09       |
| Headless, L1 trial `ball-416`, 2 runs           | 44, 40        | 0, 1    | 0.16, 0.14             |
| K1 indoor, lights on (SPEC 3.9, for comparison) | 50            | –       | –                      |

Position error is fine; the gap is missed peaks. The same setup varies by up to 4 peaks between runs, so single runs cannot judge a change.

## What the L2 logs show

- **Not the detector.** `eval:detections` at `--rate 0.25` (all 50 labeled frames covered): 149 of 149 balls found with both the published and the L1 model, one false box (4.70 s at 833, 788, both models), color right on 99.3%, median center error 1.5–1.7 px. A detector box is near every missed apex.
- **Not the model.** The L1 retrain gives 42 of 50 on average (2 runs) against about 40 (3 runs) for the published model; the ranges overlap (40–44 against 38–42). No reason to change the default for L2.
- **Not the stalls.** In the second live log the nine frame gaps over 30 ms are all at 33.3–34.4 s (the end of the clip). None are near a missed mark.
- **The ball is tracked at the apex.** At the 14 missed marks of the second live log, a track sits within a median of 8 px of the mark, but no peak is reported.
- **Detector restarts differ, blob restarts do not.** In the 0.5 s before the apex, missed throws have 2.4 detector-caused filter restarts against 0.9 on found throws. Blob (color-search) restarts are high on both (about 4.1 and 3.6 per throw). These counts take the track nearest the mark at the apex; if its ID changed shortly before, they may belong to the wrong track.
- **Marks missed repeatedly** (four headless runs, both models): 6.17 s in all four; 4.45 and 4.72 s in three; 3.87, 5.30, 7.63, 16.38 and 16.67 s in two. Study these first.
- **Same family as the J1 finding in SPEC 3.9.** There the track was repeatedly restarted off the ball, and turning the color search off took J1 from 35 to 47 of 50 (with the J1 model).

**Hypothesis (not verified):** `PeakDetector.bestFit` (`src/track/peakDetector.ts`) starts every fit window at the trail's last restart gap. Found throws also have several restarts, so a restart in itself is not the cause; the likely cause is a restart close to the apex (within about 0.1 s), probably a detector-caused one, which leaves fewer than `minSamples` (6, about 0.1 s at 60 fps) points after the gap, so no peak is reported although the measurements are on the ball.

## Plan

Work on a separate git branch (experiments do not go on `main`). Keep the model fixed at the published `ball-416` in steps 0–3, so a model change and a code change are not mixed. Stop when the acceptance criteria are met.

0. **Baselines on the current build.**
   - `npm run live:round -- <clip> --eval peaks --runs 3` on all five clips with peak marks (L2, K1, J1, G3, A1), published model. Record matched, extra and mean error per run, and the mean and range per clip. These replace the historical single-run numbers (which came from different builds and, for J1, the J1 model: 35 of 50 with it, 17 with the published one).
   - Cadence: compare the headless runs (about 21.6 detector results per second) with the live log (about 18) by replaying the live log, which keeps its own cadence. This says how much of the headless/live gap is cadence.
1. **Confirm the cause with replays, no live play.**
   - Replay the L2 logs with `tools/replayPeaks.ts`, which reproduces live counts exactly.
   - For each mark, found and missed: the time from the last restart (and its cause, detector or blob) to the apex, and how many samples the fit window had. The hypothesis holds if missed throws have a restart much closer to the apex than found ones.
   - Run `live:round` on L2 with the color search off (needs a `--no-color-search` option in `tools/liveRound.ts`, seeding `colorSearch: false`), and record the color-search found rate on L2 against K1 (HUD `color search`, or the blob records in the log).
   - **Branch:** if color search off alone brings L2 to the target, the switch already exists; the work becomes turning it off automatically in dim or washed-out light (SPEC 3.9 names the found rate as a candidate signal). Skip to step 3's acceptance with that change.
2. **Peak detector change, if step 1 supports the hypothesis.**
   - First write a synthetic test in `test/synth/`: a 3-ball cascade with a forced filter restart 0–0.1 s before an apex. It should fail today and guard the change.
   - Let fit windows span restart gaps; the residual limit already rejects a window that crosses a real throw or catch. Watch for an ID swap stitching two balls into one parabola (extra or misplaced peaks).
   - Fallback: fit the raw measurements (detections and blobs) instead of the filtered trail.
   - Check that the time from apex to report still fits the SPEC 3.5 latency budget (now a median of about 8 ms after the apex).
   - Judge by replay on all five clips, then by headless `live:round --runs 3`.
3. **Tracker change, only if step 2 is not enough.**
   - Aim at the restarts near the apex (for example the restart velocity guess).
   - SPEC 3.9 records two earlier attempts that were reverted for no gain (`restartGuess: 'detections'` and `blobRestartNeedsDetection`); start from that table, not from scratch.
   - A replay cannot judge a change to blob handling (its blobs were found around the live track), so judge those headless and then live.
4. **Model.** Done for L2 (see above): the L1 retrain does not change detection or peaks there. Any change of the default model stays a separate decision under D14: no indoor clip may lose accuracy (A2, G1–G3, K1, L2 and newer).

## Acceptance

- **L2: at least 45 of 50 marks matched**, as the mean of at least 2 headless runs, and confirmed by one live run (plugged in, non-Silent power plan).
- **If the final L2 result is below 49 of 50**, add a caveat to the **Known limitations** section of `README.md` (dim light can cost some throws their peak), worded for users and with no development tracking in it.
- Mean error on every clip under 1 diameter and no more than 0.05 diameters above its step 0 baseline.
- No clip worse than its step 0 baseline: mean matched not lower, mean extras no more than 2 above.
- A change to the tracker or peak detector gets a fixture regression before and after (CLAUDE.md), and its unit tests.

## Tools

- `npm run live:round -- <clip> --eval peaks [--runs 3] [--trial]` (headless, full-clip log, `docs/development.md`).
- `npm run eval:peaks -- <log>`; the log's `meta.detector` names the model, backend and GPU that produced it (older logs do not).
- `tools/replayPeaks.ts` with `TRACK_OPTS='{...}'` for tracker options on a saved live log.
- Live checks by the user: Save track log after a play of L2, with the laptop plugged in and on a non-Silent power plan (stutters, SPEC 3.9).

## Results so far (2026-12-07, branch `peak-improvement`)

**Step 0 baselines** (current build, published `ball-416`, headless, 3 runs; matched / extra / mean error in diameters):

| Clip | Matched (mean)    | Extra      | Mean error |
| ---- | ----------------- | ---------- | ---------- |
| L2   | 43, 42, 43 (42.7) | 0, 1, 0    | 0.16-0.21  |
| K1   | 50, 50, 49 (49.7) | 0          | 0.08       |
| J1   | 26, 23, 27 (25.3) | 13, 11, 12 | 0.12-0.26  |
| G3   | 50, 50, 51 (50.3) | 4, 5, 3    | 0.12-0.13  |
| A1   | 47, 47, 47 (47.0) | 0          | 0.08-0.12  |

**Step 1, restart near the apex** (`tools/apexRestarts.ts`, 3 L2 runs, 150 marks): a restart less than 0.1 s before the apex on 64% of missed marks (n=22) against 13% of found ones (n=128). On missed marks it is a detector-caused restart (14 of 15 within 0.15 s), and detector-type restarts in the 0.5 s before the apex average 3.1 against 1.05. On K1 (50 of 50) they average 0.13. The hypothesis holds.

**Step 1, color search off** (`live:round --no-color-search`, 2-3 runs; matched / extra):

| Clip | On (baseline) | Off                                              |
| ---- | ------------- | ------------------------------------------------ |
| L2   | 42.7 / 0.3    | 50, 48, 50 (49.3) / 0, 1, 0, mean error 0.08     |
| K1   | 49.7 / 0      | 50, 50 / 0                                       |
| G3   | 50.3 / 4      | 51, 51 / 4, 5                                    |
| A1   | 47.0 / 0      | 45, 45 / 1                                       |
| J1   | 25.3 / 12     | 29, 26 / 6, 9 (mean error up to 0.33 in one run) |

L2 reaches the target with color search off, but A1 loses 2 matches, so a blanket switch-off is not "no clip worse". Open: turn color search off automatically in dim light, and/or fix the peak detector (step 2) so blobs and restarts stop costing peaks.

**Decision (2026-12-07):** do the peak detector change (step 2) first. **Whatever step 2 achieves, still test option 2 afterwards** (turn color search off automatically in dim or washed-out light): with color search off L2 reached 49.3 of 50 and mean error 0.08, which may beat what the detector change alone gives. Compare the two, and the two combined, on all five clips before deciding what ships.

**Step 2 and option 2, headless, 3 runs each (matched mean / extra mean / mean error):**

| Clip | Baseline (blobs on) | Detector fix, blobs on | Color search off, old code | Fix + color search off |
| ---- | ------------------- | ---------------------- | -------------------------- | ---------------------- |
| L2   | 42.7 / 0.3 / 0.18   | 44.0 / 0.7 / 0.13      | 49.3 / 0.3 / 0.08          | **50 / 0 / 0.08**      |
| K1   | 49.7 / 0 / 0.08     | 49.7 / 0.3 / 0.08      | 50 / 0 / 0.10              | 50 / 2.3 / 0.08        |
| J1   | 25.3 / 12 / 0.17    | 23.7 / 15.7 / 0.18     | 27.5 / 7.5 / 0.26          | 26 / 9 / 0.26          |
| G3   | 50.3 / 4 / 0.12     | 50.7 / 4 / 0.16        | 51 / 4.5 / 0.07            | 50.7 / 4 / 0.08        |
| A1   | 47.0 / 0 / 0.10     | 46.7 / 0.3 / 0.10      | 45 / 1 / 0.07              | 47.3 / 0 / 0.09        |

- The detector fix alone fails (L2 44, under 45; J1 worse). Replay predicted L2 47-49 because it reuses the live blobs, so replay cannot judge this change.
- Color search off alone fails on A1 (-2). Together the two meet the L2 target (50 of 50) and A1 is back to baseline.
- Remaining misses against the acceptance rules: K1 extras +2.3 (limit +2) and J1 mean error +0.09 (limit +0.05; its error is a few large outliers).
