package dev.jtrack.core.labeler

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Translated from `src/labeler/mp4Index.test.ts`, with the same tiny MP4 box writer. */
class Mp4IndexTest {
    private fun u32(n: Long): List<Byte> = listOf(24, 16, 8, 0).map { ((n shr it) and 0xff).toByte() }

    private fun i32(n: Int): List<Byte> = u32(n.toLong() and 0xffffffffL)

    private fun fourcc(t: String): List<Byte> = t.map { it.code.toByte() }

    private fun box(
        type: String,
        vararg payload: List<Byte>,
    ): List<Byte> {
        val body = payload.flatMap { it }
        return u32(8L + body.size) + fourcc(type) + body
    }

    private fun header(
        type: String,
        timescale: Long,
    ) = box(type, u32(0), u32(0), u32(0), u32(timescale), u32(0))

    private fun hdlr(handler: String) = box("hdlr", u32(0), u32(0), fourcc(handler))

    private fun trak(
        handler: String,
        timescale: Long,
        stts: List<Pair<Long, Long>>,
        ctts: List<Pair<Long, Int>>? = null,
        elst: List<Pair<Long, Int>>? = null,
    ): List<Byte> {
        val sttsBox = box("stts", u32(0), u32(stts.size.toLong()), stts.flatMap { (c, d) -> u32(c) + u32(d) })
        val cttsEntries = ctts.orEmpty().flatMap { (c, o) -> u32(c) + i32(o) }
        val cttsBox = if (ctts == null) emptyList() else box("ctts", u32(0), u32(ctts.size.toLong()), cttsEntries)
        val elstEntries = elst.orEmpty().flatMap { (dur, mt) -> u32(dur) + i32(mt) + u32(0x10000) }
        val elstBox = if (elst == null) emptyList() else box("elst", u32(0), u32(elst.size.toLong()), elstEntries)
        val edts = if (elst == null) emptyList() else box("edts", elstBox)
        return box(
            "trak",
            edts,
            box("mdia", header("mdhd", timescale), hdlr(handler), box("minf", box("stbl", sttsBox, cttsBox))),
        )
    }

    private fun moov(vararg traks: List<Byte>): ByteArray = box("moov", header("mvhd", 1000), *traks).toByteArray()

    private fun assertTimes(
        expected: List<Double>,
        actual: List<Double>,
    ) {
        assertEquals(expected.size, actual.size)
        expected.zip(actual).forEach { (e, a) -> assertEquals(e, a, 1e-12) }
    }

    @Test
    fun readsVariableFrameDurationsOfTheVideoTrackSkippingOtherTracks() {
        val times =
            frameTimesFromMoov(
                moov(
                    trak("soun", 48000, listOf(10L to 1024L)),
                    trak("vide", 90000, listOf(2L to 1500L, 1L to 4500L, 2L to 1520L)),
                ),
            )
        assertTimes(listOf(0, 1500, 3000, 7500, 9020).map { it / 90000.0 }, times)
    }

    @Test
    fun appliesBFrameCompositionOffsetsAndTheEditListStart() {
        val times =
            frameTimesFromMoov(
                moov(
                    trak(
                        "vide",
                        1000,
                        listOf(4L to 100L),
                        listOf(1L to 100, 1L to 400, 1L to 100, 1L to 100),
                        listOf(
                            500L to 100,
                        ),
                    ),
                ),
            )
        assertTimes(listOf(0.0, 0.2, 0.3, 0.4), times)
    }

    @Test
    fun aLeadingEmptyEditDelaysTheStart() {
        val times = frameTimesFromMoov(moov(trak("vide", 600, listOf(2L to 10L), elst = listOf(50L to -1, 1000L to 0))))
        assertEquals(0.05, times[0], 1e-9)
        assertEquals(0.05 + 10.0 / 600, times[1], 1e-9)
    }

    @Test
    fun dropsFramesAfterTheEditEndsAndNegativeOffsetsWork() {
        val times =
            frameTimesFromMoov(
                moov(
                    trak(
                        "vide",
                        1000,
                        listOf(4L to 100L),
                        listOf(1L to 0, 1L to 200, 1L to -100, 1L to -100),
                        listOf(
                            300L to 0,
                        ),
                    ),
                ),
            )
        assertTimes(listOf(0.0, 0.1, 0.2), times)
    }

    @Test
    fun rejectsFilesWithoutAVideoTrackOrAMoov() {
        val noVideo =
            assertThrows(
                IllegalArgumentException::class.java,
            ) { frameTimesFromMoov(moov(trak("soun", 1, emptyList()))) }
        assertTrue(noVideo.message.orEmpty().contains("no video track"))
        val noMoov =
            assertThrows(IllegalArgumentException::class.java) { frameTimesFromMoov(box("free", u32(0)).toByteArray()) }
        assertTrue(noMoov.message.orEmpty().contains("moov"))
    }

    @Test
    fun readMoovSkipsOtherTopLevelBoxesIncluding64BitOnes() {
        val m = moov(trak("vide", 1000, listOf(3L to 20L)))
        val big = u32(1) + fourcc("mdat") + u32(0) + u32(24) + u32(7) + u32(7)
        val file = (box("ftyp", fourcc("isom")) + big).toByteArray() + m
        val reads = ArrayList<Int>()
        val found =
            readMoov(file.size.toLong()) { offset, length ->
                reads.add(length)
                file.copyOfRange(offset.toInt(), minOf(file.size, offset.toInt() + length))
            }
        assertArrayEquals(m, found)
        assertTimes(listOf(0.0, 0.02, 0.04), frameTimesFromMoov(found))
        assertTrue(reads.all { it <= 16 || it == m.size }) // headers only
    }

    @Test
    fun frameIndexAtFindsTheFrameDisplayedAtATime() {
        val times = listOf(0.0, 0.0168, 0.0337, 0.0837, 0.1006)
        assertEquals(0, frameIndexAt(times, 0.0))
        assertEquals(1, frameIndexAt(times, 0.0336))
        assertEquals(2, frameIndexAt(times, 0.0337))
        assertEquals(2, frameIndexAt(times, 0.08))
        assertEquals(4, frameIndexAt(times, 5.0))
        assertEquals(0, frameIndexAt(times, -1.0))
        assertEquals(-1, frameIndexAt(emptyList(), 1.0))
        assertEquals(1, frameIndexAt(times, 0.0337 - 2e-6))
        assertEquals(2, frameIndexAt(times, 0.0337 - 2e-6, 0.0005))
    }
}
