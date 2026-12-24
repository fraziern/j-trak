package dev.jtrack.benchmark

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Records which code a start and a round use, for app/src/main/baseline-prof.txt: Android compiles that at install. Run it
 * with -PjtrakProfile, which keeps the names (docs/android.md).
 */
@RunWith(AndroidJUnit4::class)
class BaselineProfile {
    @get:Rule
    val rule = BaselineProfileRule()

    @Test
    fun startAndRound() =
        rule.collect(packageName = PACKAGE, includeInStartupProfile = false) {
            allowCamera()
            openWithCamera()
            makeTargets()
            playRound(sec = 5)
        }
}
