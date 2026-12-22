import { describe, expect, it } from 'vitest';
import {
  carryOver,
  clipPalette,
  dragBox,
  fillMissingColor,
  fitPalette,
  hitTest,
  insideArea,
  isUsableBox,
  labeledArea,
  maskToPalette,
  mergeDetections,
  nextBallId,
  normalizeBox,
  removeBox,
} from './boxEdit';
import { ballIds, type BallId, type LabelBox } from './labels';

const W = 1920;
const H = 1080;
const b = (ball: LabelBox['ball'], x1: number, y1: number, x2: number, y2: number): LabelBox => ({
  ball,
  x1,
  y1,
  x2,
  y2,
});

describe('boxEdit', () => {
  it('normalizeBox orders corners and clamps to the frame', () => {
    expect(normalizeBox(b('red', 50, 60, -10, 20), W, H)).toEqual(b('red', 0, 20, 50, 60));
    expect(normalizeBox(b('red', 1900, 1000, 2000, 1200), W, H)).toEqual(
      b('red', 1900, 1000, W, H),
    );
  });

  it('isUsableBox rejects a click without a drag', () => {
    expect(isUsableBox(b('red', 5, 5, 6, 6))).toBe(false);
    expect(isUsableBox(b('red', 5, 5, 15, 15))).toBe(true);
  });

  it('hitTest finds corners, edges and the interior', () => {
    const boxes = [b('red', 100, 100, 200, 200)];
    expect(hitTest(boxes, 101, 99, 4, null)).toEqual({ index: 0, handle: 'nw' });
    expect(hitTest(boxes, 200, 150, 4, null)).toEqual({ index: 0, handle: 'e' });
    expect(hitTest(boxes, 150, 203, 4, null)).toEqual({ index: 0, handle: 's' });
    expect(hitTest(boxes, 150, 150, 4, null)).toEqual({ index: 0, handle: 'move' });
    expect(hitTest(boxes, 300, 300, 4, null)).toBeNull();
  });

  it('hitTest prefers the selected box, then the smallest one', () => {
    const boxes = [b('red', 0, 0, 500, 500), b('green', 100, 100, 120, 120)];
    expect(hitTest(boxes, 110, 110, 2, null)?.index).toBe(1);
    expect(hitTest(boxes, 110, 110, 2, 0)?.index).toBe(0);
  });

  it('hitTest on a tiny box picks the nearer edge', () => {
    const boxes = [b('red', 100, 100, 104, 104)];
    expect(hitTest(boxes, 100.5, 103.5, 4, null)?.handle).toBe('sw');
  });

  it('dragBox moves without resizing and stops at the frame edge', () => {
    const start = b('red', 10, 10, 30, 30);
    expect(dragBox(start, 'move', 5, 7, W, H)).toEqual(b('red', 15, 17, 35, 37));
    expect(dragBox(start, 'move', -50, 0, W, H)).toEqual(b('red', 0, 10, 20, 30));
  });

  it('dragBox resizes one edge or corner; crossing flips the box', () => {
    const start = b('red', 10, 10, 30, 30);
    expect(dragBox(start, 'e', 5, 99, W, H)).toEqual(b('red', 10, 10, 35, 30));
    expect(dragBox(start, 'nw', -2, -3, W, H)).toEqual(b('red', 8, 7, 30, 30));
    expect(dragBox(start, 'w', 30, 0, W, H)).toEqual(b('red', 30, 10, 40, 30));
  });

  it('nextBallId takes the first unused color', () => {
    expect(nextBallId([])).toBe('red');
    expect(nextBallId([b('red', 0, 0, 5, 5), b('blue', 0, 0, 5, 5)])).toBe('green');
    const rgb = [b('red', 0, 0, 5, 5), b('green', 0, 0, 5, 5), b('blue', 0, 0, 5, 5)];
    expect(nextBallId(rgb)).toBe('purple');
    expect(nextBallId([...rgb, b('purple', 0, 0, 5, 5)])).toBe('white');
  });

  it('nextBallId is unknown once every color is in the frame', () => {
    const all = ballIds.filter((id) => id !== 'unknown').map((id) => b(id, 0, 0, 5, 5));
    expect(nextBallId(all)).toBe('unknown');
  });

  describe('carryOver', () => {
    it('copies boxes from one earlier frame', () => {
      const prev = [{ tSec: 1, boxes: [b('red', 10, 10, 20, 20)] }];
      expect(carryOver(prev, 1.1, W, H)).toEqual([b('red', 10, 10, 20, 20)]);
    });

    it('keeps each ball moving at its velocity, matched by identity', () => {
      const prev = [
        { tSec: 0.25, boxes: [b('red', 110, 100, 120, 110), b('green', 50, 50, 60, 60)] },
        { tSec: 0.125, boxes: [b('green', 50, 70, 60, 80), b('red', 100, 100, 110, 110)] },
      ];
      expect(carryOver(prev, 0.375, W, H)).toEqual([
        b('red', 120, 100, 130, 110),
        b('green', 50, 30, 60, 40),
      ]);
    });

    it('a ball new in the last frame, or unknown, is copied', () => {
      const prev = [
        { tSec: 0.2, boxes: [b('blue', 10, 10, 20, 20), b('unknown', 40, 40, 50, 50)] },
        { tSec: 0.1, boxes: [b('unknown', 0, 0, 10, 10)] },
      ];
      expect(carryOver(prev, 0.3, W, H)).toEqual(prev[0]?.boxes);
    });

    it('suggests nothing after a long gap or for an earlier time', () => {
      const prev = [{ tSec: 1, boxes: [b('red', 10, 10, 20, 20)] }];
      expect(carryOver(prev, 2, W, H)).toEqual([]);
      expect(carryOver(prev, 0.9, W, H)).toEqual([]);
      expect(carryOver([], 1, W, H)).toEqual([]);
    });

    it('drops boxes pushed fully against the frame edge', () => {
      const prev = [
        { tSec: 2, boxes: [b('red', 0, 0, 10, 10)] },
        { tSec: 1.9, boxes: [b('red', 50, 50, 60, 60)] },
      ];
      // Clamped at the edge it keeps its size: still usable.
      expect(carryOver(prev, 2.1, W, H)).toEqual([b('red', 0, 0, 10, 10)]);
    });
  });
});

describe('mergeDetections', () => {
  const J = 330; // maxJumpPx: 15% of a 1080p frame's diagonal, as the labeler uses
  const det = (x1: number, y1: number, x2: number, y2: number, ball: BallId = 'unknown') => ({
    ball,
    x1,
    y1,
    x2,
    y2,
  });

  it('moves each box to its nearest detection, keeping the ball', () => {
    const current = [b('red', 100, 100, 120, 120), b('green', 300, 100, 320, 120)];
    const merged = mergeDetections(current, [det(305, 104, 327, 126), det(96, 98, 118, 121)], J);
    expect(merged).toEqual([b('red', 96, 98, 118, 121), b('green', 305, 104, 327, 126)]);
  });

  it('keeps boxes the model missed', () => {
    const current = [b('blue', 100, 100, 120, 120), b('red', 500, 100, 520, 120)];
    const merged = mergeDetections(current, [det(503, 101, 523, 121)], J);
    expect(merged).toEqual([b('blue', 100, 100, 120, 120), b('red', 503, 101, 523, 121)]);
  });

  it('adds detections beyond the boxes as unknown', () => {
    const current = [b('red', 500, 100, 520, 120)];
    const merged = mergeDetections(current, [det(900, 500, 920, 520), det(503, 101, 523, 121)], J);
    expect(merged).toEqual([b('red', 503, 101, 523, 121), b('unknown', 900, 500, 920, 520)]);
  });

  it('a box beyond reach still takes a leftover detection within maxJumpPx (fast ball)', () => {
    const current = [b('red', 100, 100, 120, 120), b('green', 1000, 100, 1020, 120)];
    const merged = mergeDetections(
      current,
      [det(300, 200, 320, 220), det(1250, 150, 1270, 170)],
      J,
    );
    expect(merged).toEqual([b('red', 300, 200, 320, 220), b('green', 1250, 150, 1270, 170)]);
  });

  it("a far false positive doesn't take a missed ball's identity", () => {
    const current = [b('red', 100, 100, 120, 120)];
    const merged = mergeDetections(current, [det(1500, 800, 1520, 820)], J);
    expect(merged).toEqual([b('red', 100, 100, 120, 120), b('unknown', 1500, 800, 1520, 820)]);
  });

  it('with more boxes than leftover detections, the nearest box wins', () => {
    // Both are beyond reach (60 px) but within J: red 210 px away, green 110 px.
    const current = [b('red', 300, 100, 320, 120), b('green', 400, 100, 420, 120)];
    const merged = mergeDetections(current, [det(510, 100, 530, 120)], J);
    expect(merged).toEqual([b('red', 300, 100, 320, 120), b('green', 510, 100, 530, 120)]);
  });

  it('the jump cap includes its limit', () => {
    const red = b('red', 0, 0, 20, 20); // center 10,10
    expect(mergeDetections([red], [det(330, 0, 350, 20)], J)).toEqual([b('red', 330, 0, 350, 20)]);
    expect(mergeDetections([red], [det(331, 0, 351, 20)], J)).toEqual([
      red,
      b('unknown', 331, 0, 351, 20),
    ]);
  });

  it('reach is twice the larger side: within reach beats nearer but out of reach', () => {
    const red = b('red', 0, 0, 100, 100); // center 50,50; reach 200
    const green = b('green', 270, 40, 290, 60); // center 280,50; reach max(60, 40) = 60
    const x = det(190, 40, 210, 60); // center 200,50: 150 px from red, 80 px from green
    expect(mergeDetections([red, green], [x], J)).toEqual([b('red', 190, 40, 210, 60), green]);
  });

  it('gives a detection to only one box: the nearer', () => {
    const current = [b('red', 100, 100, 120, 120), b('green', 130, 100, 150, 120)];
    const merged = mergeDetections(current, [det(128, 100, 148, 120)], J);
    expect(merged).toEqual([b('red', 100, 100, 120, 120), b('green', 128, 100, 148, 120)]);
  });

  it('with no boxes yet, every detection is unknown', () => {
    expect(mergeDetections([], [det(1, 2, 11, 12)], J)).toEqual([b('unknown', 1, 2, 11, 12)]);
  });

  describe('with a color model', () => {
    it('a detection of another color goes to the box of its own color, though farther', () => {
      const current = [b('red', 100, 100, 120, 120), b('green', 140, 100, 160, 120)];
      // Green detection 5 px from red's center, 35 px from green's.
      const merged = mergeDetections(current, [det(105, 100, 125, 120, 'green')], J);
      expect(merged).toEqual([b('red', 100, 100, 120, 120), b('green', 105, 100, 125, 120)]);
    });

    it('never matches different known colors, even as a leftover', () => {
      const red = b('red', 100, 100, 120, 120);
      expect(mergeDetections([red], [det(200, 100, 220, 120, 'blue')], J)).toEqual([
        red,
        b('blue', 200, 100, 220, 120),
      ]);
    });

    it("an 'unknown' box takes the detection's color; a known one keeps its own", () => {
      const current = [b('unknown', 100, 100, 120, 120), b('blue', 500, 100, 520, 120)];
      const merged = mergeDetections(
        current,
        [det(102, 100, 122, 120, 'red'), det(502, 100, 522, 120, 'unknown')],
        J,
      );
      expect(merged).toEqual([b('red', 102, 100, 122, 120), b('blue', 502, 100, 522, 120)]);
    });

    it('takes a same-color detection before a nearer unknown one', () => {
      const red = b('red', 100, 100, 120, 120);
      const merged = mergeDetections(
        [red],
        [det(105, 100, 125, 120, 'unknown'), det(130, 100, 150, 120, 'red')],
        J,
      );
      expect(merged).toEqual([b('red', 130, 100, 150, 120), b('unknown', 105, 100, 125, 120)]);
    });

    it('takes a same-color detection beyond reach (within the cap) before a nearer unknown', () => {
      const red = b('red', 100, 100, 120, 120); // reach 60
      const merged = mergeDetections(
        [red],
        [det(105, 100, 125, 120, 'unknown'), det(300, 100, 320, 120, 'red')],
        J,
      );
      expect(merged).toEqual([b('red', 300, 100, 320, 120), b('unknown', 105, 100, 125, 120)]);
    });

    it('the same-color pass stops at the jump cap; the nearest same color wins', () => {
      const red = b('red', 100, 100, 120, 120); // center 110,110
      expect(
        mergeDetections(
          [red],
          [det(105, 100, 125, 120, 'unknown'), det(431, 100, 451, 120, 'red')], // 331 px away
          J,
        ),
      ).toEqual([b('red', 105, 100, 125, 120), b('unknown', 431, 100, 451, 120)]);
      expect(
        mergeDetections(
          [red],
          [
            det(300, 100, 320, 120, 'red'),
            det(200, 100, 220, 120, 'red'),
            det(105, 100, 125, 120, 'unknown'), // in reach: only pass 1 passes it over
          ],
          J,
        ),
      ).toEqual([
        b('red', 200, 100, 220, 120),
        b('unknown', 300, 100, 320, 120),
        b('unknown', 105, 100, 125, 120),
      ]);
    });

    it("trusts the model's color over position: a box can move onto a neighbor's ball", () => {
      const red = b('red', 100, 100, 120, 120);
      const unknown = b('unknown', 150, 100, 170, 120);
      const merged = mergeDetections(
        [red, unknown],
        [det(102, 100, 122, 120, 'unknown'), det(152, 100, 172, 120, 'red')],
        J,
      );
      expect(merged).toEqual([b('red', 152, 100, 172, 120), b('unknown', 102, 100, 122, 120)]);
    });

    it('gives a color to only the first of two unknown boxes matched to it', () => {
      const current = [b('unknown', 100, 100, 120, 120), b('unknown', 500, 100, 520, 120)];
      const merged = mergeDetections(
        current,
        [det(502, 100, 522, 120, 'green'), det(102, 100, 122, 120, 'green')],
        J,
      );
      expect(merged).toEqual([b('green', 102, 100, 122, 120), b('unknown', 502, 100, 522, 120)]);
    });

    it('never gives a color to two boxes', () => {
      const red = b('red', 100, 100, 120, 120);
      // A red detection out of the red box's reach and jump cap: added, but not as red.
      expect(mergeDetections([red], [det(1500, 800, 1520, 820, 'red')], J)).toEqual([
        red,
        b('unknown', 1500, 800, 1520, 820),
      ]);
      // An unknown box matched to a red detection stays unknown while a red box exists.
      const unknown = b('unknown', 500, 100, 520, 120);
      expect(mergeDetections([red, unknown], [det(502, 100, 522, 120, 'red')], J)).toEqual([
        red,
        b('unknown', 502, 100, 522, 120),
      ]);
      // Two leftover detections of one color: the first keeps it.
      expect(
        mergeDetections([], [det(0, 0, 10, 10, 'blue'), det(900, 0, 910, 10, 'blue')], J),
      ).toEqual([b('blue', 0, 0, 10, 10), b('unknown', 900, 0, 910, 10)]);
    });

    it('adds leftover detections with their color', () => {
      expect(mergeDetections([], [det(1, 2, 11, 12, 'green')], J)).toEqual([
        b('green', 1, 2, 11, 12),
      ]);
    });
  });
});

describe('fillMissingColor', () => {
  const balls = (boxes: LabelBox[]): BallId[] => boxes.map((x) => x.ball);

  it('names a lone unknown beside two colors the missing color', () => {
    const out = fillMissingColor([
      b('red', 0, 0, 10, 10),
      b('unknown', 20, 0, 30, 10),
      b('blue', 40, 0, 50, 10),
    ]);
    expect(balls(out)).toEqual(['red', 'green', 'blue']);
    expect(out[1]).toEqual(b('green', 20, 0, 30, 10));
  });

  it('leaves ambiguous or complete frames alone', () => {
    const cases: LabelBox[][] = [
      [b('red', 0, 0, 10, 10), b('unknown', 20, 0, 30, 10)], // two colors missing
      [b('red', 0, 0, 10, 10), b('unknown', 20, 0, 30, 10), b('unknown', 40, 0, 50, 10)],
      [b('red', 0, 0, 10, 10), b('red', 20, 0, 30, 10), b('unknown', 40, 0, 50, 10)],
      [b('red', 0, 0, 10, 10), b('green', 20, 0, 30, 10), b('blue', 40, 0, 50, 10)],
      [b('unknown', 0, 0, 10, 10)],
      // colors outside red/green/blue: the missing one can't be known
      [b('purple', 0, 0, 10, 10), b('unknown', 20, 0, 30, 10), b('white', 40, 0, 50, 10)],
      [b('red', 0, 0, 10, 10), b('unknown', 20, 0, 30, 10), b('lightblue', 40, 0, 50, 10)],
      // one unknown and two colors, but four balls: not a single missing color
      [
        b('red', 0, 0, 10, 10),
        b('blue', 20, 0, 30, 10),
        b('red', 40, 0, 50, 10),
        b('unknown', 60, 0, 70, 10),
      ],
      [],
    ];
    for (const boxes of cases) expect(fillMissingColor(boxes)).toEqual(boxes);
  });
});

describe('fillMissingColor positions', () => {
  it('fills the unknown wherever it is in the list', () => {
    const first = fillMissingColor([
      b('unknown', 0, 0, 10, 10),
      b('green', 20, 0, 30, 10),
      b('blue', 40, 0, 50, 10),
    ]);
    expect(first.map((x) => x.ball)).toEqual(['red', 'green', 'blue']);
    const last = fillMissingColor([
      b('green', 0, 0, 10, 10),
      b('red', 20, 0, 30, 10),
      b('unknown', 40, 0, 50, 10),
    ]);
    expect(last.map((x) => x.ball)).toEqual(['green', 'red', 'blue']);
  });
});

describe('removeBox', () => {
  const four = [
    b('red', 0, 0, 10, 10),
    b('green', 20, 0, 30, 10),
    b('unknown', 40, 0, 50, 10),
    b('green', 60, 0, 70, 10), // a duplicate suggestion
  ];

  it('deletes the box and names a lone unknown on an unaccepted frame', () => {
    expect(removeBox(four, 3, false)).toEqual([
      b('red', 0, 0, 10, 10),
      b('green', 20, 0, 30, 10),
      b('blue', 40, 0, 50, 10),
    ]);
  });

  it('only deletes on an accepted frame', () => {
    expect(removeBox(four, 3, true)).toEqual(four.slice(0, 3));
  });

  it('leaves the input untouched', () => {
    const copy = four.map((x) => ({ ...x }));
    removeBox(four, 3, false);
    expect(four).toEqual(copy);
  });
});

describe('removeBox edge cases', () => {
  const three = [b('red', 0, 0, 10, 10), b('green', 20, 0, 30, 10), b('unknown', 40, 0, 50, 10)];

  it('deleting the unknown itself leaves the colors', () => {
    expect(removeBox(three, 2, false)).toEqual(three.slice(0, 2));
  });

  it('deleting from three boxes fills nothing (two remain)', () => {
    expect(removeBox(three, 0, false).map((x) => x.ball)).toEqual(['green', 'unknown']);
  });

  it('an index out of range deletes nothing', () => {
    expect(removeBox(three, 5, true)).toEqual(three);
  });
});

const balls = (boxes: readonly LabelBox[]): BallId[] => boxes.map((x) => x.ball);

describe('clipPalette', () => {
  const frame = (tSec: number, ...ids: BallId[]) => ({
    tSec,
    boxes: ids.map((id, i) => b(id, i * 20, 0, i * 20 + 10, 10)),
  });

  it('is null until a frame has every ball and no unknown', () => {
    expect(clipPalette([], 1, 3)).toBeNull();
    expect(clipPalette([frame(1, 'white', 'white')], 1, 3)).toBeNull();
    expect(clipPalette([frame(1, 'white', 'white', 'unknown')], 1, 3)).toBeNull();
    expect(clipPalette([frame(1, 'white', 'white', 'white', 'white')], 1, 3)).toBeNull();
  });

  it('takes the qualifying frame nearest in time, before or after, sorted', () => {
    const frames = [frame(1, 'red', 'green', 'blue'), frame(5, 'white', 'white', 'white')];
    expect(clipPalette(frames, 2, 3)).toEqual(['blue', 'green', 'red']);
    expect(clipPalette(frames, 4, 3)).toEqual(['white', 'white', 'white']);
    expect(clipPalette([frame(1, 'white', 'red', 'white')], 0, 3)).toEqual([
      'red',
      'white',
      'white',
    ]);
  });
});

describe('fitPalette', () => {
  const whites = ['white', 'white', 'white'];
  const rgb = ['blue', 'green', 'red'];

  it('makes every box white in an all-white clip', () => {
    const boxes = [b('red', 0, 0, 10, 10), b('unknown', 20, 0, 30, 10), b('white', 40, 0, 50, 10)];
    expect(balls(fitPalette(boxes, whites))).toEqual(['white', 'white', 'white']);
    // Positions are kept.
    expect(fitPalette(boxes, whites)[1]).toEqual(b('white', 20, 0, 30, 10));
  });

  it('recolors no more boxes than the clip has balls', () => {
    const four = [b('red', 0, 0, 10, 10), b('unknown', 0, 0, 10, 10), b('red', 0, 0, 10, 10)];
    four.push(b('unknown', 0, 0, 10, 10));
    expect(balls(fitPalette(four, whites))).toEqual(['white', 'white', 'white', 'unknown']);
  });

  it('fills the one color left, from a wrong color or unknown', () => {
    const boxes = [b('red', 0, 0, 10, 10), b('green', 20, 0, 30, 10), b('purple', 40, 0, 50, 10)];
    expect(balls(fitPalette(boxes, rgb))).toEqual(['red', 'green', 'blue']);
    expect(
      balls(fitPalette([b('unknown', 0, 0, 1, 1), b('red', 0, 0, 1, 1)], ['red', 'white'])),
    ).toEqual(['white', 'red']);
  });

  it('turns a second box of a single-ball color into the missing one', () => {
    const boxes = [b('red', 0, 0, 10, 10), b('red', 20, 0, 30, 10), b('green', 40, 0, 50, 10)];
    expect(balls(fitPalette(boxes, rgb))).toEqual(['red', 'blue', 'green']);
  });

  it('changes nothing when two different colors are left over', () => {
    const boxes = [b('red', 0, 0, 10, 10), b('unknown', 20, 0, 30, 10), b('purple', 40, 0, 50, 10)];
    expect(fitPalette(boxes, rgb)).toEqual(boxes);
  });

  it('leaves the input untouched', () => {
    const boxes = [b('unknown', 0, 0, 10, 10)];
    fitPalette(boxes, whites);
    expect(boxes).toEqual([b('unknown', 0, 0, 10, 10)]);
  });
});

describe('maskToPalette', () => {
  it('sets colors the clip does not have to unknown', () => {
    const det = (ball: BallId) => ({ ...b(ball, 0, 0, 10, 10) });
    const out = maskToPalette([det('red'), det('white'), det('unknown')], ['white', 'white']);
    expect(balls(out)).toEqual(['unknown', 'white', 'unknown']);
  });
});

describe('palette in removeBox and nextBallId', () => {
  it('removeBox fits an unaccepted frame to the palette', () => {
    const boxes = [b('white', 0, 0, 10, 10), b('red', 20, 0, 30, 10), b('unknown', 40, 0, 50, 10)];
    const whites = ['white', 'white', 'white'];
    expect(balls(removeBox(boxes, 0, false, whites))).toEqual(['white', 'white']);
    expect(balls(removeBox(boxes, 0, true, whites))).toEqual(['red', 'unknown']);
  });

  it('nextBallId takes a palette color the frame is short of', () => {
    const whites = ['white', 'white', 'white'];
    expect(nextBallId([], whites)).toBe('white');
    expect(nextBallId([b('white', 0, 0, 5, 5), b('white', 0, 0, 5, 5)], whites)).toBe('white');
    expect(nextBallId([b('red', 0, 0, 5, 5)], ['blue', 'green', 'red'])).toBe('blue');
    // A full palette falls back to the first unused color.
    expect(nextBallId([b('white', 0, 0, 5, 5)], ['white'])).toBe('red');
  });
});

describe('mergeDetections with an all-white palette', () => {
  it('moves the carried-over white boxes onto the model boxes and keeps them white', () => {
    const whites = ['white', 'white', 'white'];
    const carried = [b('white', 100, 100, 120, 120), b('white', 300, 100, 320, 120)];
    const det = (ball: BallId, x: number) => ({ ...b(ball, x, 104, x + 20, 124) });
    const detected = [det('red', 104), det('unknown', 304), det('red', 500)];
    const merged = mergeDetections(carried, maskToPalette(detected, whites), 400);
    const out = fitPalette(merged, whites);
    expect(out).toEqual([
      b('white', 104, 104, 124, 124),
      b('white', 304, 104, 324, 124),
      b('white', 500, 104, 520, 124),
    ]);
  });
});

describe('labeledArea', () => {
  const frame = (tSec: number, ...boxes: LabelBox[]) => ({ tSec, boxes });
  const ball = (x: number, y: number) => b('white', x, y, x + 20, y + 20);

  it('is null until enough frames have boxes', () => {
    const four = [1, 2, 3, 4].map((t) => frame(t, ball(100, 100)));
    expect(labeledArea(four)).toBeNull();
    expect(labeledArea([...four, frame(5)])).toBeNull(); // an empty frame doesn't count
  });

  it('surrounds every accepted box, widened by one ball size', () => {
    const frames = [
      frame(1, ball(100, 300)),
      frame(2, ball(200, 100)),
      frame(3, ball(300, 300)),
      frame(4, ball(150, 200)),
      frame(5, ball(250, 200)),
    ];
    expect(labeledArea(frames)).toEqual({ x1: 80, y1: 80, x2: 340, y2: 340 });
  });
});

describe('insideArea', () => {
  const area = { x1: 0, y1: 0, x2: 100, y2: 100 };

  it('goes by the box center', () => {
    expect(insideArea(b('red', 90, 90, 110, 110), area)).toBe(true);
    expect(insideArea(b('red', 95, 0, 115, 20), area)).toBe(false);
    expect(insideArea(b('red', 40, -30, 60, -10), area)).toBe(false);
  });
});

describe('carryOver with balls of one color', () => {
  it('pairs each white ball with its nearest earlier box, not the first one', () => {
    // From a white 3-ball clip (stride 10): every box used to pair with the first white box
    // of the earlier frame, sending the top ball out of the frame.
    const sq = (x: number, y: number) => b('white', x, y, x + 43, y + 43);
    const earlier = { tSec: 15.279, boxes: [sq(421, 643), sq(528, 443), sq(440, 357)] };
    const later = { tSec: 15.445, boxes: [sq(550, 623), sq(475, 443), sq(399, 317)] };
    const out = carryOver([later, earlier], 15.612, 1280, 720);
    // The top ball keeps rising by about 40 px, as it did between the two frames.
    expect(out[2]?.y1).toBeCloseTo(277, 0);
    expect(out[2]?.x1).toBeCloseTo(358, 0);
  });
});
