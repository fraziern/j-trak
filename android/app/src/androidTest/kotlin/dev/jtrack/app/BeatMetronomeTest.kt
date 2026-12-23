package dev.jtrack.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.jtrack.app.audio.BeatMetronome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The real metronome on a device: its pulse follows the beats, and it stops cleanly. */
@RunWith(AndroidJUnit4::class)
class BeatMetronomeTest {
    private val metronome = BeatMetronome()

    /** The pulse, sampled every 10 ms for [seconds]; a beat shows as a rise from near 0 to near 1. */
    private fun rises(seconds: Double): Int {
        var rises = 0
        var wasHigh = false
        val end = System.nanoTime() + (seconds * 1e9).toLong()
        while (System.nanoTime() < end) {
            val high = metronome.pulse() > 0.5
            if (high && !wasHigh) rises++
            wasHigh = high
            Thread.sleep(10)
        }
        return rises
    }

    @Test
    fun pulsesOncePerBeatAndStops() {
        metronome.start(120.0) // two beats a second
        Thread.sleep(600) // past the first beat's start-up
        val beats = rises(3.0)
        assertTrue("$beats beats in 3 s at 120 BPM", beats in 5..7)
        assertTrue(metronome.running)
        metronome.stop()
        assertFalse(metronome.running)
        assertEquals(0.0, metronome.pulse(), 0.0)
    }

    /** From the very start: the first tick must pulse once, not from the clock and then again when it is heard. */
    @Test
    fun theFirstBeatPulsesOnce() {
        metronome.start(60.0)
        val beats = rises(1.0)
        metronome.stop()
        assertTrue("$beats pulses in the first second at 60 BPM", beats <= 1)
    }

    @Test
    fun aNewTempoTakesEffectAndARestartIsClean() {
        metronome.start(60.0)
        Thread.sleep(600)
        metronome.setBpm(240.0)
        Thread.sleep(1200) // the beat already scheduled is the last at the old tempo
        val beats = rises(2.0)
        assertTrue("$beats beats in 2 s at 240 BPM", beats in 7..9)
        metronome.start(120.0)
        metronome.onTempo = true // the tail is mixed in
        Thread.sleep(800)
        metronome.stop()
        assertEquals(0.0, metronome.pulse(), 0.0)
    }
}
