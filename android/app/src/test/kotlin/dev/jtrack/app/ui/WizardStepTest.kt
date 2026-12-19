package dev.jtrack.app.ui

import dev.jtrack.core.game.MIN_MARKS_FOR_SUGGESTION
import org.junit.Assert.assertEquals
import org.junit.Test

class WizardStepTest {
    @Test
    fun goesThroughAllFourSteps() {
        assertEquals(WizardStep.PROP, wizardStep(hasTargets = false, propped = false, practiceThrows = 0))
        assertEquals(WizardStep.THROW, wizardStep(hasTargets = false, propped = true, practiceThrows = 0))
        assertEquals(
            WizardStep.SUGGEST,
            wizardStep(hasTargets = false, propped = true, practiceThrows = MIN_MARKS_FOR_SUGGESTION),
        )
        assertEquals(WizardStep.START, wizardStep(hasTargets = true, propped = true, practiceThrows = 9))
    }
}
