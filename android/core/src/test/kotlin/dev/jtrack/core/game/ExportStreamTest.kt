package dev.jtrack.core.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.File
import java.io.IOException
import java.io.Reader
import java.io.StringReader

class ExportStreamTest {
    private val golden = File("../../shared/golden/history-export.json").readText()
    private val rounds = exportRounds(StringReader(golden)).toList()

    /** Hands out [text] a few characters at a time, to cut every value across reads. */
    private class Trickle(
        private val text: String,
    ) : Reader() {
        private var at = 0

        override fun read(
            buf: CharArray,
            off: Int,
            len: Int,
        ): Int {
            if (at >= text.length) return -1
            val n = minOf(len, 3, text.length - at)
            text.toCharArray(buf, off, at, at + n)
            at += n
            return n
        }

        override fun close() = Unit
    }

    @Test
    fun readsTheWebExportAcrossSmallReads() {
        assertEquals(3, rounds.size)
        assertEquals(rounds, exportRounds(Trickle(golden)).toList())
    }

    @Test
    fun readsLazilyOneRoundAtATime() {
        val text = serializeExport(rounds)
        assertEquals(rounds[0], exportRounds(StringReader(text)).first())
    }

    @Test
    fun handlesWhiteSpaceBracesInStringsAndOtherKeys() {
        val one = rounds[0].copy(record = rounds[0].record.copy(pattern = "3 }]{\" \\ ,[", balls = 3))
        val entry = exportEntryText(one)
        val head = """ { "other" : {"a":[1,2,{"b":"]"}]} , "version" : 1 ,"x":null, "rounds" : """
        val text = "$head [ $entry , 5 , {\"record\":3} , $entry ] } "
        val read = exportRounds(StringReader(text)).toList()
        assertEquals(listOf(one, one), read)
    }

    @Test
    fun givesNoRoundsForOtherFiles() {
        val entry = exportEntryText(rounds[0])
        assertEquals(0, exportRounds(StringReader("")).count())
        assertEquals(0, exportRounds(StringReader("nope")).count())
        assertEquals(0, exportRounds(StringReader("""{"version":2,"rounds":[$entry]}""")).count())
        assertEquals(0, exportRounds(StringReader("""{"rounds":[$entry],"version":1}""")).count())
        assertEquals(0, exportRounds(StringReader("""{"version":1,"rounds":3}""")).count())
    }

    @Test
    fun aCutOffFileFailsAfterTheRoundsBeforeTheCut() {
        val cut = golden.substring(0, golden.length - 40)
        val seq = exportRounds(StringReader(cut)).iterator()
        seq.next()
        seq.next()
        assertThrows(IOException::class.java) { seq.next() }
    }
}
