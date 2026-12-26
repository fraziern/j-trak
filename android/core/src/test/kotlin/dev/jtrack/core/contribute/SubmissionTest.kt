package dev.jtrack.core.contribute

import dev.jtrack.core.track.TrackLogMeta
import dev.jtrack.core.track.TrackLogWriter
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Random
import java.util.zip.ZipInputStream

class SubmissionTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val info =
        SubmissionInfo(
            id = "abc",
            video = "round-1.mp4",
            ballCount = 4,
            balls = BallKind.PLAIN,
            lighting = Lighting.DIM,
            note = " a \"red\" wall ",
            appVersion = "0.1.0",
            commit = "c0ffee",
            phone = "Maker Phone",
        )

    private fun file(
        name: String,
        text: String,
    ) = File(folder.root, name).apply { writeText(text) }

    private fun log(clip: String) = """{"meta":{"camera":{"start":null},"clip":"$clip","widthPx":1280},"records":[]}"""

    @Test
    fun theInfoIsJsonWithTheConsentVersion() {
        val json = Json.parseToJsonElement(submissionJson(info)).jsonObject
        assertEquals("j-trak-clip-submission", json.getValue("format").jsonPrimitive.content)
        assertEquals(CONSENT_VERSION.toString(), json.getValue("consentVersion").jsonPrimitive.content)
        assertEquals("plain", json.getValue("balls").jsonPrimitive.content)
        assertEquals("dim", json.getValue("lighting").jsonPrimitive.content)
        assertEquals("a \"red\" wall", json.getValue("note").jsonPrimitive.content)
    }

    @Test
    fun aLongNoteIsCut() {
        val json = Json.parseToJsonElement(submissionJson(info.copy(note = "x".repeat(1000)))).jsonObject
        assertEquals(
            MAX_NOTE_LENGTH,
            json
                .getValue("note")
                .jsonPrimitive.content.length,
        )
    }

    @Test
    fun idsAreRandomAndEasyToType() {
        val random = Random(1)
        val ids = List(100) { submissionId(random) }
        assertEquals(100, ids.toSet().size)
        assertTrue(ids.all { Regex("[2-9a-hjkmnp-z]{10}").matches(it) })
    }

    @Test
    fun aRealLogNamesItsVideo() {
        val meta = TrackLogMeta("round-1.mp4", 1280, 720, "android", "ball-416", 416, "android-cpu")
        assertEquals("round-1.mp4", logClip(TrackLogWriter().toJson(meta)))
        assertNull(logClip("{\"meta\":{}}"))
    }

    @Test
    fun onlyFinishedRecordingsAreListedNewestFirstWithTheirOwnLog() {
        file("round-1.mp4", "one")
        file("round-1.video.json", "{}")
        file("round-1b.log.json", log("round-1.mp4"))
        file("round-2.mp4", "two") // canceled: no log
        file("round-2.video.json", "{}")
        file("round-3.mp4", "still recording")
        file("round-4.log.json", log("live round")) // not recorded
        val rounds = recordedRounds(folder.root)
        assertEquals(listOf("round-2.mp4", "round-1.mp4"), rounds.map { it.video.name })
        assertEquals(listOf(null, "round-1b.log.json"), rounds.map { it.log?.name })
        assertEquals(emptyList<RecordedRound>(), recordedRounds(File(folder.root, "missing")))
    }

    @Test
    fun theZipHoldsTheRoundUnchanged() {
        val video = file("round-1.mp4", "").apply { writeBytes(ByteArray(100_000).also { Random(2).nextBytes(it) }) }
        val log = file("round-1b.log.json", log("round-1.mp4"))
        val round = RecordedRound(video, file("round-1.video.json", "{}"), log)
        val out = ByteArrayOutputStream()
        writeSubmission(out, round, info)
        val entries = mutableMapOf<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(out.toByteArray())).use { zip ->
            generateSequence { zip.nextEntry }.forEach { entries[it.name] = zip.readBytes() }
        }
        assertEquals(listOf("submission.json") + round.files.map { it.name }, entries.keys.toList())
        assertArrayEquals(video.readBytes(), entries["round-1.mp4"])
        assertEquals(submissionJson(info), entries.getValue("submission.json").decodeToString())
    }
}
