package dev.jtrack.app.ui

import dev.jtrack.core.game.MIN_MARKS_FOR_SUGGESTION
import org.junit.Assert.assertEquals
import org.junit.Test

class WizardStepTest {
    private fun step(
        hasTargets: Boolean = false,
        propped: Boolean = true,
        throws: Int = 0,
        editing: Boolean = false,
        edited: Boolean = false,
    ) = wizardStep(hasTargets, propped, throws, editing, edited)

    @Test
    fun goesThroughAllFiveSteps() {
        assertEquals(WizardStep.PROP, step(propped = false))
        assertEquals(WizardStep.THROW, step())
        assertEquals(WizardStep.SUGGEST, step(throws = MIN_MARKS_FOR_SUGGESTION))
        assertEquals(WizardStep.ADJUST, step(hasTargets = true, throws = 9))
        assertEquals(WizardStep.ADJUST, step(hasTargets = true, throws = 9, editing = true, edited = true))
        assertEquals(WizardStep.START, step(hasTargets = true, throws = 9, edited = true))
    }
}
