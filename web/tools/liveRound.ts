/**
 * Dev tool: plays fixture clips in headless Chrome with no one at the keyboard and leaves a track
 * log in fixtures-private/logs/ (the app's `?autolog`, stored by the dev server). Needs
 * `npm run dev` running.
 *
 *   npm run live:round -- <clip.mp4> [more clips] [--runs 3] [--practice 15] [--score]
 *                         [--round [--sec 30]] [--settings file.json] [--url http://localhost:5173]
 *                         [--warmup 6] [--eval peaks|detections|both] [--rate 0.25] [--trial]
 *                         [--color-search] [--opts '{"fullBirthBoost":0.15}'] [--balls N]
 *
 * Default (a full-clip log, e.g. to measure peak and ball recall on a labeled clip): the clip plays
 * for `--practice` seconds (default 15), the script clicks Suggest targets (it
 * retries while there are too few throws), then the app is reloaded with that setup and the clip
 * plays from the start to its end with no round, with the tracking zone on as in one (`?idlezone`;
 * the app has it off between rounds). The log covers that whole pass. So the first
 * seconds of the clip must have juggling in them.
 * - `--round`: instead of the second pass, press Start and run one timed round of `--sec` seconds
 *   (default 30; only the app's lengths: 30, 60, 90, 120 or 180) in the same page; the log holds
 *   the practice throws and the round. The clip must be at least warmup + practice + 5 + round
 *   seconds long.
 * - `--settings` skips Suggest targets and uses a saved setup (pattern box and targets): the text
 *   of the `juggle-targets.settings` entry in the app's localStorage, saved to a file.
 * - `--eval peaks|detections|both` runs `npm run eval:peaks` (needs peak marks for the clip) and/or
 *   `npm run eval:detections` (needs labels) on each log afterwards; `--score` is `--eval peaks`.
 * - `--trial` runs the models last trained (fixtures-private/models/, the app's `?trialmodels`)
 *   instead of the published ones; the log's meta says which ran, and the eval prints it.
 * - `--opts <json>` sets the app's dev tracker options (`?opts=`), to compare a setting on a clip.
 * - `--color-search` seeds the Color search setting on (it is off by default, SPEC 3.9).
 * - The app's Balls setting is the clip name's `4b` (3 for older clips); `--balls N` overrides it.
 * - `--rate 0.25` plays the full pass slower (not the practice), so the detector, which skips
 *   frames when the clip runs at full speed, sees nearly every frame: use it for detection recall.
 *   The tracker then runs under easier conditions than live, so do not use it for peak scores.
 * - Clips are names in fixtures-private/ (train/ or test/).
 * - The page's console errors and warnings are printed (`page error: ...`): a detector that fails
 *   to start or stops leaves a run with no detections, and this says why.
 * Live-camera rounds need a person: use the app with `?autolog`, which stores the log
 * the same way when each round ends.
 */
import { spawn, spawnSync } from 'node:child_process';
import { existsSync, mkdtempSync, readFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import path from 'node:path';
import { parseArgs } from 'node:util';
import { drillLengthsSec } from '../src/game/drill.ts';
import { ballCountOfClip } from '../src/labeler/labelCheck.ts';
import { argPath } from './repoPaths.ts';

// An unknown option, or one without its value, is an error: a typo must not run with the defaults.
const { values: opt, positionals: clips } = parseArgs({
  args: process.argv.slice(2).filter((a) => a !== '--'),
  allowPositionals: true,
  options: {
    runs: { type: 'string', default: '1' },
    practice: { type: 'string', default: '15' },
    warmup: { type: 'string', default: '6' },
    url: { type: 'string', default: 'http://localhost:5173' },
    rate: { type: 'string', default: '1' },
    sec: { type: 'string' },
    settings: { type: 'string' },
    eval: { type: 'string' },
    opts: { type: 'string' },
    balls: { type: 'string' },
    score: { type: 'boolean', default: false },
    round: { type: 'boolean', default: false },
    trial: { type: 'boolean', default: false },
    'color-search': { type: 'boolean', default: false },
  },
});
if (clips.length === 0)
  throw new Error('usage: liveRound.ts <clip.mp4> [...] [--runs N] [--sec S]');
const runs = Number(opt.runs);
const baseUrl = opt.url;
const warmupSec = Number(opt.warmup);
const practiceSec = Number(opt.practice);
const evalKind = opt.eval ?? (opt.score ? 'peaks' : undefined);
const evals =
  evalKind === 'both' ? ['peaks', 'detections'] : evalKind === undefined ? [] : [evalKind];
const rate = Number(opt.rate);
if (evals.some((e) => e !== 'peaks' && e !== 'detections') || !(rate > 0 && rate <= 1))
  throw new Error('--eval peaks|detections|both, --rate 0 < r <= 1');
const roundMode = opt.round;
const settingsFile = opt.settings === undefined ? undefined : argPath(opt.settings);
// Without a saved setup, Suggest targets makes one from the first throws.
let settings: Record<string, unknown> = { version: 2 };
if (settingsFile !== undefined) {
  if (!existsSync(settingsFile)) throw new Error(`No settings file ${settingsFile}`);
  settings = JSON.parse(readFileSync(settingsFile, 'utf8')) as Record<string, unknown>;
}
const useSuggest = settingsFile === undefined;
settings.source = 'file';
if (opt['color-search']) settings.colorSearch = true;
settings.drillSec = Number(opt.sec ?? settings.drillSec ?? 30);
const roundSec = Number(settings.drillSec);
// The app plays its default length instead of one it does not offer, so the wait would be wrong.
if (!drillLengthsSec.includes(roundSec))
  throw new Error(
    `The app has no ${String(opt.sec ?? roundSec)} s round: use ${drillLengthsSec.filter((s) => s > 0).join(', ')}`,
  );
if (roundMode && !(roundSec > 0)) throw new Error('The round length is 0 (untimed): pass --sec 30');

const port = 9555;
const chrome = spawn(
  process.env.CHROME_PATH ?? 'C:/Program Files/Google/Chrome/Application/chrome.exe',
  [
    `--remote-debugging-port=${String(port)}`,
    `--user-data-dir=${mkdtempSync(path.join(tmpdir(), 'liveround-'))}`,
    '--headless=new',
    '--autoplay-policy=no-user-gesture-required',
    '--enable-gpu',
    '--ignore-gpu-blocklist',
    '--enable-unsafe-webgpu',
    '--enable-features=Vulkan',
    '--window-size=1280,800',
    'about:blank',
  ],
  { stdio: 'ignore' },
);
const sleep = (ms: number): Promise<void> => new Promise((r) => setTimeout(r, ms));
interface Target {
  type: string;
  webSocketDebuggerUrl: string;
}
let targets: Target[] = [];
for (let i = 0; i < 50 && targets.length === 0; i++) {
  try {
    targets = (await (await fetch(`http://127.0.0.1:${String(port)}/json`)).json()) as Target[];
  } catch {
    await sleep(200);
  }
}
const page = targets.find((t) => t.type === 'page');
if (page === undefined) throw new Error('Chrome did not start');
const ws = new WebSocket(page.webSocketDebuggerUrl);
await new Promise((r) => (ws.onopen = r));
let nextId = 0;
const pending = new Map<number, (m: Record<string, unknown>) => void>();
ws.onmessage = (m) => {
  const d = JSON.parse(String(m.data)) as Record<string, unknown>;
  if (typeof d.id === 'number') pending.get(d.id)?.(d);
  else if (d.method === 'Runtime.exceptionThrown') {
    const x = (d.params as { exceptionDetails: { text: string } }).exceptionDetails;
    console.log('  page exception:', x.text);
  } else if (d.method === 'Runtime.consoleAPICalled') {
    // The app reports a detector that failed to start or stopped (e.g. a lost WebGPU device)
    // with console.error/warn and carries on without it, so a run can end with no detections.
    const p = d.params as { type: string; args: { value?: unknown; description?: string }[] };
    if (p.type === 'error' || p.type === 'warning') {
      const text = p.args.map((a) => a.description ?? String(a.value)).join(' ');
      console.log(`  page ${p.type}: ${text.split('\n').slice(0, 3).join(' | ')}`);
    }
  }
};
const send = (method: string, params: object = {}): Promise<Record<string, unknown>> =>
  new Promise((r) => {
    const id = ++nextId;
    pending.set(id, r);
    ws.send(JSON.stringify({ id, method, params }));
  });
const evaluate = async (expression: string): Promise<unknown> => {
  const r = (await send('Runtime.evaluate', {
    expression,
    returnByValue: true,
    awaitPromise: true,
  })) as { result?: { result?: { value?: unknown } } };
  return r.result?.result?.value;
};
await send('Runtime.enable');
await send('Page.enable');
/** The saved setup the next page load starts with. */
let seedId: string | null = null;
async function seedSettings(text: string): Promise<void> {
  if (seedId !== null)
    await send('Page.removeScriptToEvaluateOnNewDocument', { identifier: seedId });
  const r = (await send('Page.addScriptToEvaluateOnNewDocument', {
    source: `localStorage.setItem('juggle-targets.settings', ${JSON.stringify(text)});`,
  })) as { result?: { identifier?: string } };
  seedId = r.result?.identifier ?? null;
}

/** Loads the clip in the app (with ?autolog), plays it, and returns its duration, or null. */
async function openAndPlay(
  clip: string,
  playbackRate = 1,
): Promise<{ duration: number; loop: boolean } | null> {
  const url = `${baseUrl}/?clip=${encodeURIComponent(`/fixtures-private/${clip}`)}&autolog${opt.trial ? '&trialmodels' : ''}${opt.opts === undefined ? '' : `&opts=${encodeURIComponent(opt.opts)}`}${roundMode ? '' : '&idlezone'}`;
  await send('Page.navigate', { url });
  await sleep(warmupSec * 1000);
  const state = (await evaluate(`(() => { const v = window.__juggleVideo();
    return v ? JSON.stringify({ duration: v.duration, loop: v.loop }) : null })()`)) as
    string | null;
  if (state === null) return null;
  await evaluate(`window.__juggleVideo().playbackRate = ${String(playbackRate)}`);
  await evaluate(`window.__juggleVideo().play()`);
  return JSON.parse(state) as { duration: number; loop: boolean };
}

const saved: string[] = [];
let failed = 0;
for (const clip of clips) {
  for (let run = 1; run <= runs; run++) {
    const label = `${clip} run ${String(run)}/${String(runs)}`;
    const record = (result: string): void => {
      if (result.startsWith('saved:')) {
        console.log(`${label}: ${result.slice(6)}`);
        saved.push(path.join('fixtures-private', result.slice(6)));
      } else {
        console.log(`${label}: ${result === '' ? 'no log was saved' : result}`);
        failed++;
      }
    };
    // The ball count is the clip name's `4b` (3 for older clips), or --balls.
    settings.ballCount = opt.balls === undefined ? ballCountOfClip(clip) : Number(opt.balls);
    await seedSettings(JSON.stringify(settings));
    const info = await openAndPlay(clip, useSuggest || roundMode ? 1 : rate);
    if (info === null) {
      console.log(`${label}: no video element (is the dev server running, and the clip there?)`);
      failed++;
      continue;
    }
    let setupText: string | null = null;
    if (useSuggest) {
      await sleep(practiceSec * 1000);
      let status = '';
      for (let attempt = 0; attempt < 6 && !status.startsWith('Targets set'); attempt++) {
        if (attempt > 0) await sleep(3000); // more throws are coming
        await evaluate(`document.getElementById('suggest-button').click()`);
        await sleep(200);
        status = String(await evaluate(`document.getElementById('setup-status').textContent`));
      }
      if (!status.startsWith('Targets set')) {
        console.log(`${label}: Suggest targets failed: ${status}`);
        failed++;
        continue;
      }
      console.log(`  ${status}`);
      await sleep(1500); // the setup is saved a moment after it changes
      setupText = String(await evaluate(`localStorage.getItem('juggle-targets.settings')`));
    }

    if (roundMode) {
      if (
        !info.loop &&
        info.duration < roundSec + 8 + warmupSec + (useSuggest ? practiceSec + 10 : 0)
      )
        console.log(`  warning: ${clip} is ${info.duration.toFixed(0)} s, short for this round`);
      await evaluate(`document.getElementById('start-button').click()`);
      const deadline = Date.now() + (roundSec + 5 + 30) * 1000;
      let result = '';
      while (Date.now() < deadline && result === '') {
        await sleep(1000);
        result = ((await evaluate('document.body.dataset.autolog ?? ""')) as string) || '';
      }
      record(
        result === '' ? 'the round did not finish (is a pattern box in the settings?)' : result,
      );
      continue;
    }

    // The whole clip, from a fresh page with the setup in place (no Suggest targets, no round).
    if (setupText !== null) {
      await seedSettings(setupText);
      if ((await openAndPlay(clip, rate)) === null) {
        console.log(`${label}: no video element on the second load`);
        failed++;
        continue;
      }
    }
    const deadline = Date.now() + (info.duration / rate + 60) * 1000;
    while (Date.now() < deadline) {
      if ((await evaluate(`window.__juggleVideo().ended`)) === true) break;
      await sleep(1000);
    }
    await sleep(1500); // the last frames are still being processed
    record(String(await evaluate(`window.__juggleSaveLog()`)));
  }
}
chrome.kill();
for (const log of saved) {
  for (const kind of evals) {
    console.log(`
== ${kind}: ${log}`);
    spawnSync('npm', ['run', `eval:${kind}`, '--', log], { stdio: 'inherit', shell: true });
  }
}
process.exit(failed === 0 ? 0 : 1);
