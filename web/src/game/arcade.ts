/**
 * Arcade popups (SPEC 5.11): the messages that pop up for throw and streak milestones and tempo
 * milestones and tempo streaks. Pure: no DOM, no audio, no clock. The tracker sees each scored
 * throw and says which popups it earns.
 */
import type { TempoClass } from './metronome';

/** What a popup is for; the sound pack plays a sound by it and the style colors it. */
export type ArcadeKind = 'tosses' | 'streak' | 'groove';

export interface ArcadePopup {
  kind: ArcadeKind;
  text: string;
  /** Bonus points the message awards (Points mode); 0 for none. */
  points: number;
}

/** Points for an in-the-groove or an in-a-row message. */
export const arcadeBonusPoints = 100;

/** The first milestones; after the last one, every `milestoneStep`. */
const milestones = [10, 25, 50, 100];
const milestoneStep = 50;
/** Consecutive on-tempo throws that earn "In the groove", then each `grooveStep` after. */
export const grooveAt = 10;
const grooveStep = 25;

export function isMilestone(n: number): boolean {
  if (!Number.isInteger(n) || n <= 0) return false;
  if (milestones.includes(n)) return true;
  const last = milestones[milestones.length - 1] ?? 0;
  return n > last && n % milestoneStep === 0;
}

/** Hit streaks are called out only at multiples of 50. */
export function isStreakMilestone(n: number): boolean {
  return Number.isInteger(n) && n > 0 && n % 50 === 0;
}

export function isGroove(run: number): boolean {
  return run === grooveAt || (run > grooveAt && (run - grooveAt) % grooveStep === 0);
}

/** One round's popups. `reset()` at the start of a round. */
export class ArcadeTracker {
  private tosses = 0;
  private streak = 0;
  private grooveRun = 0;

  reset(): void {
    this.tosses = 0;
    this.streak = 0;
    this.grooveRun = 0;
  }

  /** A scored throw (a hit or a miss; not a low pass) and how the throw rate stood. */
  onThrow(hit: boolean, tempo: TempoClass | null): ArcadePopup[] {
    const popups: ArcadePopup[] = [];
    this.tosses++;
    this.streak = hit ? this.streak + 1 : 0;
    this.grooveRun = tempo === 'onTempo' ? this.grooveRun + 1 : 0;
    if (isGroove(this.grooveRun))
      popups.push({
        kind: 'groove',
        text: `IN THE GROOVE! +${String(arcadeBonusPoints)}`,
        points: arcadeBonusPoints,
      });
    if (hit && isStreakMilestone(this.streak))
      popups.push({
        kind: 'streak',
        text: `${String(this.streak)} IN A ROW! +${String(arcadeBonusPoints)}`,
        points: arcadeBonusPoints,
      });
    if (isMilestone(this.tosses))
      popups.push({ kind: 'tosses', text: `${String(this.tosses)} TOSSES!`, points: 0 });
    return popups;
  }
}
