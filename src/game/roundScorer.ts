/**
 * Scores the peaks the tracker finds (SPEC 3.4) and keeps what comes of them: the stats, the
 * round's throws and arcs for its dashboard (SPEC 5.8, 8.1), the throw rate (SPEC 5.10), and the
 * early correction of the targets (SPEC 5.9). Pure: no DOM, no clock. The caller decides which peaks
 * are scored, and shows and sounds the outcome.
 */
import { identityClassIds } from '../detect/ballClasses';
import type { Peak } from '../track/peakDetector';
import type { LogRecord, ScoredTarget, TrackLog } from '../track/trackLog';
import { confirmedTracks, type Track } from '../track/trackManager';
import { ArcadeTracker, type ArcadePopup } from './arcade';
import { AutoCorrector, isWorthMoving, rebuildRun, type Shift } from './autoCorrect';
import { BallColorCounter, type BallCount } from './ballCount';
import { dropSec } from './drop';
import { evaluatePeak, type HitResult } from './hits';
import { classifyTempo, maxThrowsKept, rollingTempo, type TempoClass } from './metronome';
import { RoundTimeline, roundThrow, type RoundThrow } from './roundLog';
import { addBonus, addResult, emptyStats, summarize, type StatsSummary } from './stats';
import type { TargetEditor, TargetPair } from './targets';
import { ArcStore, buildArc } from './throwArcs';

/** What a peak is scored against. */
export interface ScoringSetup {
  targets: TargetPair;
  /** The share of the targets' radius that counts (a sniper round), else 1. */
  radiusScale: number;
  /** The metronome's BPM, or null while it is off. */
  bpm: number | null;
  /** The tracks on screen and the gravity, for the throw's arc. */
  tracks: readonly Track[];
  gravityPxPerS2: number;
}

export interface ScoredPeak {
  result: HitResult;
  /** The throw rate against the metronome; null without it, or with too few throws. */
  tempo: TempoClass | null;
  /** The arcade messages it earned; their points are already counted. */
  popups: ArcadePopup[];
}

const outcomeOf = (result: HitResult | null): 'hit' | 'miss' | 'low' =>
  result === null ? 'low' : result.hit ? 'hit' : 'miss';

const loggedTarget = (result: HitResult | null): ScoredTarget | undefined =>
  result === null
    ? undefined
    : {
        xPx: result.peak.xPx - result.dxPx,
        yPx: result.peak.yPx - result.dyPx,
        radiusPx: result.hitRadiusPx,
        distPx: result.distPx,
      };

export class RoundScorer {
  /** The arcs of the scored throws (SPEC 8.1). */
  readonly arcs = new ArcStore();
  /** Peaks by what scoring did with them, in this pass of the clip. */
  readonly peakCounts = { hit: 0, miss: 0, low: 0, off: 0 };
  private stats = emptyStats();
  /** The scored throws behind `stats`. */
  private throws_: RoundThrow[] = [];
  private readonly timeline = new RoundTimeline();
  /** The colors the tracker follows during a round: the round's ball count (SPEC 8.3). */
  private readonly colors = new BallColorCounter();
  private readonly arcade = new ArcadeTracker();
  /** The scored throws' apex times, for the rolling tempo. */
  private throwTimesSec: number[] = [];
  private readonly corrector = new AutoCorrector();
  /** The log's record of each of the run's peaks, to rewrite when they are scored again. */
  private readonly runRecords = new Map<Peak, LogRecord>();

  constructor(private readonly log: TrackLog) {}

  get summary(): StatsSummary {
    return summarize(this.stats);
  }

  get throws(): RoundThrow[] {
    return [...this.throws_];
  }

  /** Seconds of footage since the round began. */
  get elapsedSec(): number {
    return this.timeline.elapsedSec;
  }

  /** Forgets the throws and their stats; the round's time and colors go on. */
  reset(): void {
    this.stats = emptyStats();
    this.throws_ = [];
    this.throwTimesSec = [];
    this.arcade.reset();
    this.arcs.clear();
    this.corrector.clear();
    this.runRecords.clear();
  }

  resetPeakCounts(): void {
    Object.assign(this.peakCounts, { hit: 0, miss: 0, low: 0, off: 0 });
  }

  /** A round begins: its time starts at 0. `autoCorrect`: the targets may be corrected in it. */
  begin(autoCorrect: boolean): void {
    this.colors.reset();
    this.timeline.reset();
    if (autoCorrect) this.corrector.arm();
  }

  /** No correction of the targets until another round begins with it. */
  stopAutoCorrect(): void {
    this.corrector.disarm();
    this.runRecords.clear();
  }

  /** A new frame, before its peaks are scored. */
  frame(tSec: number, discontinuity: boolean): void {
    this.timeline.advance(tSec, discontinuity);
  }

  /** Counts the ball colors in a frame of the round. */
  observeBalls(tracks: readonly Track[]): void {
    const confirmed = confirmedTracks(tracks);
    if (confirmed.some((t) => t.status === 'active'))
      this.colors.observe(
        confirmed.map((t) => t.classId).filter((id) => identityClassIds.includes(id)),
      );
  }

  /** The round's ball count by the colors seen, `fallback` when they cannot tell. */
  ballsSeen(fallback: BallCount): number {
    return this.colors.detected(fallback);
  }

  /** No throw for so long that the throw rate is no longer the player's tempo (a drop or a pause). */
  tempoLost(nowSec: number): boolean {
    const lastSec = this.throwTimesSec.at(-1);
    return lastSec !== undefined && nowSec - lastSec >= dropSec;
  }

  /** A peak that is not judged (no targets, or they are off; the Start countdown; the dashboard is up). */
  skip(peak: Peak): void {
    this.peakCounts.off++;
    this.log.peak(peak, 'off');
  }

  /**
   * Judges a throw between rounds: a hit or a miss to show and sound, which counts toward nothing (no
   * points, streak, arc or tempo). Null for a low pass.
   */
  judge(peak: Peak, targets: TargetPair): HitResult | null {
    const result = evaluatePeak(peak, targets);
    this.peakCounts[outcomeOf(result)]++;
    this.log.peak(peak, outcomeOf(result), loggedTarget(result));
    return result;
  }

  /** Scores a peak; null for a low pass, which counts as neither a hit nor a miss. */
  score(peak: Peak, setup: ScoringSetup): ScoredPeak | null {
    const { targets, radiusScale, bpm } = setup;
    const result = evaluatePeak(peak, targets, { radiusScale });
    this.keepArc(peak, result !== null, setup);
    this.peakCounts[outcomeOf(result)]++;
    const record = this.log.peak(peak, outcomeOf(result), loggedTarget(result));
    const tempo = result === null || bpm === null ? null : this.tempoWith(peak, bpm);
    const popups = result === null ? [] : this.arcade.onThrow(result.hit, tempo);
    const bonus = popups.reduce((sum, p) => sum + p.points, 0);
    if (this.corrector.active) {
      const tSec = this.timeline.timeOf(peak.tSec);
      const { segment } = this.timeline;
      this.corrector.add({ peak, targets, radiusScale, result, tSec, segment, tempo, bonus });
      this.runRecords.set(peak, record);
    }
    if (result === null) return null;
    this.stats = addBonus(addResult(this.stats, result, tempo), bonus);
    this.throws_.push(roundThrow(result, this.timeline));
    return { result, tempo, popups };
  }

  /**
   * When due (early in a run, once), shifts the targets to fit the throws and scores those throws
   * again against them (SPEC 5.9). Returns the shift, or null when nothing moved.
   */
  autoCorrect(nowSec: number, targets: Pick<TargetEditor, 'circles' | 'shift'>): Shift | null {
    const { corrector, timeline, log } = this;
    corrector.checkDrop(timeline.elapsedSec);
    const due = corrector.take(timeline.elapsedSec);
    if (due === null) return null;
    const radiusPx = targets.circles?.right.radiusPx;
    if (radiusPx === undefined || !isWorthMoving(due.shift, radiusPx)) return null;
    const shift = targets.shift(due.shift.dxPx, due.shift.dyPx); // less if the frame stops it
    if (shift === null || (shift.dxPx === 0 && shift.dyPx === 0)) return null;
    const { before, after, run } = corrector.apply({ shift, from: due.from });
    ({ stats: this.stats, throws: this.throws_ } = rebuildRun(run, timeline));
    after.forEach(({ peak, result, segment }, i) => {
      const was = before[i]?.result ?? null;
      this.arcs.setCounted(peak, result !== null);
      // The counts are for this pass of the clip.
      if (segment === timeline.segment) {
        this.peakCounts[outcomeOf(was)]--;
        this.peakCounts[outcomeOf(result)]++;
      }
      const record = this.runRecords.get(peak);
      if (record !== undefined)
        log.rescorePeak(record, peak, outcomeOf(result), loggedTarget(result));
    });
    const moved = `${shift.dxPx.toFixed(0)}, ${shift.dyPx.toFixed(0)} px`;
    log.note(nowSec, `targets auto-corrected by ${moved}`);
    return shift;
  }

  /**
   * The metronome rewards the throw rate, not the beat (SPEC 5.10): the tempo of the last few
   * throws, this one included, against the BPM, whatever the phase.
   */
  private tempoWith(peak: Peak, bpm: number): TempoClass | null {
    this.throwTimesSec.push(peak.tSec);
    if (this.throwTimesSec.length > maxThrowsKept) this.throwTimesSec.shift();
    return classifyTempo(rollingTempo(this.throwTimesSec), bpm);
  }

  /**
   * Keeps the arc of a scored peak whether or not arcs are shown, since the dashboard shows them.
   * `counted` is whether the peak is a hit or a miss; auto-correct can score it again.
   */
  private keepArc(peak: Peak, counted: boolean, setup: ScoringSetup): void {
    const track = setup.tracks.find((t) => t.id === peak.trackId);
    if (track === undefined) return;
    const arc = buildArc(peak, track.trail, setup.gravityPxPerS2, { ballSizePx: track.sizePx });
    if (arc !== null) this.arcs.add(arc, counted);
  }
}
