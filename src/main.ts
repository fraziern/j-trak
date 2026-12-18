import { CameraSource } from './capture/cameraSource';
import { FrameScheduler } from './capture/frameScheduler';
import { LoadSupersededError, type FrameSource, type VideoInfo } from './capture/frameSource';
import { FrameStats } from './capture/frameStats';
import { RoiClient } from './capture/roiClient';
import { VideoFileSource } from './capture/videoFileSource';
import { identityClassIds } from './detect/ballClasses';
import { WorkerDetector } from './detect/workerDetector';
import { DetectionController } from './ui/detectionController';
import { detectorModels, trialModels } from './detect/models';
import { drawDetections } from './ui/detectionOverlay';
import { drawTracks } from './ui/trackOverlay';
import {
  bpmFromApexes,
  clampBpm,
  maxThrowsKept,
  classifyTempo,
  rollingTempo,
  type TempoClass,
} from './game/metronome';
import { ArcadeTracker } from './game/arcade';
import {
  BallColorCounter,
  BallCountWatch,
  ballCountText,
  isBallCount,
  parseBallCount,
  type BallCount,
} from './game/ballCount';
import { dropSec } from './game/drop';
import { ArcadePopups } from './ui/arcadePopups';
import { SoundPack } from './ui/soundPack';
import { Metronome } from './ui/metronome';
import { drawFeedbackTrails } from './ui/feedbackTrail';
import { drawThrowArcs } from './ui/throwArcs';
import { ArcStore, buildArc } from './game/throwArcs';
import { trailStyleLabels, trailStyles, type TrailStyle } from './game/trailShape';
import { PatternBoxEditor, type PatternBox } from './game/patternBox';
import { settingsVersion, type Settings, type SourceKind } from './game/settings';
import { loadSettings, saveSettings } from './ui/settingsStore';
import { PatternBoxInput } from './ui/patternBoxInput';
import { drawPatternBox, drawTrackingZone } from './ui/patternBoxOverlay';
import { activeZone, detectionsInZone, inZone, parseZoneParam } from './game/trackingZone';
import {
  TargetEditor,
  maxRadiusFrac,
  minRadiusFrac,
  scalePair,
  type TargetPair,
} from './game/targets';
import { isRoundMode, sniperScaleAt, sniperShrinkSec, type RoundMode } from './game/roundMode';
import { TargetInput } from './ui/targetInput';
import { drawTargets } from './ui/targetOverlay';
import { PeakDetector, peakOptionsForFrame, type Peak } from './track/peakDetector';
import { evaluatePeak, type HitResult } from './game/hits';
import {
  AutoCorrector,
  isWorthMoving,
  rebuildRun,
  translatePair,
  type RunPeak,
  type Shift,
} from './game/autoCorrect';
import { FeedbackLog } from './game/feedback';
import {
  ApexMarks,
  Countdown,
  clampFadeSec,
  minMarksForSuggestion,
  autoBox,
  suggestSetup,
} from './game/practice';
import { drillLabel, drillLengthsSec, formatClock, parseDrillSec } from './game/drill';
import {
  addRecord,
  maxRecords,
  type RoundRecord,
  editRound,
  parsePattern,
  patternsOf,
} from './game/history';
import { analyzeRound } from './game/roundAnalysis';
import { RoundTimeline, roundThrow, type RoundThrow } from './game/roundLog';
import { Dashboard } from './ui/dashboard/dashboardView';
import { captureStill, type Still } from './ui/stillCapture';
import { ChromeReveal } from './ui/chromeReveal';
import { Toast } from './ui/toast';
import { drawApexMarks, drawCountdown } from './ui/practiceOverlay';
import { AudioFeedback } from './ui/audioFeedback';
import { drawFeedback } from './ui/feedbackOverlay';
import { clearLegacyHistory, loadHistory, saveHistory } from './ui/historyStore';
import { RoundStore, requestPersistence, storageStatus } from './ui/roundStore';
import {
  parseExport,
  serializeExport,
  type RoundDetail,
  type StoredRound,
} from './game/roundDetail';
import { registerOfflineSupport } from './ui/offline';
import { renderHistory } from './ui/historyView';
import { siteswapBalls } from './game/siteswap';
import {
  addBonus,
  addResult,
  emptyStats,
  isScoreMode,
  summarize,
  type ScoreMode,
  type StatsSummary,
} from './game/stats';
import { formatRows, scoreboardText, screenSide, statsRows } from './ui/statsPanel';
import { downloadTextFile } from './ui/downloadFile';
import { TrackLog, type LogRecord } from './track/trackLog';
import { LiveErrorMeter } from './track/liveError';
import {
  TrackManager,
  trackerOptionsForFrame,
  type TrackManagerOptions,
} from './track/trackManager';
import appVersion from 'virtual:git-version';
import { Hud } from './ui/hud';
import { Ema } from './util/ema';
import { PlaybackControls } from './ui/playbackControls';
import { VideoCanvas } from './ui/videoCanvas';

function byId<T extends HTMLElement>(id: string, type: new () => T): T {
  const el = document.getElementById(id);
  if (!(el instanceof type)) throw new Error(`Missing #${id}`);
  return el;
}

const stage = byId('stage', HTMLElement);
const stageMessage = byId('stage-message', HTMLElement);
const stageMessageText = byId('stage-message-text', HTMLParagraphElement);
const transport = byId('transport', HTMLElement);
transport.hidden = true; // only a clip has a playback bar
const canvas = byId('video-canvas', HTMLCanvasElement);
const fileInput = byId('file-input', HTMLInputElement);
const clipButton = byId('clip-button', HTMLButtonElement);
const cameraButton = byId('camera-button', HTMLButtonElement);
const mirrorToggle = byId('mirror-toggle', HTMLInputElement);
/** The setup saved by the last session (SPEC 5.1). */
const saved = loadSettings();
mirrorToggle.checked = saved.mirror;
/** The source of the last activation, or the saved one until something is chosen. */
let lastSourceKind: SourceKind | null = saved.source;
/** Declared here, before anything that can call `persistSoon` (enabling an editor fires `onChange`). */
let persistTimer: ReturnType<typeof setTimeout> | null = null;

const fileSource = new VideoFileSource();
const cameraSource = new CameraSource();
const videoCanvas = new VideoCanvas(canvas);
const controls = new PlaybackControls({
  playButton: byId('play-button', HTMLButtonElement),
  seekSlider: byId('seek-slider', HTMLInputElement),
  timeLabel: byId('time-label', HTMLSpanElement),
  rateSelect: byId('rate-select', HTMLSelectElement),
});
const scheduler = new FrameScheduler();
controls.onScrubChange = (scrubbing) => {
  if (scrubbing) scheduler.beginSeekGesture();
  else scheduler.endSeekGesture();
};
const frameStats = new FrameStats();
/** What the tracker saw and decided, for the "Save track log" button (SPEC 2.8). */
const trackLog = new TrackLog();
/** The frame on screen, so detector and color-search results can say when they arrived. */
let lastFrameSec = 0;

/**
 * Stalls of the main thread go in the track log as notes, with what Chrome says ran (long
 * animation frames name the scripts), so a stutter in a saved log can be traced to its cause.
 */
if (typeof PerformanceObserver !== 'undefined') {
  interface LoafEntry extends PerformanceEntry {
    blockingDuration?: number;
    scripts?: { sourceFunctionName?: string; sourceURL?: string; duration: number }[];
  }
  try {
    new PerformanceObserver((list) => {
      for (const entry of list.getEntries() as LoafEntry[]) {
        const top = [...(entry.scripts ?? [])].sort((a, b) => b.duration - a.duration)[0];
        const where =
          top === undefined
            ? ''
            : ` ${top.sourceFunctionName ?? ''} ${(top.sourceURL ?? '').split('/').pop() ?? ''}`;
        trackLog.note(lastFrameSec, `long frame ${entry.duration.toFixed(0)} ms${where}`);
      }
    }).observe({ type: 'long-animation-frame', buffered: false });
  } catch {
    // An older Chrome without long animation frames: no notes.
  }
}
/** How many balls the player juggles (SPEC 7.1); the tracker and Match my throws use it. */
let ballCount: BallCount = saved.ballCount;
const ballCountWatch = new BallCountWatch();
/** The colors the tracker follows during a round: the round's ball count (SPEC 8.3). */
const ballColors = new BallColorCounter();
let tracker = new TrackManager({
  expectedBalls: ballCount,
  onEvent: (e) => {
    trackLog.event(e);
  },
});
let trackerHeightPx = 0;
/** Peaks (SPEC 3.1) are scored against the targets and shown as feedback (3.5). */
let peakDetector = new PeakDetector();
const feedback = new FeedbackLog();
/** The arcs of a round's scored throws, kept on screen when Visible arcs is on (SPEC 8.1). */
const arcStore = new ArcStore();
const audio = new AudioFeedback();
const metronome = new Metronome(audio);
const soundPack = new SoundPack(
  audio,
  import.meta.env.DEV ? new URLSearchParams(location.search).get('sounds') : null, // dev: ?sounds=alt tries public/sounds/alt/ first
);
const arcade = new ArcadeTracker();
const arcadePopups = new ArcadePopups(byId('arcade', HTMLElement), (popup) => {
  soundPack.play(popup.kind);
});
/** The scored throws' apex times this round, for the rolling tempo (SPEC 5.10). */
let throwTimesSec: number[] = [];
const peakLatencyMs = new Ema(0.2);
/** The last scored peak, for the HUD. */
let lastResultText = '–';
/** Peaks in this pass of the clip (reset by a seek, a loop or a new source), by what scoring did with them (HUD `peaks`). */
const peakCounts = { hit: 0, miss: 0, low: 0, off: 0 };
/** Session stats (SPEC 3.6): reset by the button, a new source, and a clip's seek or loop. */
let stats = emptyStats();
/** The scored throws behind `stats`, for the round dashboard (SPEC 5.8); cleared with them. */
let roundThrows: RoundThrow[] = [];
const roundTimeline = new RoundTimeline();
/** Shifts the targets to fit the throws early in a run, once (SPEC 5.9). */
const autoCorrector = new AutoCorrector();
/** The track log's record of each of the run's peaks, to rewrite when they are scored again. */
const runLogRecords = new Map<RunPeak['peak'], LogRecord>();
const statsPanel = byId('stats-panel', HTMLElement);
const statsText = byId('stats-text', HTMLPreElement);
const scoreValue = byId('score-value', HTMLElement);
const scoreSub = byId('score-sub', HTMLElement);
const scoreBreakout = byId('score-breakout', HTMLElement);
let shownScore = 0;
let trailStyle: TrailStyle = saved.trailStyle;
const visibleTrailsToggle = byId('visible-trails-toggle', HTMLInputElement);
visibleTrailsToggle.checked = saved.visibleTrails;
visibleTrailsToggle.addEventListener('change', () => {
  videoCanvas.draw(); // only the drawing: the round's arcs are kept either way, for the dashboard
  persistSoon();
});
const missSoundToggle = byId('miss-sound-toggle', HTMLInputElement);
missSoundToggle.checked = saved.missSound;
missSoundToggle.addEventListener('change', persistSoon);
const trailSelect = byId('trail-select', HTMLSelectElement);
for (const s of trailStyles) trailSelect.add(new Option(trailStyleLabels[s], String(s)));
trailSelect.value = String(trailStyle);
trailSelect.addEventListener('change', () => {
  const v = Number(trailSelect.value);
  trailStyle = trailStyles.find((s) => s === v) ?? 0;
  videoCanvas.draw();
  persistSoon();
});
const scoreModeSelect = byId('score-mode-select', HTMLSelectElement);
scoreModeSelect.value = saved.scoreMode;
const scoreModeNow = (): ScoreMode =>
  isScoreMode(scoreModeSelect.value) ? scoreModeSelect.value : 'points';
scoreModeSelect.addEventListener('change', () => {
  renderStats();
  persistSoon();
});

/** Writes the panel: shown while the targets are, with the sides as they are drawn. */
function renderStats(): void {
  statsPanel.hidden = !targetsToggle.checked;
  const summary = summarize(stats);
  statsText.textContent = formatRows(statsRows(summary, videoCanvas.mirrored));
  // The big score in the corner (SPEC 6.2, 6.4): by the chosen mode, the left/right breakout, then hits and streak.
  const board = scoreboardText(summary, scoreModeNow(), videoCanvas.mirrored);
  scoreValue.textContent = String(board.value);
  scoreBreakout.textContent = board.breakout;
  scoreSub.textContent = board.detail;
  if (board.value > shownScore) {
    scoreValue.classList.remove('pop');
    scoreValue.getBoundingClientRect(); // a layout read, so the animation restarts
    scoreValue.classList.add('pop');
  }
  shownScore = board.value;
}
function resetStats(): void {
  stats = emptyStats();
  roundThrows = [];
  throwTimesSec = [];
  arcade.reset();
  arcadePopups.clear();
  arcStore.clear(); // a new round starts with no trails (SPEC 8.1)
  autoCorrector.clear();
  runLogRecords.clear();
  renderStats();
}
byId('stats-reset', HTMLButtonElement).addEventListener('click', resetStats);
const historyDialog = byId('history-dialog', HTMLElement);
const historyButton = byId('history-button', HTMLButtonElement);
function closeHistory(): void {
  historyDialog.hidden = true;
  historyButton.focus();
}
const historyStorageEl = byId('history-storage', HTMLElement);
/** Fills the history dialog: the rounds, and a line on whether the browser keeps them. */
function showHistory(): void {
  renderHistory(byId('history-body', HTMLElement), history, {
    hasDetail: (r) => detailIds.has(r.endedAtMs),
    open: (r) => {
      void openPastRound(r);
    },
    remove: (r) => {
      const when = new Date(r.endedAtMs).toLocaleString(undefined, {
        dateStyle: 'medium',
        timeStyle: 'short',
      });
      const text =
        r.throws === 0
          ? `The round of ${when} has no throws (probably started by mistake). Delete it?`
          : `Delete the round of ${when}, with its saved dashboard?`;
      if (!window.confirm(text)) return history;
      history = history.filter((h) => h.endedAtMs !== r.endedAtMs);
      detailIds.delete(r.endedAtMs);
      if (roundStore === null) saveHistory(history);
      else {
        void roundStore.remove(r.endedAtMs).catch(() => {
          toast.show('The round could not be deleted from the device');
        });
      }
      return history;
    },
    edit: (r, change) => {
      const edited = editRound(r, change);
      history = history.map((h) => (h.endedAtMs === r.endedAtMs ? edited : h));
      if (roundStore === null) saveHistory(history);
      else {
        void roundStore.putRecord(edited).catch(() => {
          toast.show('The change could not be saved on the device');
        });
      }
      return history;
    },
  });
  void storageStatus().then((text) => {
    historyStorageEl.textContent = text;
  });
}
historyButton.addEventListener('click', () => {
  void historyReady.then(() => {
    showHistory();
    historyDialog.hidden = false;
    byId('history-close', HTMLButtonElement).focus(); // so the keyboard can reach the card
  });
});
byId('history-close', HTMLButtonElement).addEventListener('click', closeHistory);
byId('history-clear', HTMLButtonElement).addEventListener('click', () => {
  if (
    history.length === 0 ||
    !window.confirm('Delete all saved rounds, with their saved dashboards?')
  )
    return;
  history = [];
  detailIds = new Set();
  saveHistory(history);
  clearLegacyHistory();
  void roundStore?.clear().catch(() => {
    toast.show('The saved rounds could not be deleted from the device');
  });
  showHistory(); // nothing left: the card says so, and still offers Import
});
byId('history-export', HTMLButtonElement).addEventListener('click', () => {
  void (async () => {
    try {
      await historyReady;
      const rounds = roundStore
        ? await roundStore.exportAll()
        : history.map((record) => ({ record, detail: null }));
      if (rounds.length === 0) {
        toast.show('No rounds to export yet');
        return;
      }
      const day = new Date().toISOString().slice(0, 10);
      downloadTextFile(`jtrack-history-${day}.json`, serializeExport(rounds), 'application/json');
    } catch {
      toast.show('The history could not be exported');
    }
  })();
});
const historyImportInput = byId('history-import-input', HTMLInputElement);
byId('history-import', HTMLButtonElement).addEventListener('click', () => {
  historyImportInput.click();
});
historyImportInput.addEventListener('change', () => {
  const file = historyImportInput.files?.[0];
  historyImportInput.value = ''; // so the same file can be chosen again
  if (file === undefined) return;
  void (async () => {
    try {
      await historyReady;
      const rounds = parseExport(await file.text());
      if (rounds.length === 0) {
        toast.show('That file has no rounds JTrack can read');
        return;
      }
      const known = new Set(history.map((r) => r.endedAtMs));
      const fresh = rounds.filter((r) => !known.has(r.record.endedAtMs));
      // The newest rounds up to the limit stay: older imports past it are not saved at all.
      const merged = [...history.map((record) => ({ record })), ...fresh]
        .sort((x, y) => x.record.endedAtMs - y.record.endedAtMs)
        .slice(-maxRecords);
      const kept = new Set(merged.map((r) => r.record.endedAtMs));
      const added = fresh.filter((r) => kept.has(r.record.endedAtMs));
      if (roundStore) {
        for (const round of added) await roundStore.put(round);
      }
      history = merged.map((r) => r.record);
      detailIds = new Set(
        [
          ...detailIds,
          ...added.flatMap((r) => (r.detail === null ? [] : [r.record.endedAtMs])),
        ].filter((id) => kept.has(id)),
      );
      if (!roundStore) saveHistory(history);
      showHistory();
      const same = rounds.length - fresh.length;
      toast.show(
        `Imported ${String(added.length)} round${added.length === 1 ? '' : 's'}${same > 0 ? `, ${String(same)} already here` : ''}`,
      );
    } catch {
      toast.show('The rounds could not be imported');
    }
  })();
});
historyDialog.addEventListener('keydown', (e) => {
  if (e.key === 'Escape') closeHistory();
});

function resetPeakCounts(): void {
  peakCounts.hit = peakCounts.miss = peakCounts.low = peakCounts.off = 0;
}
const roiClient = new RoiClient();
/** Dev only: `?opts={"resetRadiusPx":30}` overrides tracker options, to try values on a clip. */
const devTrackerOptions: TrackManagerOptions = import.meta.env.DEV
  ? (JSON.parse(new URLSearchParams(location.search).get('opts') ?? '{}') as TrackManagerOptions)
  : {};
/** Dev only: `?noroi` switches the color search off, to compare the ring error without it. */
const roiEnabled = !(import.meta.env.DEV && new URLSearchParams(location.search).has('noroi'));
/** Dev only: `?zone=off` or `?zone={"side":0.3}` switches off or resizes the tracking zone. */
const zoneMargins = parseZoneParam(
  import.meta.env.DEV ? new URLSearchParams(location.search).get('zone') : null,
);
/** Detector boxes and color blobs kept from the tracker for being outside the zone (HUD `zone`). */
const zoneDropped = { boxes: 0, blobs: 0 };
/** How far the rings drawn were from the detector's balls, a few frames later (SPEC 2.5). */
let ringError = new LiveErrorMeter(50);
/** Main-thread ms per frame spent on tracking: advance, the ROI step and the detector results. */
const trackerMs = new Ema(0.1);
/** Share of the ROI searches that found their ball, and the worker's ms per search. */
const roiHitRate = new Ema(0.1);
const roiWorkerMs = new Ema(0.1);
/** Time spent in `tracker.ingest` since the last frame, added to that frame's tracker ms. */
let ingestMs = 0;
const hud = new Hud(byId('hud', HTMLPreElement));
const toast = new Toast(byId('toast', HTMLElement));
// The tracker HUD is off until switched on (SPEC 6.2): the switch, or the H key.
const hudToggle = byId('hud-toggle', HTMLInputElement);
hudToggle.checked = saved.hudVisible;
hud.setVisible(hudToggle.checked);
hudToggle.addEventListener('change', () => {
  hud.setVisible(hudToggle.checked);
  videoCanvas.draw(); // the tracker trails follow it
  persistSoon();
});
const patternInput = byId('pattern-input', HTMLInputElement);
patternInput.value = saved.pattern;
patternInput.addEventListener('input', persistSoon);
patternInput.addEventListener('change', () => {
  patternInput.value = parsePattern(patternInput.value);
  // A siteswap says how many balls it takes. On `change`, not while typing: "5" is one too.
  const balls = siteswapBalls(patternInput.value);
  if (balls === null || balls === ballCount) return;
  if (isBallCount(balls)) {
    ballCountSelect.value = String(balls);
    ballCountSelect.dispatchEvent(new Event('change'));
    toast.show(`Balls set to ${String(balls)}`);
  } else {
    toast.show(`Balls goes from 3 to 5, so not set for ${patternInput.value} (${String(balls)})`);
  }
});
// Suggests the patterns already in the history, so one pattern is not saved under two spellings.
patternInput.addEventListener('focus', () => {
  byId('pattern-list', HTMLDataListElement).replaceChildren(
    ...patternsOf(history).map((p) => new Option(p)),
  );
});
const ballCountSelect = byId('ball-count-select', HTMLSelectElement);
ballCountSelect.value = String(ballCount);
ballCountSelect.addEventListener('change', () => {
  ballCount = parseBallCount(ballCountSelect.value);
  tracker.setExpectedBalls(ballCount);
  ballCountWatch.reset();
  // A siteswap for another number of balls no longer applies; a pattern's name stays.
  const patternBalls = siteswapBalls(patternInput.value);
  if (patternBalls !== null && patternBalls !== ballCount) patternInput.value = '';
  persistSoon();
});
// The color search refines positions between detections; on washed-out balls it can mislead the
// tracker (J1 clip: 94% of peaks found without it, 70% with), so it can be switched off.
const colorSearchToggle = byId('color-search-toggle', HTMLInputElement);
colorSearchToggle.checked = saved.colorSearch;
colorSearchToggle.addEventListener('change', () => {
  if (!colorSearchToggle.checked) roiClient.cancel(); // its answer would arrive after the switch
  persistSoon();
});
/** Whether this key press is the one-letter shortcut `key`. */
function isShortcut(e: KeyboardEvent, key: string): boolean {
  if (e.key.toLowerCase() !== key || e.ctrlKey || e.metaKey || e.altKey || e.repeat) return false;
  // Not while typing or choosing in a menu (type-ahead "h" picks "Hard").
  const t = e.target;
  if (t instanceof HTMLSelectElement || t instanceof HTMLTextAreaElement) return false;
  if (t instanceof HTMLInputElement && t.type === 'text') return false;
  return !(t instanceof HTMLElement && t.isContentEditable);
}
window.addEventListener('keydown', (e) => {
  if (!isShortcut(e, 'h')) return;
  hudToggle.checked = !hudToggle.checked;
  hud.setVisible(hudToggle.checked);
  videoCanvas.draw();
  persistSoon();
});
new ChromeReveal({
  stage: byId('stage', HTMLElement),
  drawer: byId('settings', HTMLElement),
  transport,
}).start();
const detection = new DetectionController(
  {
    modelSelect: byId('model-select', HTMLSelectElement),
    backendSelect: byId('backend-select', HTMLSelectElement),
    classSelect: byId('class-select', HTMLSelectElement),
  },
  new WorkerDetector(),
  import.meta.env.BASE_URL,
  // Dev only: `?trialmodels` runs the ball models last trained (fixtures-private/models/).
  import.meta.env.DEV && new URLSearchParams(location.search).has('trialmodels')
    ? trialModels(detectorModels)
    : detectorModels,
);

// Main-thread (JS) time spent per frame, incl. HUD writes. GPU work from drawImage is
// asynchronous and not included. Wall clock: perf HUD only, never physics.
const frameCpuMs = new Ema(0.1);

/** The source whose frames are shown (or are being started); null when nothing is. */
let activeSource: FrameSource | null = null;
/** The last clip that finished loading, so switching back from the camera can resume it. */
let loadedClip: VideoInfo | null = null;
/** Listeners on the active source's <video>; aborted when it changes. */
let videoListeners: AbortController | null = null;

/** What the track log is of: the camera, or the clip being played. */
function logName(): string {
  return activeSource === cameraSource ? 'camera' : (loadedClip?.name ?? 'camera');
}

/** The track log so far, as the Save track log button and ?autolog write it. */
function buildTrackLog(): ReturnType<TrackLog['toJSON']> {
  const heightPx = trackerHeightPx;
  zoneForTracker();
  return trackLog.toJSON({
    clip: logName(),
    widthPx: activeSource?.video.videoWidth ?? 0,
    heightPx,
    app: appVersion,
    ...(detection.info === null ? {} : { detector: detection.info }),
    options: heightPx > 0 ? { ...trackerOptionsForFrame(heightPx), ...devTrackerOptions } : {},
  });
}
function logFileName(): string {
  const base = logName()
    .replace(/\.[^.]+$/, '')
    .replace(/[^\w-]+/g, '_');
  return `track-log-${base}-${lastFrameSec.toFixed(1)}s.json`;
}

byId('save-log-button', HTMLButtonElement).addEventListener('click', () => {
  trackLog.note(lastFrameSec, 'saved'); // marks the moment you pressed the button
  downloadTextFile(logFileName(), JSON.stringify(buildTrackLog()));
});

/**
 * Dev only: `?autolog` stores the track log when each round ends, in fixtures-private/logs/ (via
 * the dev server), so rounds can be scored without pressing Save track log. The result is on
 * `document.body.dataset.autolog` (`saved:<file>` or `error:<why>`), for tools/liveRound.ts.
 */
const autoLog = import.meta.env.DEV && new URLSearchParams(location.search).has('autolog');
if (autoLog) {
  // The <video> is not in the page: tools/liveRound.ts reaches it here.
  const hooks = window as unknown as {
    __juggleVideo: () => HTMLVideoElement | null;
    __juggleSaveLog: () => Promise<string>;
  };
  hooks.__juggleVideo = () => activeSource?.video ?? null;
  // The log of a whole clip, saved on request (tools/liveRound.ts, once the clip has ended).
  hooks.__juggleSaveLog = () => saveRoundLog('clip-end');
}
async function saveRoundLog(note = 'round-end'): Promise<string> {
  trackLog.note(lastFrameSec, note);
  // Wall clock in the file name only, so repeated runs of one clip do not overwrite each other.
  const stamp = new Date().toISOString().slice(11, 19).replace(/:/g, '');
  const name = logFileName().replace(/\.json$/, `-${stamp}.json`);
  let result: string;
  try {
    const response = await fetch(`/__rounds/api/log/${encodeURIComponent(name)}`, {
      method: 'PUT',
      headers: { 'x-labeler': '1' },
      body: JSON.stringify(buildTrackLog()),
    });
    result = response.ok ? `saved:logs/${name}` : `error:${String(response.status)}`;
  } catch (err) {
    result = `error:${String(err)}`;
  }
  document.body.dataset.autolog = result;
  return result;
}
videoCanvas.mirrored = mirrorToggle.checked;
mirrorToggle.addEventListener('change', () => {
  videoCanvas.mirrored = mirrorToggle.checked;
  persistSoon();
  renderStats(); // the circles swap sides on screen
});
/** The detector boxes and the tracker's trails and rings are debug drawing: only with the tracker HUD. */
function showTrackerAids(): boolean {
  return hudToggle.checked;
}
videoCanvas.addOverlay((ctx, view) => {
  if (!showTrackerAids()) return;
  drawDetections(ctx, view, detection.detections, detection.currentModel, currentZone());
});
// The feedback trails (SPEC 5.5): their own overlay, for the player; the look is the Trails menu.
videoCanvas.addOverlay((ctx, view) => {
  drawFeedbackTrails(
    ctx,
    view,
    tracker.tracks,
    trailStyle,
    metronomePulseToggle.checked ? metronome.pulse() : 0,
  );
});
// The visible arcs (SPEC 8.1): the arcs of the last few seconds' scored throws, fading, in the throwing hand's color.
videoCanvas.addOverlay((ctx, view) => {
  if (visibleTrailsToggle.checked) drawThrowArcs(ctx, view, arcStore.visible(lastFrameSec));
});
videoCanvas.addOverlay((ctx, view) => {
  if (showTrackerAids()) drawTracks(ctx, view, tracker.tracks);
});
// The pattern box (SPEC 3.2) lives in unmirrored video pixels and outlasts a source switch: a
// frame of another size scales it, and hiding it (the toggle) does not clear it.
const patternBox = new PatternBoxEditor();
const boxToggle = byId('box-toggle', HTMLInputElement);
const boxInput = new PatternBoxInput(canvas, patternBox, () => videoCanvas.mirrored);
boxInput.onChange = () => {
  videoCanvas.draw(); // a paused frame is not redrawn by the frame loop
  persistSoon();
};
// The targets (SPEC 3.3) are derived from the box. One editor owns the pointer at a time: the box
// while "Pattern box" is on, otherwise the targets.
const targets = new TargetEditor(
  () => patternBox.box,
  (box) => {
    patternBox.setBox(box); // a shift-drag moves both targets by moving the box they hang on
  },
);
/** Where the tracker listens (SPEC 5.2b), or null for everywhere. */
function currentZone(): PatternBox | null {
  return zoneWhen(practiceToggle.checked);
}
function zoneWhen(practice: boolean): PatternBox | null {
  return activeZone({
    margins: zoneMargins,
    box: patternBox.box,
    practice,
    targets: targets.circles,
  });
}
/** The zone to filter the tracker's input with, noted in the track log when it changes. */
function zoneForTracker(): PatternBox | null {
  const zone = currentZone();
  trackLog.zone(lastFrameSec, zone);
  return zone;
}
function zoneHudText(): string {
  if (zoneMargins === null) return 'off';
  if (patternBox.box === null) return 'off (no pattern box)';
  if (practiceToggle.checked) return 'off (practice)';
  return `on, ${String(zoneDropped.boxes)} boxes and ${String(zoneDropped.blobs)} blobs dropped`;
}
const targetsToggle = byId('targets-toggle', HTMLInputElement);
const radiusSlider = byId('radius-slider', HTMLInputElement);
const targetInput = new TargetInput(canvas, targets, () => videoCanvas.mirrored);
targetInput.onChange = () => {
  radiusSlider.value = String(targets.radiusFrac * 100); // an edge drag changed the radius
  videoCanvas.draw();
  persistSoon();
};
function updateEditing(): void {
  // Turn the one that is going off first, so it cannot reset the cursor the other one just set.
  const boxOn = boxToggle.checked;
  const targetsOn = targetsToggle.checked && !boxOn;
  if (!boxOn) boxInput.setEnabled(false);
  if (!targetsOn) targetInput.setEnabled(false);
  if (boxOn) boxInput.setEnabled(true);
  if (targetsOn) targetInput.setEnabled(true);
}
boxToggle.addEventListener('change', () => {
  if (boxToggle.checked) autoCorrector.disarm(); // the setup is being changed by hand
  updateEditing();
  persistSoon();
});
targetsToggle.addEventListener('change', () => {
  updateEditing();
  persistSoon();
  renderStats();
  videoCanvas.draw();
});
// Restore the saved setup. The box is set in the frame it was drawn on, so the first real frame
// scales it if the source is another size.
if (saved.box !== null) {
  patternBox.setFrame(saved.box.frameWidthPx, saved.box.frameHeightPx);
  patternBox.setBox(saved.box);
}
boxToggle.checked = saved.boxVisible;
targetsToggle.checked = saved.targetsVisible;
targets.setRadiusFrac(saved.radiusFrac);
if (saved.target !== null) targets.setTarget(saved.target);
updateEditing();

function currentSettings(): Settings {
  const box = patternBox.box;
  const frame = patternBox.frameSize;
  return {
    version: settingsVersion,
    mirror: mirrorToggle.checked,
    trailStyle,
    drillSec: drillSec(),
    scoreMode: scoreModeNow(),
    hudVisible: hudToggle.checked,
    ballCount,
    pattern: parsePattern(patternInput.value),
    colorSearch: colorSearchToggle.checked,
    source: lastSourceKind,
    boxVisible: boxToggle.checked,
    targetsVisible: targetsToggle.checked,
    box:
      box === null || !(frame.widthPx > 0)
        ? null
        : { ...box, frameWidthPx: frame.widthPx, frameHeightPx: frame.heightPx },
    target: targets.place,
    radiusFrac: targets.radiusFrac,
    trailFadeSec,
    autoCorrect: autoCorrectToggle.checked,
    roundMode,
    bpm: bpmNow(),
    metronomePulse: metronomePulseToggle.checked,
    metronomeRipple: metronomeRippleToggle.checked,
    metronomeTail: metronomeTailToggle.checked,
    arcadePopups: arcadeToggle.checked,
    visibleTrails: visibleTrailsToggle.checked,
    missSound: missSoundToggle.checked,
  };
}
/** Saves the setup shortly after the last change: a drag changes it every pointer move. */
function persistSoon(): void {
  if (persistTimer !== null) clearTimeout(persistTimer);
  persistTimer = setTimeout(persistNow, 250);
}
function persistNow(): void {
  if (persistTimer !== null) clearTimeout(persistTimer);
  persistTimer = null;
  saveSettings(currentSettings());
}
addEventListener('pagehide', persistNow);
addEventListener('visibilitychange', () => {
  if (document.visibilityState === 'hidden') persistNow(); // a mobile tab may be killed without pagehide
});

radiusSlider.min = String(minRadiusFrac * 100);
radiusSlider.value = String(targets.radiusFrac * 100); // a reload may have restored an old value
radiusSlider.max = String(maxRadiusFrac * 100);
radiusSlider.addEventListener('input', () => {
  targets.setRadiusFrac(Number(radiusSlider.value) / 100);
  videoCanvas.draw();
  persistSoon();
});
const autoCorrectButton = byId('auto-correct-toggle', HTMLButtonElement);
const autoCorrectHelp = autoCorrectButton.title.replace(/^Auto-correct targets \(on\): /, '');
/** The "A" button next to Reset targets: whether targets shift to fit the throws (SPEC 5.9). */
const autoCorrectToggle = {
  checked: saved.autoCorrect,
};
function syncAutoCorrectButton(): void {
  autoCorrectButton.setAttribute('aria-pressed', String(autoCorrectToggle.checked));
  autoCorrectButton.title = `Auto-correct targets (${autoCorrectToggle.checked ? 'on' : 'off'}): ${autoCorrectHelp}`;
}
syncAutoCorrectButton();
autoCorrectButton.addEventListener('click', () => {
  autoCorrectToggle.checked = !autoCorrectToggle.checked;
  syncAutoCorrectButton();
  toast.show(
    autoCorrectToggle.checked ? 'Enabled target auto-correct' : 'Disabled target auto-correct',
  );
  if (!autoCorrectToggle.checked) autoCorrector.disarm(); // back on takes effect next run
  persistSoon();
});
const bpmSlider = byId('bpm-slider', HTMLInputElement);
const bpmLabel = byId('bpm-label', HTMLSpanElement);
const matchBpmButton = byId('match-bpm-button', HTMLButtonElement);
const metronomePulseToggle = byId('metronome-pulse-toggle', HTMLInputElement);
const metronomeRippleToggle = byId('metronome-ripple-toggle', HTMLInputElement);
const metronomeTailToggle = byId('metronome-tail-toggle', HTMLInputElement);
const bpmNow = (): number => clampBpm(Number(bpmSlider.value));
function setBpm(bpm: number): void {
  const value = clampBpm(bpm);
  if (metronome.running) roundBpm = value; // the dashboard judges against the last tempo
  bpmSlider.value = String(value);
  bpmLabel.textContent = `${String(value)} BPM`;
  metronome.setBpm(value);
}
const arcadeToggle = byId('arcade-toggle', HTMLInputElement);
arcadeToggle.checked = saved.arcadePopups;
arcadePopups.enabled = saved.arcadePopups;
arcadeToggle.addEventListener('change', () => {
  arcadePopups.enabled = arcadeToggle.checked;
  persistSoon();
});
metronomePulseToggle.checked = saved.metronomePulse;
metronomeRippleToggle.checked = saved.metronomeRipple;
metronomeTailToggle.checked = saved.metronomeTail;
metronome.tailEnabled = saved.metronomeTail;
setBpm(saved.bpm);
bpmSlider.addEventListener('input', () => {
  setBpm(bpmNow());
  persistSoon();
});
matchBpmButton.addEventListener('click', () => {
  const bpm = bpmFromApexes(practiceMarks.apexTimesSec(), ballCount);
  if (bpm === null) {
    say('Throw 4+ times in practice, then Match my throws');
    return;
  }
  setBpm(bpm);
  persistSoon();
  say(`Tempo set to ${String(bpm)} BPM from your throws`);
});
/** Basic, beat or sniper (SPEC 5.12): the drawer's three buttons. */
let roundMode: RoundMode = saved.roundMode;
const modeButtons = [...byId('mode-buttons', HTMLElement).querySelectorAll('button')];
const modeBadge = byId('mode-badge', HTMLElement);
/** The targets' radius now, as a share of their set size: under 1 late in a sniper round. */
let sniperScale = 1;
function updateSniperScale(): void {
  const leftMs = drillClock.leftMs(performance.now());
  sniperScale = roundMode === 'sniper' && leftMs !== null ? sniperScaleAt(leftMs / 1000) : 1;
}
/** The pressed button, and the icon in the corner for beat and sniper. */
function syncRoundMode(): void {
  for (const b of modeButtons) b.setAttribute('aria-pressed', String(b.dataset.mode === roundMode));
  modeBadge.hidden = roundMode === 'basic';
  modeBadge.setAttribute('aria-label', `${roundMode === 'beat' ? 'Beat' : 'Sniper'} mode`);
  modeBadge.querySelector('use')?.setAttribute('href', `#icon-${roundMode}`);
}
for (const button of modeButtons) {
  button.addEventListener('click', () => {
    const mode = button.dataset.mode;
    if (!isRoundMode(mode) || mode === roundMode) return;
    roundMode = mode;
    syncRoundMode();
    // Mid-round it takes effect now.
    if (mode !== 'beat') metronome.stop();
    else if (roundRunning()) {
      roundBpm = bpmNow();
      metronome.start(roundBpm);
    }
    if (drillEndTimer === null) updateSniperScale();
    videoCanvas.draw();
    // The running round's length, or else the menu's.
    const roundSec = roundRunning() ? roundPlannedSec : drillSec();
    if (mode === 'sniper' && roundSec === 0) say('Sniper needs a timed round: pick a Round length');
    persistSoon();
  });
}
metronomePulseToggle.addEventListener('change', persistSoon);
metronomeRippleToggle.addEventListener('change', persistSoon);
metronomeTailToggle.addEventListener('change', () => {
  metronome.tailEnabled = metronomeTailToggle.checked;
  persistSoon();
});
byId('targets-reset-button', HTMLButtonElement).addEventListener('click', () => {
  autoCorrector.disarm();
  targets.reset();
  videoCanvas.draw();
  persistSoon();
});
byId('box-clear-button', HTMLButtonElement).addEventListener('click', () => {
  autoCorrector.disarm();
  patternBox.clear();
  videoCanvas.draw();
  persistSoon();
});
videoCanvas.addOverlay((ctx, view) => {
  patternBox.setFrame(view.widthPx, view.heightPx);
  const box = patternBox.displayBox;
  if (boxToggle.checked && box !== null) drawPatternBox(ctx, view, box, true);
  // Drawn in practice too, faded, to show where it will be: nothing is filtered then.
  const zone = zoneWhen(false);
  if (showTrackerAids() && zone !== null) {
    drawTrackingZone(ctx, view, zone, practiceToggle.checked);
  }
  targets.setFrame(view.widthPx, view.heightPx);
  const pair = targets.circles;
  if (targetsToggle.checked && pair !== null) {
    drawTargets(
      ctx,
      view,
      scalePair(glided(pair), sniperScale),
      !boxToggle.checked,
      ringAlphaNow(),
      metronomePulseToggle.checked ? metronome.pulse() : 0,
    );
  }
});
// After an auto-correction (SPEC 5.9) the circles are drawn gliding from where they were.
const glideMs = 500;
let glide: { shift: Shift; startMs: number } | null = null;
let glideRedrawPending = false;
function glided(pair: TargetPair): TargetPair {
  if (glide === null) return pair;
  const k = (performance.now() - glide.startMs) / glideMs;
  if (k >= 1 || targets.dragging) {
    glide = null;
    return pair;
  }
  if (!glideRedrawPending) {
    glideRedrawPending = true;
    requestAnimationFrame(() => {
      glideRedrawPending = false;
      videoCanvas.draw();
    });
  }
  const remaining = (1 - k) ** 3; // the share of the way still to go: fast at first, easing in
  return translatePair(pair, {
    dxPx: -remaining * glide.shift.dxPx,
    dyPx: -remaining * glide.shift.dyPx,
  });
}
// The outlines fade out while a timed round runs (the fill and center dots stay), and back in after it.
const ringFadeMs = 800;
let ringFrom = 1;
let ringTo = 1;
let ringStartMs = 0;
let ringRedrawPending = false;
function ringAlphaNow(): number {
  const k = Math.min(1, (performance.now() - ringStartMs) / ringFadeMs);
  // A paused frame has no loop to redraw during the fade. One redraw at a time: this is called by
  // two overlays per draw, so scheduling one each would double the redraws every frame.
  if (k < 1 && !ringRedrawPending) {
    ringRedrawPending = true;
    requestAnimationFrame(() => {
      ringRedrawPending = false;
      videoCanvas.draw();
    });
  }
  return ringFrom + (ringTo - ringFrom) * k;
}
function fadeRingsTo(alpha: number): void {
  if (alpha === ringTo) return;
  ringFrom = ringAlphaNow();
  ringTo = alpha;
  ringStartMs = performance.now();
  videoCanvas.draw();
}
// Practice mode (SPEC 5.2): apex dots that fade, and the countdown to scoring.
const practiceToggle = byId('practice-toggle', HTMLInputElement);
const practiceButton = byId('practice-button', HTMLButtonElement);
practiceButton.addEventListener('click', () => {
  practiceToggle.click(); // flips the state and fires `change`
});
const fadeSlider = byId('fade-slider', HTMLInputElement);
const fadeLabel = byId('fade-label', HTMLSpanElement);
const practiceStatus = byId('practice-status', HTMLParagraphElement);
const startButton = byId('start-button', HTMLButtonElement);
const practiceMarks = new ApexMarks();
const countdown = new Countdown();
let countdownTimer: ReturnType<typeof setInterval> | null = null;
let countdownLeft = 0;
let trailFadeSec = clampFadeSec(saved.trailFadeSec);
fadeSlider.value = String(trailFadeSec);
fadeLabel.textContent = `${String(trailFadeSec)} s`;
fadeSlider.addEventListener('input', () => {
  trailFadeSec = clampFadeSec(Number(fadeSlider.value));
  fadeLabel.textContent = `${String(trailFadeSec)} s`;
  videoCanvas.draw();
  persistSoon();
});
videoCanvas.addOverlay((ctx, view) => {
  if (practiceToggle.checked) {
    drawApexMarks(ctx, view, practiceMarks.active(lastFrameSec, trailFadeSec));
  }
  if (countdown.running && countdownLeft > 0) drawCountdown(ctx, view, countdownLeft);
});
/** A practice message: in the drawer, and as a toast since the drawer is gone by the time it is read. */
function say(text: string): void {
  practiceStatus.textContent = text;
  toast.show(text);
}
function stopCountdown(): void {
  countdown.cancel();
  countdownLeft = 0;
  if (countdownTimer !== null) clearInterval(countdownTimer);
  countdownTimer = null;
  startButton.disabled = false;
}
// The timed drill (SPEC 5.4): after the Start countdown, a round of the chosen length.
const drillSelect = byId('drill-select', HTMLSelectElement);
for (const s of drillLengthsSec) drillSelect.add(new Option(drillLabel(s), String(s)));
drillSelect.value = String(saved.drillSec);
const drillSec = (): number => parseDrillSec(Number(drillSelect.value));
drillSelect.addEventListener('change', persistSoon);
const drillClock = new Countdown();
let drillTimerId: ReturnType<typeof setInterval> | null = null;
/** The round is over and its dashboard is up: throws are not scored until it is closed. */
let drillOver = false;
let drillEndTimer: ReturnType<typeof setTimeout> | null = null;
let drillLastStepMs = 0;
/** Throws are scored this long after the clock hits zero: a peak is found a little after its apex. */
const drillGraceMs = 400;
/** One beep a second from this many seconds left (3, 2, 1), then a longer one at zero. */
const drillBeepFromSec = 3;
/** An untimed run is on: a click on the video stops it (and shows the dashboard). */
let untimedRun = false;
const timerEl = byId('timer', HTMLElement);
const drillSummaryEl = byId('drill-summary', HTMLElement);
const dashboard = new Dashboard(byId('dashboard-body', HTMLElement));
/** The frame at the start of the round, behind the dashboard's peaks. */
let roundStill: Still | null = null;
/** Seconds of footage the round covered when it ended. */
let roundEndSec = 0;
/** Ends the clock and clears the timer and the summary, without scoring. */
function cancelDrill(): void {
  drillClock.cancel();
  metronome.stop();
  if (drillEndTimer !== null) clearTimeout(drillEndTimer);
  drillEndTimer = null;
  if (drillTimerId !== null) clearInterval(drillTimerId);
  drillTimerId = null;
  drillOver = false;
  untimedRun = false;
  sniperScale = 1;
  autoCorrector.disarm();
  runLogRecords.clear();
  glide = null;
  timerEl.hidden = true;
  timerEl.classList.remove('low');
  timerEl.style.removeProperty('--timer-scale');
  drillSummaryEl.hidden = true;
  dashboard.clear();
  fadeRingsTo(1);
  syncStartButton();
}
/** The clock hit zero: a final tone now, and the dashboard once the last throws have been scored. */
function endDrill(fullSec?: number): void {
  // The round's length when its clock ran out, else how long it ran before a click ended it.
  roundTotalSec = fullSec ?? (performance.now() - roundStartMs) / 1000;
  roundEndSec = roundTimeline.elapsedSec;
  const endScale = sniperScale;
  cancelDrill();
  sniperScale = endScale; // the last throws, still to be scored, are judged at the size it ended at
  audio.playEnd();
  drillEndTimer = setTimeout(showDrillSummary, drillGraceMs);
}
/** When the round (or untimed run) began, and how long it lasted: the dashboard's time. */
let roundStartMs = 0;
let roundTotalSec = 0;
/** The metronome's BPM when this round started, 0 for a round without it (SPEC 5.10). */
let roundBpm = 0;
/** A round or untimed run is being scored. */
const roundRunning = (): boolean => drillClock.running || untimedRun;
const startButtonTitle = startButton.title;
/** The Start button is a Stop button while a round or untimed run is being scored. */
function syncStartButton(): void {
  const stopping = roundRunning();
  startButton.textContent = stopping ? 'Stop' : 'Start';
  startButton.title = stopping ? 'End the round now and show its dashboard' : startButtonTitle;
  startButton.classList.toggle('stop', stopping);
}
/** The length the round was set to, 0 for an untimed run. */
let roundPlannedSec = 0;
/** The saved rounds (SPEC 5.6), oldest first. */
let history: RoundRecord[] = [];
/** The saved rounds' store (SPEC 8.3), or null when IndexedDB is not available. */
let roundStore: RoundStore | null = null;
/** The rounds whose throws, arcs and still were kept, so their dashboards can be opened again. */
let detailIds = new Set<number>();
/**
 * Opens the store and loads the history. Rounds an older version kept in `localStorage` move into
 * it. Without IndexedDB the history stays in `localStorage` as before.
 */
async function initHistory(): Promise<void> {
  const legacy = loadHistory();
  try {
    roundStore = await RoundStore.open();
    if (roundStore === null) {
      history = legacy;
    } else {
      if (legacy.length > 0) {
        const known = new Set((await roundStore.loadAll()).records.map((r) => r.endedAtMs));
        for (const record of legacy) {
          if (!known.has(record.endedAtMs)) await roundStore.put({ record, detail: null });
        }
        clearLegacyHistory(); // only once every round is in the new store
      }
      const all = await roundStore.loadAll();
      history = all.records;
      detailIds = all.withDetail;
      void requestPersistence();
    }
  } catch {
    roundStore = null; // keep what the old store had
    history = legacy;
  }
  historyLoaded = true;
  // A round that finished while this was loading: it is in the list, now it goes to the store too.
  for (const round of earlyRounds.splice(0)) {
    if (!history.some((r) => r.endedAtMs === round.record.endedAtMs)) {
      history = addRecord(history, round.record);
    }
    persistRound(round);
  }
}
/** The history is loaded (rounds finished before that wait in `earlyRounds`). */
let historyLoaded = false;
const earlyRounds: StoredRound[] = [];
const historyReady = initHistory();
/** Saves a finished round on the device. */
function persistRound(round: StoredRound): void {
  if (!historyLoaded) {
    earlyRounds.push(round);
    return;
  }
  const store = roundStore;
  if (store === null) {
    saveHistory(history);
    return;
  }
  void store
    .put(round)
    .then(() => {
      if (round.detail !== null) detailIds.add(round.record.endedAtMs);
    })
    .catch(() => {
      toast.show('This round could not be saved on the device');
    });
  void requestPersistence();
}
function recordRound(summary: StatsSummary, detail: RoundDetail): void {
  if (summary.scored === 0) return; // nothing was thrown: nothing to keep
  const pattern = parsePattern(patternInput.value);
  const record: RoundRecord = {
    endedAtMs: Date.now(), // labels the record only; no physics uses it
    durationSec: roundTotalSec,
    plannedSec: roundPlannedSec,
    points: summary.totalScore,
    hits: summary.hits,
    throws: summary.scored,
    bestStreak: summary.bestStreak,
    // A siteswap is certain; the colors can be misread.
    balls: siteswapBalls(pattern) ?? ballColors.detected(ballCount),
    ...(pattern === '' ? {} : { pattern }),
    analysis: analyzeRound(
      roundThrows,
      Math.max(1, roundEndSec, ...roundThrows.map((t) => t.tSec)),
    ),
    ...(roundBpm > 0
      ? {
          metronome: {
            bpm: roundBpm,
            onTempo: summary.onTempo,
            fast: summary.fast,
            slow: summary.slow,
          },
        }
      : {}),
  };
  history = addRecord(history, record);
  persistRound({ record, detail });
}
function showDrillSummary(): void {
  drillEndTimer = null;
  drillOver = true;
  if (autoLog) void saveRoundLog();
  const summary = summarize(stats);
  const earlier = history; // before this round joins it
  const video = activeSource?.video;
  const detail: RoundDetail = {
    throws: [...roundThrows],
    endSec: Math.max(1, roundEndSec, ...roundThrows.map((t) => t.tSec)),
    mode: scoreModeNow(),
    mirrored: videoCanvas.mirrored,
    targets: targets.circles,
    frame: {
      widthPx: roundStill?.widthPx ?? (video?.videoWidth || canvas.width),
      heightPx: roundStill?.heightPx ?? (video?.videoHeight || canvas.height),
    },
    stillUrl: roundStill?.canvas.toDataURL('image/jpeg', 0.85) ?? null,
    arcs: arcStore.counted(),
    summary,
    ...(roundBpm > 0 ? { metronomeBpm: roundBpm } : {}),
  };
  recordRound(summary, detail);
  drillSummaryEl.hidden = false; // first: the charts are drawn at their size on screen
  dashboard.show({
    ...detail,
    durationSec: roundTotalSec,
    plannedSec: roundPlannedSec,
    history: earlier,
  });
  roundStill = null; // the dashboard holds its own copy
  dashAgain.focus(); // so the keyboard can reach the dashboard
  videoCanvas.draw();
}
/** A saved round's dashboard is open (from Round history), not the one that just ended. */
let viewingPast = false;
const dashTitle = byId('dashboard-title', HTMLElement);
const dashAgain = byId('drill-again', HTMLButtonElement);
/** Opens a saved round's dashboard again (SPEC 8.3). */
async function openPastRound(record: RoundRecord): Promise<void> {
  let detail: RoundDetail | null;
  try {
    detail = (await roundStore?.getDetail(record.endedAtMs)) ?? null;
  } catch {
    detail = null;
  }
  if (detail === null) {
    toast.show('This round’s dashboard was not kept');
    return;
  }
  drillSummaryEl.hidden = false; // first: the charts are drawn at their size on screen
  try {
    dashboard.show({
      ...detail,
      durationSec: record.durationSec,
      plannedSec: record.plannedSec,
      history: history.filter((r) => r.endedAtMs < record.endedAtMs),
    });
  } catch {
    drillSummaryEl.hidden = true; // a saved round that cannot be drawn leaves nothing half open
    dashboard.clear();
    toast.show('This round’s dashboard could not be shown');
    return;
  }
  viewingPast = true;
  dashTitle.textContent = `Round of ${new Date(record.endedAtMs).toLocaleString(undefined, { dateStyle: 'medium', timeStyle: 'short' })}${record.pattern === undefined ? '' : ` · ${record.pattern}`}`;
  dashAgain.hidden = true;
  byId('drill-close', HTMLButtonElement).focus();
}
function beginDrill(): void {
  const seconds = drillSec();
  roundStartMs = performance.now();
  roundPlannedSec = seconds;
  ballColors.reset();
  roundTimeline.reset();
  // Not if the pattern box was brought up during the countdown: the setup is being changed.
  if (autoCorrectToggle.checked && !boxToggle.checked) autoCorrector.arm();
  roundStill = activeSource === null ? null : captureStill(activeSource.video);
  if (seconds === 0) {
    untimedRun = true;
    syncStartButton();
    return;
  }
  drillClock.start(performance.now(), seconds);
  syncStartButton();
  fadeRingsTo(0);
  drillLastStepMs = performance.now();
  const step = (): void => {
    const nowMs = performance.now();
    // A paused clip does not play, so the round waits for it.
    if (activeSource?.kind === 'file' && activeSource.video.paused) {
      drillClock.extend(nowMs - drillLastStepMs);
    }
    drillLastStepMs = nowMs;
    updateSniperScale(); // before the tick, which stops a finished clock
    const state = drillClock.tick(nowMs);
    if (state === null) return;
    if (state.finished) {
      endDrill(seconds);
      return;
    }
    timerEl.textContent = formatClock(state.secondsLeft);
    timerEl.hidden = false;
    timerEl.classList.toggle('low', state.secondsLeft <= 10);
    // Bigger each second of the last 10: 1x at 10 s left, 2x at 0.
    timerEl.style.setProperty(
      '--timer-scale',
      String(1 + (10 - Math.min(10, state.secondsLeft)) / 10),
    );
    if (state.changed && state.secondsLeft <= drillBeepFromSec) {
      audio.playCountdownBeep();
    }
  };
  step();
  drillTimerId = setInterval(step, 100);
}
dashAgain.addEventListener('click', () => {
  cancelDrill();
  startScoring();
});
function closeDrill(): void {
  if (viewingPast) {
    // Back to Round history: the round just played, if any, is not touched.
    viewingPast = false;
    dashTitle.textContent = 'Round complete';
    dashAgain.hidden = false;
    drillSummaryEl.hidden = true;
    dashboard.clear();
    byId('history-close', HTMLButtonElement).focus();
    return;
  }
  cancelDrill();
  resetStats();
}
byId('drill-close', HTMLButtonElement).addEventListener('click', closeDrill);
// The dashboard is modal. On the window, in the capture phase: a click on a chart leaves the focus
// on the page, and nothing behind (the drawer, the playback keys) may get Escape, Tab or Space.
window.addEventListener(
  'keydown',
  (e) => {
    if (drillSummaryEl.hidden) return;
    if (e.key === 'Escape') {
      closeDrill();
    } else if (e.key === 'Tab') {
      const close = byId('drill-close', HTMLButtonElement);
      (document.activeElement === dashAgain || dashAgain.hidden ? close : dashAgain).focus();
    } else if (e.code !== 'Space' || e.target instanceof HTMLButtonElement) {
      return;
    }
    e.preventDefault();
    e.stopPropagation();
  },
  true,
);
const practiceLabel = byId('practice-label', HTMLElement);
/** The large "Practice Mode" label on the stage, shown while practice is on. */
function showPracticeLabel(): void {
  practiceLabel.hidden = !practiceToggle.checked;
  practiceButton.setAttribute('aria-pressed', String(practiceToggle.checked));
}
practiceToggle.addEventListener('change', () => {
  showPracticeLabel();
  if (practiceToggle.checked) cancelDrill(); // moving the setup ends a round
  if (!practiceToggle.checked) {
    stopCountdown();
    practiceMarks.clear();
  }
  practiceStatus.textContent = practiceToggle.checked ? 'Throw a few, then Suggest targets' : '';
  videoCanvas.draw();
});
window.addEventListener('keydown', (e) => {
  if (!isShortcut(e, 'p')) return;
  if (!historyDialog.hidden || !drillSummaryEl.hidden) return; // a dialog is up: not behind it
  if (drillEndTimer !== null) return; // the round just ended: the dashboard is about to show
  practiceToggle.click(); // as the switch: it fires `change`
});
byId('suggest-button', HTMLButtonElement).addEventListener('click', () => {
  const marks = practiceMarks.active(lastFrameSec, trailFadeSec);
  // No box drawn (the usual start): one implied by the throws serves as the targets' frame.
  const box = patternBox.box ?? autoBox(marks, patternBox.frameSize);
  const setup = box === null ? null : suggestSetup(box, marks);
  if (setup === null) {
    say(`Need ${String(minMarksForSuggestion)}+ practice throws (${String(marks.length)} so far)`);
    return;
  }
  // The targets mirror about the box's center line, so it has to be the middle of the throws.
  if (patternBox.box === null || setup.boxMoved) patternBox.setBox(setup.box);
  targets.setTarget(setup.target);
  targetsToggle.checked = true;
  updateEditing();
  renderStats(); // the stats panel shows only while the targets do
  say(
    `Targets set from ${String(marks.length)} throws${setup.boxMoved ? ', box centered on them' : ''}`,
  );
  persistSoon();
  videoCanvas.draw();
});
/** Stops practice and counts down to scoring (the Start button, or a click on the video). */
function startScoring(): void {
  if (countdown.running) return;
  if (patternBox.box === null) {
    say('Turn on Practice, throw a few, then Suggest targets');
    return;
  }
  cancelDrill(); // a new start replaces a round in progress
  audio.unlock();
  soundPack.preload();
  // Scoring needs the targets shown and the box not being edited.
  boxToggle.checked = false;
  targetsToggle.checked = true;
  updateEditing();
  renderStats();
  persistSoon();
  startButton.disabled = true;
  countdown.start(performance.now());
  const step = (): void => {
    const state = countdown.tick(performance.now());
    if (state === null) return;
    if (state.finished) {
      stopCountdown();
      practiceToggle.checked = false;
      showPracticeLabel();
      practiceMarks.clear();
      resetStats();
      resetPeakCounts();
      say(
        roundMode === 'sniper' && drillSec() === 0
          ? 'Scoring (targets only shrink in a timed round)'
          : roundMode === 'sniper'
            ? `Scoring: targets shrink in the last ${String(sniperShrinkSec)} s`
            : 'Scoring',
      );
      audio.playTick(true);
      beginDrill();
      roundBpm = roundMode === 'beat' ? bpmNow() : 0;
      if (roundBpm > 0) metronome.start(roundBpm);
    } else {
      countdownLeft = state.secondsLeft;
      practiceStatus.textContent = `Starting in ${String(state.secondsLeft)}…`;
      if (state.changed) audio.playTick(false);
    }
    videoCanvas.draw(); // a paused frame is not redrawn by the frame loop
  };
  step();
  countdownTimer = setInterval(step, 100);
}
startButton.addEventListener('click', () => {
  // While a round runs the button reads Stop: it ends the round (and shows the dashboard), as a
  // click on the video does. Otherwise it starts one.
  if (roundRunning()) endDrill();
  else startScoring();
});

// On the video (SPEC 6.5): dragging a target turns practice on (you are moving the setup; not during a round), and a
// click starts scoring while practice is on. A press that moves more than a few px is a drag.
const clickSlopPx = 5;
let press: { x: number; y: number; moved: boolean; onTarget: boolean } | null = null;
canvas.addEventListener('pointerdown', (e) => {
  press =
    e.button === 0
      ? {
          x: e.clientX,
          y: e.clientY,
          moved: false,
          onTarget: targetInput.enabled && targets.dragging,
        }
      : null;
});
canvas.addEventListener('pointermove', (e) => {
  if (press === null || press.moved) return;
  if (Math.hypot(e.clientX - press.x, e.clientY - press.y) <= clickSlopPx) return;
  press.moved = true;
  if (!press.onTarget) return;
  if (countdown.running) {
    stopCountdown(); // moving the setup cancels a start in progress
    practiceStatus.textContent = '';
  }
  // Not during a round: the targets move under the scoring, which carries on (auto-correct stops).
  if (practiceToggle.checked || roundRunning()) return;
  practiceToggle.checked = true;
  practiceToggle.dispatchEvent(new Event('change'));
});
/** What a click on the video does (and Space with the camera): start, cancel a start, or end a run. */
function runAction(): void {
  if (drillEndTimer !== null) return; // the round just ended: the dashboard is about to show
  if (countdown.running) {
    // A click during the Start countdown cancels it, and the round that would follow.
    stopCountdown();
    say('Start canceled');
    videoCanvas.draw();
    return;
  }
  // Practice or not: a click starts a run, unless one is starting.
  if (boxToggle.checked) return;
  if (untimedRun || drillClock.running)
    endDrill(); // a run or a timed round in progress: the click ends it (and shows the dashboard)
  else startScoring();
}
canvas.addEventListener('pointerup', (e) => {
  const click = press !== null && !press.moved && e.button === 0;
  press = null;
  if (click) runAction();
});
// Space does the same with the camera (a clip keeps Space for play/pause). Capture phase, so it
// comes before the playback controls; not on a button, menu or text field, which use Space.
window.addEventListener(
  'keydown',
  (e) => {
    if (
      e.code !== 'Space' ||
      e.ctrlKey ||
      e.metaKey ||
      e.altKey ||
      activeSource?.kind !== 'camera'
    ) {
      return;
    }
    if (!historyDialog.hidden || !drillSummaryEl.hidden) return; // a dialog is up: not behind it
    const t = e.target;
    if (t instanceof HTMLButtonElement || t instanceof HTMLSelectElement) return;
    if (t instanceof HTMLTextAreaElement) return;
    if (t instanceof HTMLInputElement && t.type !== 'range') return;
    e.preventDefault();
    e.stopPropagation();
    if (!e.repeat) runAction();
  },
  true,
);
canvas.addEventListener('pointercancel', () => {
  press = null;
});
syncRoundMode();
// Last, so the feedback is drawn over the targets.
videoCanvas.addOverlay((ctx, view) => {
  drawFeedback(
    ctx,
    view,
    feedback.active(lastFrameSec),
    ringAlphaNow(),
    metronomeRippleToggle.checked,
  );
});

audio.enabled = byId('sound-toggle', HTMLInputElement).checked;
byId('sound-toggle', HTMLInputElement).addEventListener('change', (e) => {
  if (e.target instanceof HTMLInputElement) audio.enabled = e.target.checked;
});
// Browsers keep audio off until a user gesture: any click or key press turns it on.
for (const type of ['pointerdown', 'keydown'] as const) {
  window.addEventListener(type, () => {
    audio.unlock();
  });
}
detection.onResult = () => {
  const tSec = detection.latestMediaTimeSec;
  if (tSec !== null) {
    const startMs = performance.now();
    const balls = detectionsInZone(zoneForTracker(), detection.ballDetections);
    zoneDropped.boxes += detection.ballDetections.length - balls.length;
    tracker.ingest(tSec, balls);
    trackLog.detections(
      lastFrameSec,
      tSec,
      detection.ballDetections.map((d) => ({
        ...d.box,
        score: d.score,
        classId: d.classId,
        ...(d.color === undefined
          ? {}
          : { hueDeg: d.color.hueDeg, saturation: d.color.saturation }),
      })),
    );
    ringError.compare(
      tSec,
      balls.map((d) => ({
        xPx: (d.box.x1 + d.box.x2) / 2,
        yPx: (d.box.y1 + d.box.y2) / 2,
      })),
    );
    ingestMs += performance.now() - startMs;
  }
  // A paused frame isn't redrawn by the frame loop, so show its boxes now.
  if (activeSource?.video.paused === true) videoCanvas.draw();
};
roiClient.onResult = (tSec, results, workerMs) => {
  const startMs = performance.now();
  const zone = zoneForTracker();
  for (const r of results) {
    trackLog.blob(lastFrameSec, tSec, r.id, r.blob);
    if (r.blob === null) continue;
    if (zone !== null && !inZone(zone, r.blob.xPx, r.blob.yPx)) zoneDropped.blobs++;
    else tracker.applyBlob(r.id, r.blob.xPx, r.blob.yPx, tSec);
  }
  if (results.length > 0) {
    roiHitRate.add(results.filter((r) => r.blob !== null).length / results.length);
  }
  roiWorkerMs.add(workerMs);
  ingestMs += performance.now() - startMs;
};
detection.onStatusChange = () => {
  // Only once a frame has filled the HUD, so the detector lines stay below the others.
  if (hud.has('capture')) {
    showDetectionHud();
  }
  videoCanvas.draw(); // boxes may have been cleared
  // A paused clip presents no new frame, so detect the one on screen once the model is ready.
  const video = activeSource?.video;
  if (detection.isReady && video?.paused === true) {
    detection.detectFrame(video, video.currentTime);
  }
};
void detection.configure();

scheduler.onFrame((frame) => {
  const startMs = performance.now();
  // Boxes from before a seek/loop belong to another moment: drop them.
  if (frame.discontinuity) {
    detection.clearResults();
    tracker.reset();
    peakDetector.reset();
    feedback.clear();
    practiceMarks.clear();
    lastResultText = '–';
    resetPeakCounts(); // the HUD counts are for this pass of the clip
    zoneDropped.boxes = zoneDropped.blobs = 0;
    // A clip's seek or loop starts a new pass; a camera has no such thing, so its session goes on.
    // (not mid-round: a clip shorter than the round loops, and the round counts all of it)
    const inRound = drillClock.running || untimedRun || drillEndTimer !== null;
    if (activeSource?.kind === 'file' && !inRound) resetStats();
    trackLog.note(frame.mediaTimeSec, 'discontinuity');
    roiClient.cancel(); // its answer is about the old moment
    ringError.reset();
  }
  const heightPx = activeSource?.video.videoHeight ?? 0;
  if (heightPx > 0 && heightPx !== trackerHeightPx) {
    trackerHeightPx = heightPx; // pixel gates and gravity scale with the frame
    ringError = new LiveErrorMeter(0.05 * heightPx, { maxPairPx: 0.15 * heightPx });
    peakDetector = new PeakDetector(peakOptionsForFrame(heightPx));
    tracker = new TrackManager({
      ...trackerOptionsForFrame(heightPx),
      expectedBalls: ballCount, // only acts with `fullBirthBoost` (dev: `?opts=`); off by default
      ...devTrackerOptions,
      firstId: tracker.nextTrackId,
      onEvent: (e) => {
        trackLog.event(e);
      },
    });
  }
  const trackStartMs = performance.now();
  lastFrameSec = frame.mediaTimeSec;
  roundTimeline.advance(frame.mediaTimeSec, frame.discontinuity);
  tracker.advance(frame.mediaTimeSec);
  if (roundRunning()) {
    const confirmed = tracker.tracks.filter((t) => t.status === 'active' || t.status === 'dormant');
    if (confirmed.some((t) => t.status === 'active'))
      ballColors.observe(
        confirmed.map((t) => t.classId).filter((id) => identityClassIds.includes(id)),
      );
  }
  trackLog.frame(frame.mediaTimeSec, tracker.tracks);
  const scored = scorePeaks(frame.mediaTimeSec);
  autoCorrectTargets(frame.mediaTimeSec);
  if (roiEnabled && colorSearchToggle.checked && activeSource !== null && !roiClient.busy) {
    const regions = tracker.roiRequests();
    if (regions.length > 0) void roiClient.search(activeSource.video, frame.mediaTimeSec, regions);
  }
  ringError.record(
    frame.mediaTimeSec,
    tracker.tracks.filter((t) => t.status === 'active'),
  );
  trackerMs.add(performance.now() - trackStartMs + ingestMs);
  ingestMs = 0;
  if (activeSource !== null) {
    detection.onFrame(activeSource.video, frame.mediaTimeSec, frame.discontinuity);
  }
  videoCanvas.draw();
  // From the apex to the feedback being drawn: the detection lag (media time) plus this frame's
  // processing (wall clock). It leaves out the frame's delivery to the page, camera exposure and
  // the display, so it is a lower bound on what the player sees, not an end-to-end figure.
  for (const peak of scored) {
    peakLatencyMs.add((frame.mediaTimeSec - peak.tSec) * 1000 + (performance.now() - startMs));
  }
  controls.updateTime(frame.mediaTimeSec);
  frameStats.add(frame);
  updateHud(frame.mediaTimeSec, frame.frameIndex);
  frameCpuMs.add(performance.now() - startMs); // shown on the next HUD update
});

const outcomeOf = (result: HitResult | null): 'hit' | 'miss' | 'low' =>
  result === null ? 'low' : result.hit ? 'hit' : 'miss';
const loggedTarget = (result: HitResult | null) =>
  result === null
    ? undefined
    : {
        xPx: result.peak.xPx - result.dxPx,
        yPx: result.peak.yPx - result.dyPx,
        radiusPx: result.hitRadiusPx,
        distPx: result.distPx,
      };

/**
 * When due (early in a run, once), shifts the targets to fit the throws and
 * scores those throws again against them (SPEC 5.9).
 */
function autoCorrectTargets(tSec: number): void {
  if (practiceToggle.checked || !targetsToggle.checked || boxToggle.checked) return;
  if (targets.dragging) return; // not from under the pointer
  autoCorrector.checkDrop(roundTimeline.elapsedSec);
  const due = autoCorrector.take(roundTimeline.elapsedSec);
  if (due === null) return;
  const radiusPx = targets.circles?.right.radiusPx;
  if (radiusPx === undefined || !isWorthMoving(due.shift, radiusPx)) return;
  const shift = targets.shift(due.shift.dxPx, due.shift.dyPx); // less if the frame stops it
  if (shift === null || (shift.dxPx === 0 && shift.dyPx === 0)) return;
  const { before, after, run } = autoCorrector.apply({ shift, from: due.from });
  ({ stats, throws: roundThrows } = rebuildRun(run, roundTimeline));
  after.forEach((p, i) => {
    const was = before[i]?.result ?? null;
    arcStore.setCounted(p.peak, p.result !== null);
    // The HUD's counts are for this pass of the clip.
    if (p.segment === roundTimeline.segment) {
      peakCounts[outcomeOf(was)]--;
      peakCounts[outcomeOf(p.result)]++;
    }
    const record = runLogRecords.get(p.peak);
    if (record !== undefined) {
      trackLog.rescorePeak(record, p.peak, outcomeOf(p.result), loggedTarget(p.result));
    }
  });
  trackLog.note(
    tSec,
    `targets auto-corrected by ${shift.dxPx.toFixed(0)}, ${shift.dyPx.toFixed(0)} px`,
  );
  glide = { shift, startMs: performance.now() };
  renderStats();
  persistSoon();
  toast.show('Targets adjusted');
}

/**
 * Keeps the arc of a scored peak (SPEC 8.1) whether or not Visible arcs is on, since the
 * dashboard shows them; `counted` is whether the peak is a hit or a miss, and auto-correct can
 * score it again.
 */
function keepArc(peak: Peak, counted: boolean): void {
  const track = tracker.tracks.find((t) => t.id === peak.trackId);
  if (track === undefined) return;
  const arc = buildArc(peak, track.trail, tracker.gravityPxPerS2, { ballSizePx: track.sizePx });
  if (arc !== null) arcStore.add(arc, counted);
}

/**
 * Finds this frame's peaks and scores them against the targets, adding feedback (and a tone for a
 * hit). Scores only while the targets are shown and the pattern box is not being edited. Returns
 * the peaks that were scored.
 */
function scorePeaks(tSec: number): { tSec: number }[] {
  const peaks = peakDetector.update(tSec, tracker.tracks, tracker.gravityPxPerS2);
  const pair = targets.circles;
  // After a drop or a pause the throw rate is no longer on tempo, and the tail should stop.
  const lastThrowSec = throwTimesSec[throwTimesSec.length - 1];
  if (metronome.onTempo && lastThrowSec !== undefined && tSec - lastThrowSec >= dropSec)
    metronome.onTempo = false;
  // Not during the Start countdown (a round's Again), and not once the round's dashboard is up.
  const scoring =
    pair !== null &&
    targetsToggle.checked &&
    !boxToggle.checked &&
    !drillOver &&
    !countdown.running;
  const scored: { tSec: number }[] = [];
  for (const peak of peaks) {
    if (practiceToggle.checked) {
      // Practice (SPEC 5.2): the apex leaves a fading dot and is not scored.
      practiceMarks.add({
        xPx: peak.xPx,
        yPx: peak.yPx,
        tSec: peak.detectedSec,
        apexSec: peak.tSec,
      });
      peakCounts.off++;
      trackLog.peak(peak, 'off');
      continue;
    }
    if (!scoring) {
      peakCounts.off++;
      trackLog.peak(peak, 'off');
      continue;
    }
    const result = evaluatePeak(peak, pair, { radiusScale: sniperScale });
    keepArc(peak, result !== null);
    peakCounts[outcomeOf(result)]++;
    const record = trackLog.peak(peak, outcomeOf(result), loggedTarget(result));
    // The metronome rewards the throw rate, not the beat (SPEC 5.10): the tempo of the last few
    // throws against the BPM, whatever the phase.
    let tempo: TempoClass | null = null;
    if (result !== null && metronome.running) {
      throwTimesSec.push(peak.tSec);
      if (throwTimesSec.length > maxThrowsKept) throwTimesSec.shift();
      tempo = classifyTempo(rollingTempo(throwTimesSec), bpmNow());
      metronome.onTempo = tempo === 'onTempo';
    }
    const popups = result === null ? [] : arcade.onThrow(result.hit, tempo);
    const bonus = popups.reduce((sum, p) => sum + p.points, 0);
    if (autoCorrector.active) {
      const at = { tSec: roundTimeline.timeOf(peak.tSec), segment: roundTimeline.segment };
      autoCorrector.add({
        peak,
        targets: pair,
        radiusScale: sniperScale,
        result,
        ...at,
        tempo,
        bonus,
      });
      runLogRecords.set(peak, record);
    }
    if (result === null) continue; // a low pass
    feedback.add(result, result.hit && tempo === 'onTempo');
    stats = addResult(stats, result, tempo);
    stats = addBonus(stats, bonus);
    for (const popup of popups) {
      if (!arcadeToggle.checked) break; // the bonus counts either way; the show is optional
      arcadePopups.show(popup); // its sound plays as it appears
    }
    roundThrows.push(roundThrow(result, roundTimeline));
    renderStats();
    if (!result.hit) {
      // misses.wav, or the synthesized thud while it loads or if the file is missing.
      if (missSoundToggle.checked && !soundPack.play('misses')) audio.playMiss();
    } else if (!metronome.running) audio.playHit(result.score); // the ticks are the sound
    // The side as drawn: the mirrored display swaps the video-space sides.
    const shownSide = screenSide(result.side, videoCanvas.mirrored);
    lastResultText = result.hit
      ? `hit ${shownSide} ${String(result.score)} (dx ${result.dxPx.toFixed(0)}, dy ${result.dyPx.toFixed(0)} px)`
      : `miss ${shownSide} (${result.distPx.toFixed(0)} px out of ${result.hitRadiusPx.toFixed(0)})`;
    scored.push(peak);
  }
  return scored;
}

/** The live camera's real settings (label, size, fps), to see what a phone's front camera gives. */
function cameraHudText(video: HTMLVideoElement): string {
  const stream = video.srcObject;
  if (!(stream instanceof MediaStream)) return '–';
  const track = stream.getVideoTracks()[0];
  if (track === undefined) return '–';
  const s = track.getSettings();
  const size = `${String(s.width ?? video.videoWidth)}x${String(s.height ?? video.videoHeight)}`;
  const fps = s.frameRate === undefined ? '?' : s.frameRate.toFixed(0);
  return `${size} @ ${fps} (${s.facingMode ?? '?'}) ${track.label}`;
}

/** frameIndex is null when filling the HUD without a frame callback (e.g. a paused clip). */
function updateHud(mediaTimeSec: number, frameIndex: number | null): void {
  const video = activeSource?.video;
  if (video === undefined) return;
  const frame = frameStats.snapshot();
  hud.set('version', appVersion); // first, so it stays on top
  hud.set('capture', video.paused ? 'paused' : `${frame.captureFps.toFixed(1)} fps`);
  hud.set('camera', cameraHudText(video));
  hud.set('clip', frame.clipFps > 0 ? `${frame.clipFps.toFixed(2)} fps` : '–');
  hud.set('missed', `${String(frame.missedFrames)} frames`);
  hud.set('decoder drops', String(video.getVideoPlaybackQuality().droppedVideoFrames));
  hud.set('seeks/jumps', String(scheduler.discontinuityCount));
  hud.set('frame cpu', Number.isNaN(frameCpuMs.value) ? '–' : `${frameCpuMs.value.toFixed(2)} ms`);
  hud.set('t', `${mediaTimeSec.toFixed(3)} s`);
  hud.set('frame', frameIndex === null ? '–' : `#${String(frameIndex)}`);
  const all = tracker.tracks;
  const live = all.filter((t) => t.status === 'active');
  const held = all.filter((t) => t.status === 'dormant');
  hud.set(
    'tracks',
    `${String(live.length)} active, ${String(held.length)} held, ${String(tracker.nextTrackId - 1)} IDs issued`,
  );
  // The player's ball count against what the tracker follows (SPEC 7.1): only reported once it
  // has lasted, and not while nothing is moving.
  const mismatch = ballCountWatch.update(
    mediaTimeSec,
    live.length + held.length,
    ballCount,
    live.length > 0 && !video.paused,
  );
  const ballsText = ballCountText(live.length + held.length, ballCount);
  hud.set('balls', mismatch === null ? ballsText : `${ballsText}: check the tracking`);
  hud.set(
    'gravity',
    trackerHeightPx > 0
      ? `${tracker.gravityPxPerS2.toFixed(0)} px/s² (${(tracker.gravityPxPerS2 / trackerHeightPx).toFixed(2)} H/s², ${String(tracker.gravityFitCount)} fits)`
      : '–',
  );
  hud.set('zone', zoneHudText());
  hud.set('last peak (screen side)', lastResultText);
  hud.set(
    'peaks',
    `${String(peakCounts.hit)} hit, ${String(peakCounts.miss)} miss, ${String(peakCounts.low)} low pass, ${String(peakCounts.off)} not scored`,
  );
  hud.set(
    'peak lag (detect + frame)',
    Number.isNaN(peakLatencyMs.value) ? '–' : `${peakLatencyMs.value.toFixed(0)} ms`,
  );
  hud.set('tracker', Number.isNaN(trackerMs.value) ? '–' : `${trackerMs.value.toFixed(2)} ms`);
  hud.set(
    'color search',
    !colorSearchToggle.checked
      ? 'off'
      : Number.isNaN(roiHitRate.value)
        ? '–'
        : `${(100 * roiHitRate.value).toFixed(0)}% found, ${roiWorkerMs.value.toFixed(1)} ms (worker)`,
  );
  hud.set(
    'ring error',
    Number.isNaN(ringError.meanPx)
      ? '–'
      : `${ringError.meanPx.toFixed(0)} px, ${(100 * ringError.farFraction).toFixed(0)}% over 0.05 H`,
  );
  showDetectionHud();
}

/** The detector's lines, and a warning below them while it is too slow to track with. */
function showDetectionHud(): void {
  for (const [label, value] of detection.hudLines()) hud.set(label, value);
  const warning = detection.slowWarning();
  if (warning === null) hud.delete('warning');
  else hud.set('warning', warning);
}

function listenToVideo(video: HTMLVideoElement): void {
  videoListeners = new AbortController();
  const opts = { signal: videoListeners.signal };
  video.addEventListener(
    'pause',
    () => {
      hud.set('capture', 'paused');
    },
    opts,
  );
  video.addEventListener(
    'play',
    () => {
      frameStats.restartCaptureWindow();
    },
    opts,
  );
  // The time label must follow seeks while paused, even if no frame callback fires.
  // No frame callback fires if a paused seek lands on the frame already shown, so refresh here.
  video.addEventListener(
    'seeked',
    () => {
      controls.updateTime(video.currentTime);
      // Only once the first frame has filled the HUD, so the line order stays stable.
      if (hud.has('seeks/jumps')) hud.set('seeks/jumps', String(scheduler.discontinuityCount));
    },
    opts,
  );
}

function showMessage(text: string, isError: boolean): void {
  stageMessageText.textContent = text;
  stageMessage.classList.toggle('error', isError);
  stageMessage.hidden = false;
  canvas.hidden = true;
}

/** Stops the pipeline and the current source, and clears the stats and HUD. */
function deactivate(): void {
  transport.hidden = true;
  scheduler.stop();
  videoCanvas.detach();
  controls.detach();
  videoListeners?.abort();
  videoListeners = null;
  activeSource?.stop();
  activeSource = null;
  frameStats.reset();
  frameCpuMs.reset();
  trackerMs.reset();
  roiHitRate.reset();
  roiWorkerMs.reset();
  roiClient.cancel();
  ringError.reset();
  peakDetector.reset();
  feedback.clear();
  practiceMarks.clear(); // another source has its own media-time base
  stopCountdown();
  cancelDrill();
  practiceStatus.textContent = '';
  peakLatencyMs.reset();
  lastResultText = '–';
  resetPeakCounts();
  resetStats();
  detection.clearResults();
  tracker.reset();
  tracker.resetGravity(); // another source, another camera setup
  hud.clear();
}

/** Makes `source` the shown source once `start` resolves; any older start is superseded. */
async function activate(source: FrameSource, start: () => Promise<VideoInfo>): Promise<void> {
  deactivate();
  activeSource = source;
  syncSourceButtons(source.kind);
  showMessage(source.kind === 'camera' ? 'Starting camera…' : 'Loading…', false);
  try {
    await start();
    if (activeSource !== source) return; // switched away while starting
    lastSourceKind = source.kind;
    persistSoon();
    if (source.kind === 'file') controls.attach(source.video); // a camera can't seek or pause
    videoCanvas.attach(source.video);
    listenToVideo(source.video);
    scheduler.start(source.video);
    // A paused clip presents no new frame, so fill the HUD now rather than on the next play.
    if (source.video.paused) updateHud(source.video.currentTime, null);
    stageMessage.hidden = true;
    transport.hidden = source.kind !== 'file'; // a camera has nothing to play or seek
    canvas.hidden = false;
  } catch (err) {
    if (err instanceof LoadSupersededError) return; // a newer start owns the UI now
    if (activeSource !== source) return;
    activeSource = null;
    showSourceError(err instanceof Error ? err.message : String(err));
  }
}

function openClip(load: () => Promise<VideoInfo>): Promise<void> {
  return activate(fileSource, async () => {
    loadedClip = null; // the element's previous clip is being replaced
    trackLog.clear();
    const info = await load();
    loadedClip = info;
    return info;
  });
}

cameraSource.onEnded = () => {
  if (activeSource !== cameraSource) return;
  deactivate();
  showSourceError(
    'The camera stopped (unplugged, or permission revoked). Press the camera button to retry.',
  );
};

/** Shows an error with no source active: neither source button is pressed. */
function showSourceError(text: string): void {
  lastSourceKind = null; // do not retry a source that just failed on every reload
  persistSoon();
  syncSourceButtons(null);
  showMessage(text, true);
}

/** The pressed one of the Clip and Camera buttons is the active source (SPEC 6.11). */
function syncSourceButtons(kind: SourceKind | null): void {
  clipButton.setAttribute('aria-pressed', String(kind === 'file'));
  cameraButton.setAttribute('aria-pressed', String(kind === 'camera'));
}

cameraButton.addEventListener('click', () => {
  if (activeSource === cameraSource) return;
  trackLog.clear(); // the log would otherwise still hold the clip's records
  void activate(cameraSource, () => cameraSource.start());
});

// The clip button goes back to the clip that was open when the camera (or an error) took over;
// with the clip already showing, or none opened yet, it opens the file dialog.
clipButton.addEventListener('click', () => {
  if (loadedClip !== null && activeSource !== fileSource) {
    const clip = loadedClip;
    void activate(fileSource, () => Promise.resolve(clip));
  } else {
    fileInput.click();
  }
});

fileInput.addEventListener('change', () => {
  const file = fileInput.files?.[0];
  if (file !== undefined) void openClip(() => fileSource.loadFile(file));
  fileInput.value = '';
});

// Stop a file dropped anywhere else (e.g. the settings drawer) from navigating the tab to it.
for (const type of ['dragover', 'drop'] as const) {
  document.addEventListener(type, (e) => {
    e.preventDefault();
  });
}
stage.addEventListener('dragover', () => {
  stage.classList.add('drag-over');
});
stage.addEventListener('dragleave', (e) => {
  // dragleave also fires when moving onto a child element; only clear when leaving the stage.
  if (!(e.relatedTarget instanceof Node && stage.contains(e.relatedTarget))) {
    stage.classList.remove('drag-over');
  }
});
stage.addEventListener('drop', (e) => {
  stage.classList.remove('drag-over');
  const file = e.dataTransfer?.files[0];
  if (file !== undefined) void openClip(() => fileSource.loadFile(file));
});

// Dev only: ?clip=/fixtures-private/name.mp4 loads a clip served by the Vite dev server (same origin).
if (import.meta.env.DEV) {
  const clipUrl = new URLSearchParams(location.search).get('clip');
  if (clipUrl !== null) {
    const url = new URL(clipUrl, location.origin);
    if (url.origin === location.origin) void openClip(() => fileSource.loadUrl(url.href));
    else showMessage('?clip= must be a same-origin path (no external URLs).', true);
  }
}

// Dev only: ?demodash shows the round dashboard with made-up data, no round needed.
if (import.meta.env.DEV && new URLSearchParams(location.search).has('demodash')) {
  void import('./dev/demoRound').then(({ demoRound }) => {
    drillSummaryEl.hidden = false; // first: the charts are drawn at their size on screen
    dashboard.show(demoRound(videoCanvas.mirrored));
  });
}

// Dev only: ?demohistory shows Round history with made-up rounds (nothing is saved).
if (import.meta.env.DEV && new URLSearchParams(location.search).has('demohistory')) {
  void import('./dev/demoRound').then(({ demoHistory }) => {
    historyDialog.hidden = false;
    renderHistory(byId('history-body', HTMLElement), demoHistory());
  });
}

// A reload goes back to the camera if that was the source (a clip cannot be reopened by itself).
// ?clip= in dev wins.
if (
  saved.source === 'camera' &&
  !(import.meta.env.DEV && new URLSearchParams(location.search).has('clip'))
) {
  trackLog.clear();
  void activate(cameraSource, () => cameraSource.start());
}

// A first run (no saved setup, so no box for the targets to hang on) starts in practice mode: the
// next step is to throw a few and click Suggest targets.
if (saved.box === null) {
  practiceToggle.checked = true;
  practiceToggle.dispatchEvent(new Event('change'));
}

registerOfflineSupport(() => {
  toast.show('Ready to work offline');
});
