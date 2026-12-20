package dev.jtrack.core.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class WavTest {
    private fun pack(name: String): ByteArray = File("../../public/sounds/$name.wav").readBytes()

    @Test
    fun theSoundPackFilesAreRead() {
        for (name in listOf("tosses", "streak", "groove")) {
            val wav = parseWav(pack(name))
            assertNotNull(name, wav)
            assertEquals(44100, wav!!.sampleRate)
            assertTrue(name, wav.samples.size > 4000)
            assertTrue(name, wav.samples.any { it.toInt() != 0 })
        }
    }

    @Test
    fun theMissSoundIsEightBitAndComesOutSixteen() {
        val wav = parseWav(pack("misses"))!!
        assertEquals(11025, wav.sampleRate)
        assertEquals(0x329, wav.samples.size)
        // The first byte is 0x7a, 6 under the 8-bit center 0x80, scaled to 16 bits.
        assertEquals(-6 * 256, wav.samples[0].toInt())
    }

    @Test
    fun somethingElseIsNotASound() {
        assertNull(parseWav(ByteArray(4)))
        assertNull(parseWav("RIFFxxxxWAVEfmt ".toByteArray()))
        assertNull(parseWav(ByteArray(64)))
    }
}
