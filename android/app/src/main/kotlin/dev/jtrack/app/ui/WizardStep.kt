package dev.jtrack.app.ui

import dev.jtrack.core.game.MIN_MARKS_FOR_SUGGESTION

private const val DRAGS =
    "drag a circle to move it, or its edge to resize it. Drag outside the circles to move both. Tap Done when they fit."

/** The steps of the setup wizard. From [SUGGEST] on, the player goes on by pressing the real button beside the picture. */
enum class WizardStep(
    /** The one line on the screen. */
    val hint: String,
    /** What is spoken, and read by TalkBack: also what the marks on the picture show. */
    val say: String,
) {
    PROP(
        "Aim the phone at where you will juggle",
        "Prop up the phone. Aim the camera at where you will juggle.",
    ),
    THROW("Start with 3 balls: throw a few times", "Start with 3 balls. Throw a few times. Nothing is scored yet."),
    SUGGEST("Tap Suggest to put the targets here", "Tap Suggest. The targets go where your throws peaked."),
    ADJUST(
        "Tap Edit targets to fit them",
        "Tap Edit targets. Then $DRAGS",
    ),
    START("Tap Start, then step back", "Tap Start, then step back. The countdown gives you time."),
}

/** The line for [step]; in [WizardStep.ADJUST] it changes once Edit targets is on, when the picture explains the drags. */
internal fun hintOf(
    step: WizardStep,
    editing: Boolean,
): String = if (step == WizardStep.ADJUST && editing) "Tap Done when the targets fit" else step.hint

/** What TalkBack reads for [step]; like [hintOf], it no longer says to tap Edit targets once that is on. */
internal fun sayOf(
    step: WizardStep,
    editing: Boolean,
): String = if (step == WizardStep.ADJUST && editing) DRAGS.replaceFirstChar { it.uppercase() } else step.say

/**
 * The step the setup is at. [propped]: the player has said the phone is in place. [throws]: the dots on screen that
 * Suggest targets can use. [editing]: Edit targets is on; [edited]: it has been on since the tutorial began, so turning
 * it off again is what ends [WizardStep.ADJUST].
 */
fun wizardStep(
    hasTargets: Boolean,
    propped: Boolean,
    throws: Int,
    editing: Boolean,
    edited: Boolean,
): WizardStep =
    when {
        hasTargets && edited && !editing -> WizardStep.START
        hasTargets -> WizardStep.ADJUST
        !propped -> WizardStep.PROP
        throws < MIN_MARKS_FOR_SUGGESTION -> WizardStep.THROW
        else -> WizardStep.SUGGEST
    }
