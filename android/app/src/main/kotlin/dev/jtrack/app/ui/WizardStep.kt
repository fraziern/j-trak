package dev.jtrack.app.ui

import dev.jtrack.core.game.MIN_MARKS_FOR_SUGGESTION

/** The steps of the setup wizard, one tap each. */
enum class WizardStep(
    val say: String,
    /** The smaller line under it. */
    val detail: String,
) {
    PROP("Prop the phone and step back", "Stand where the camera sees your whole pattern."),
    THROW("Throw a few times", "Nothing is scored yet. Each throw leaves a dot at its peak."),
    SUGGEST("Now set the targets", "They go where your throws peaked."),
    START("Ready. Press start", "Hit the circles with the top of each throw."),
}

/**
 * The step the setup is at. [propped]: the player has said the phone is in place. Practice being on does not say so,
 * since the app starts in Practice.
 */
fun wizardStep(
    hasTargets: Boolean,
    propped: Boolean,
    practiceThrows: Int,
): WizardStep =
    when {
        hasTargets -> WizardStep.START
        !propped -> WizardStep.PROP
        practiceThrows < MIN_MARKS_FOR_SUGGESTION -> WizardStep.THROW
        else -> WizardStep.SUGGEST
    }
