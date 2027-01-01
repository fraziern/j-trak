# CLAUDE.md

Guidance for Claude Code working in this repo. Two apps, equally important: the web app in `web/` and the Android app in `android/`. The product and technical source of truth is each app's own spec, **`web/SPEC.md`** and **`android/SPEC.md`** — read the one for the app you work on before starting any milestone, and update it when a decision changes. In this file, "SPEC.md" without a folder means the spec of the app at hand; D and M numbers are `web/SPEC.md`'s.

## Project

Web and Android apps that track juggling balls from a camera (ML-based, hybrid detector + tracker) and score throw peaks against two symmetrical virtual targets.

## Commands

Web app, from `web/`:

```bash
npm install
npm run dev        # Vite dev server
npm run build      # type-check + production build
npm run test       # Vitest unit tests
npm run lint       # ESLint + Prettier check
```

`npm run lint` also checks the formatting of the Markdown in the whole repo. Android app: Gradle commands, from `android/` (`docs/android.md`).

### Python (`training/`)

Requires **Python 3.10 or newer** (developed and tested on 3.12). Which interpreter to use on this machine is in `CLAUDE.local.md` (uncommitted; without it, any `python` meeting that version); call it directly, e.g. `<python> -m pip install -r training/requirements.txt`, `<python> training/export.py`. Dependencies are listed in `training/requirements.txt`; keep it updated and AGPL-compatible.

## Layout

```
web/                   # the web app: package.json, Vite and TypeScript configs, SPEC.md, DEPLOYMENT.md
  src/
    main.ts            # bootstrap, wiring
    capture/           # camera + video-file sources, frame scheduler
    detect/            # ONNX Runtime Web worker, pre/post-processing, NMS
    track/             # Kalman filter, color ROI refinement, association, track manager
    game/              # pattern box, targets, peak detection, hit evaluation, stats
    ui/                # canvas overlay, HUD, controls, audio feedback
    util/              # geometry, timing, typed events
  test/synth/          # synthetic trajectory generator for public unit tests
  tools/               # Vite plugins, evaluation scripts (they score Android logs too), golden data exporters
android/               # the Android app (Kotlin): its own SPEC.md and DEPLOYMENT.md
shared/                # the single copy of what both apps use: models/, sounds/, ballClasses.json, golden/
fixtures-private/      # GITIGNORED: recorded clips in train/ and test/ (test-only), labels, peak logs, datasets (never commit)
training/              # Python fine-tuning scripts (not shipped)
docs/                  # user guide, development notes; archive/ has finished plans and reports
```

- **`shared/` belongs to both apps.** After a change there, run the checks of both.
- **Paths on the command line** of the web tools may be given from the repo root (`fixtures-private/logs/x.json`), although npm runs in `web/`.

- **Native Android app:** work in `android/` follows **`android/SPEC.md`** (source of truth: milestones N1 to N11, decisions, touch-first UX) and **`android/DEPLOYMENT.md`**, with the same workflow as below (one milestone at a time, update those docs after each step, run the `code-reviewer` agent once per step). The web app is not replaced by it. The Android app leads (user, 2027-01-01): later web app work brings the web app up to its features, so a tracking or scoring change in Kotlin does not wait for the web app, and N11 (parity) is deferred to that work. The Kotlin code in `android/` is not part of `npm run build|test`; `npm run lint` only checks its Markdown.

## Architecture rules

- **Never run inference on the main thread.** Detector lives in a Web Worker; transfer frames as `ImageBitmap`.
- **Keep the pipeline pure where possible.** Tracker, peak detection and hit evaluation are pure TS modules with no DOM access, so they're unit-testable and replayable on fixture videos.
- **Coordinates:** internal math uses *unmirrored* video pixel space. Mirroring is a display-only transform applied in `ui/`. Never mirror data.
- **Time:** use frame presentation timestamps from `requestVideoFrameCallback` (`mediaTime`), not `Date.now()`, for all physics.
- **Peaks are interpolated** from the fitted trajectory (sub-frame), never taken from the raw frame with max height.
- **Targets are always symmetrical** about the pattern box center line; store one target + radius and derive the mirror.
- Keep the detector backend swappable behind a `Detector` interface (pretrained vs fine-tuned model, WebGPU vs WASM).

## Development workflow

- Prefer the **video-file input mode** with clips in `fixtures-private/` for developing and debugging; the live camera is for final checks. Unit tests must not depend on private clips — use `web/test/synth/`.
- **Do not ask the user for a live play and Save track log to measure a tracker, peak-detector or detection change.** `npm run live:round -- <clip.mp4> --eval peaks --runs 3` (needs `npm run dev` running; options in the header of `web/tools/liveRound.ts`, details in `docs/development.md`) plays a fixture clip in headless Chrome, saves the track log to `fixtures-private/logs/` and runs `eval:peaks`; `--eval detections` or `both` scores detections (`--rate 0.25`), `--color-search` turns the color search on, `--trial` uses the trial models. Runs vary by 1-4 peaks, so use at least 3 runs and compare means across all clips with peak marks (L2, K1, J1, G3, A1). `web/tools/replayPeaks.ts` is faster but reuses the live blobs, so it cannot judge blob or color-search changes. Ask for a live camera run only as the final confirmation (laptop plugged in, non-Silent power plan).
- **When you test or evaluate on labeled clips** (`training/evaluate.py`, `eval:detections`, `live:round --eval detections|both`, a retrain's check), **always tell the user if any labeled frame has `unknown` boxes or more than N boxes**, where N is the clip's ball count (the `4b` in `..._M1_plain_4b_01.mp4`; 3 for older clips). Both eval tools print a `label check` line (`web/src/labeler/labelCheck.ts`, `training/label_check.py`); report it every time, and say so when it is clean. Unlit LED balls (E1) are legitimately `unknown`, but still mention them.
- **Android emulator tests run only on GitHub CI** (user, 2026-12-25). Do not start an emulator or run the instrumented tests (`android/app/src/androidTest`) on this PC, and never run them on a real phone: they wipe the app's data. `.github/workflows/android-instrumented.yml` runs them for pull requests, for pushes to `main` that touch `android/`, and by hand on a pushed branch (`gh workflow run android-instrumented.yml --ref <branch>`). Pushing still needs the user's OK. Locally, run `./gradlew check` and compile the tests with `:app:assembleDebugAndroidTest`; say in the report that the emulator tests are left to CI, and check the CI run after a push.
- **Give each Android test build for the phone its own ID and name:** `./gradlew :app:assembleDebug -PjtrakIdSuffix=.<word>`, with a short word for what is being tested (`.sticker` installs as "Sticker J-Trak"). It installs beside the other builds and replaces none of them or their history. Tell the user which name to open, and do not uninstall a build without asking.
- For tracking/hit changes, run the fixture regression and compare peak/hit logs before and after.
- Show perf numbers in the HUD (capture fps, tracker ms, detector ms, detector cadence); don't regress the ≥ 50 fps budget.
- Work milestone by milestone (`web/SPEC.md` §6, `android/SPEC.md` §6). Finish and verify one before starting the next.
- **After each SPEC.md step is complete, update the docs.** `README.md` is for open source users of the app (description, main features, installing, quick start, links); keep development tracking out of it. Feature details and troubleshooting go in `docs/user-guide.md`; status (which milestones and steps are done), contributor setup, the model export and dev tools go in `docs/development.md`. Keep them in sync with what actually works; don't describe planned features as done.
- **Keep `web/DEPLOYMENT.md` and `android/DEPLOYMENT.md` up to date** with instructions for deploying each app. For the web app: build, which files to host, hosting requirements (HTTPS for the camera, any headers WebGPU/WASM need), how the models get there, and AGPL obligations for a hosted instance. Update it in the same commit whenever a step changes any of these.
- **When a SPEC.md step is complete, run the `code-reviewer` agent** (`.claude/agents/code-reviewer.md`) once on all of that step's commits (give it the range, e.g. `git diff <commit before the step>..HEAD`), not after each commit. Commits that aren't part of a step (docs, CLAUDE.md, fixes between steps) are reviewed with the next step. Report its findings to the user, fix real bugs and CLAUDE.md violations in a follow-up commit, and say which findings were skipped and why. Review the fix commit only if it changes code substantially. If the range starts at the repo's first commit, there is no parent, so tell the agent to review from the empty tree instead.
- **When a review is done and you're about to go idle, restate the next steps in full**, not a one-line summary: what the user should do next, in order, with the exact files and paths (e.g. `fixtures-private/<clip>.mp4`), URLs (e.g. `http://localhost:5173/labeler.html`), commands, menu choices and what to look for or report back. Also say what you'll do once they've done it. The review back-and-forth pushes earlier instructions out of view, so don't rely on them.
- When a SPEC.md open question blocks work, ask rather than guess; if you must pick, choose the SPEC default and note it in SPEC.md.

## Working in parallel

Several agents work on this repo at the same time, each in its own git worktree, and they will merge and push.

- **One task, one branch, one worktree.** Run `git worktree list` first. Never edit, stash, reset or switch branches in a worktree that is not yours.
- **Stage files by name**, never `git add -A` or `git commit -a`. Leave changes you did not make alone.
- **Merge or push only when the user asks.** Before either: `git fetch`, merge the target branch into yours, rerun the tests, then merge. One agent merges at a time; if the target moved meanwhile, start again from `git fetch`.
- **Never force-push, and never rebase a branch that is pushed or that another worktree uses.** If a push is rejected, fetch and integrate.
- **On a conflict, keep what both sides meant**; ask the user when they contradict. `android/SPEC.md`, `docs/android.md`, `android/LIVE-TESTS.md` and `LiveScreen.kt` change often, so keep edits there small.
- **Ports are shared.** Expect port 5173 to be taken.
- Gitignored files are not in a new worktree: copy `CLAUDE.local.md` and `android/local.properties`, and run `npm install` in `web/`.

## Conventions

- TypeScript `strict`; no `any` in `track/` or `game/`.
- No UI framework for MVP — vanilla TS + Canvas 2D.
- Small, focused modules; name units in variables (`radiusPx`, `gPxPerS2`, `tSec`).
- **US English everywhere**: code, comments, UI text, docs and commit messages (e.g. "color", "center", "labeler", "license", "normalize", "gray", not "colour", "centre", "labeller", "licence", "normalise", "grey"). Names we don't control (third-party APIs, options, quoted text) stay as they are.
- The project is **AGPL-3.0** (it uses Ultralytics YOLO). Dependencies must be AGPL-compatible (MIT/Apache/BSD/LGPL/GPL-3.0/AGPL-3.0); flag anything proprietary, non-commercial, or GPL-2.0-only before adding it — this includes model weights and datasets.
- Keep source and fine-tuned weights publishable: no secrets, private data, or unlicensed footage in the repo.
- Privacy: no network calls with video or frames. Everything stays on-device.
