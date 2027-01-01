import { describe, expect, it } from 'vitest';
import ballClasses from '../../../shared/ballClasses.json';
import { ballColorNames, identityClassIds, unknownBallName } from './ballClasses';

describe('ball classes', () => {
  it('are the labeler list, with the shipped models ids first', () => {
    expect(ballColorNames).toEqual(ballClasses);
    expect(ballColorNames.slice(0, 4)).toEqual(['red', 'green', 'blue', 'unknown']);
  });

  it('every class but unknown has an identity', () => {
    expect(identityClassIds).toHaveLength(ballColorNames.length - 1);
    expect(identityClassIds.includes(ballColorNames.indexOf(unknownBallName))).toBe(false);
    expect(identityClassIds.slice(0, 3)).toEqual([0, 1, 2]);
  });
});
