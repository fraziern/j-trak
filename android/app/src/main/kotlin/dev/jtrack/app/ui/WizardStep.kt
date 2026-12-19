package dev.jtrack.app.ui

import dev.jtrack.core.game.MIN_MARKS_FOR_SUGGESTION

/** The steps of the setup wizard, one tap each. */
enum class WizardStep(
    val say: String,
) {
    PROP("Prop the phone and step back"),
    THROW("Throw a few times"),
    SUGGEST("Now set the targets"),
    START("Ready. Press start"),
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
