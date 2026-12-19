package dev.jtrack.core.detect

/**
 * The class ids of the fine-tuned ball models: the labeler's class list (`src/detect/ballClasses.json`, append-only),
 * in training order. A model with fewer classes never outputs the higher ids, so one list serves every model.
 * `BallClassesTest` compares this list with that JSON file, so the two cannot drift apart.
 */
val ballColorNames: List<String> = listOf("red", "green", "blue", "unknown", "purple", "white", "lightblue")

/** The class of a ball with no color of its own: an unlit LED ball. It has no identity. */
const val UNKNOWN_BALL_NAME = "unknown"

/** Class ids that name a ball's identity: every color but `unknown`. */
val identityClassIds: List<Int> = ballColorNames.withIndex().filter { it.value != UNKNOWN_BALL_NAME }.map { it.index }
