import { describe, expect, it } from 'vitest';
import { storedRound, type FinishedRound } from './finishedRound';
import { parseRound } from './history';
import { parseDetail } from './roundDetail';
import { sampleDetail } from './testRounds';

const finished = (change: Partial<FinishedRound> = {}): FinishedRound => {
  const { throws, mode, mirrored, targets, frame, stillUrl, arcs, summary } = sampleDetail();
  return {
    ...{ throws, mode, mirrored, targets, frame, stillUrl, arcs },
    summary: { ...summary, scored: 3, hits: 2, totalScore: 150, onTempo: 2, fast: 1 },
    endedAtMs: 1000,
    durationSec: 30,
    plannedSec: 30,
    footageSec: 29.5,
    bpm: 0,
    patternText: '',
    ballsSeen: 3,
    ...change,
  };
};

describe('storedRound', () => {
  it('makes a record and a detail that read back as they were', () => {
    const { record, detail } = storedRound(finished());
    expect(record).toMatchObject({ points: 150, hits: 2, throws: 3, balls: 3, plannedSec: 30 });
    expect(record).not.toHaveProperty('pattern');
    expect(record).not.toHaveProperty('metronome');
    expect(parseRound(JSON.parse(JSON.stringify(record)))).toEqual(record);
    expect(parseDetail(JSON.parse(JSON.stringify(detail)))).toEqual(detail);
  });

  it('believes a siteswap over the colors, but not a pattern’s name', () => {
    expect(storedRound(finished({ patternText: ' 552 ' })).record).toMatchObject({
      pattern: '552',
      balls: 4,
    });
    expect(storedRound(finished({ patternText: 'Mills Mess' })).record.balls).toBe(3);
  });

  it('keeps the tempo only of a round with the metronome', () => {
    const { record, detail } = storedRound(finished({ bpm: 180 }));
    expect(record.metronome).toMatchObject({ bpm: 180, onTempo: 2, fast: 1 });
    expect(detail.metronomeBpm).toBe(180);
    expect(storedRound(finished()).detail).not.toHaveProperty('metronomeBpm');
  });

  it('lasts until the last throw, which can be scored after the clock stopped', () => {
    const [first] = sampleDetail().throws;
    if (first === undefined) throw new Error('the sample has no throws');
    const late = [{ ...first, tSec: 29.8 }];
    expect(storedRound(finished({ throws: late })).detail.endSec).toBe(29.8);
    expect(storedRound(finished({ throws: late, footageSec: 30 })).detail.endSec).toBe(30);
    expect(storedRound(finished({ throws: [], footageSec: 0.2 })).detail.endSec).toBe(1);
  });
});
