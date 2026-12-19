/**
 * The class ids of the fine-tuned ball models (SPEC 4.3, 7.3): the labeler's class list
 * (`src/labeler/ballClasses.json`, append-only), in the order `training/build_dataset.py` trains
 * them. A model with fewer classes (the shipped ones have red, green, blue, unknown) never
 * outputs the higher ids, so one list serves every model. Pure.
 */
import ballClasses from '../labeler/ballClasses.json';

/** Class name per id: red, green, blue, unknown, then purple, white, lightblue, ... */
export const ballColorNames: readonly string[] = ballClasses;

/** The class of a ball with no color of its own: an unlit LED ball. It has no identity. */
export const unknownBallName = 'unknown';

/**
 * Class ids that name a ball's identity: every color but `unknown`. The tracker's class gate and
 * ID parking use them; a box of any other class never vetoes a match.
 */
export const identityClassIds: readonly number[] = ballColorNames.flatMap((name, id) =>
  name === unknownBallName ? [] : [id],
);
