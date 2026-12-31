package dev.jtrack.core.contribute

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.io.OutputStream
import java.util.Random
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/*
 * What a player packs to send a recorded round in for improving detection and tracking (Android SPEC A-D11): one zip
 * with the round's video, its sync file, its track log and `submission.json`. Pure: it only writes to the stream it is
 * given; sending the file is up to the player. The format is in docs/data-formats.md.
 */

/**
 * The version of [CONSENT_TERMS] the player agreed to, kept in each submission. Raise it whenever the terms change, and
 * keep the old text in docs/data-formats.md: it is what earlier senders agreed to.
 */
const val CONSENT_VERSION = 1

/** What the player agrees to; each has its own checkbox, and all are needed. */
val CONSENT_TERMS: List<String> =
    listOf(
        "Everyone who can be seen in this video is 18 or older and agrees to it being sent. That includes me.",
        "The J-Trak project may keep this file (the video and what is listed below) and use it to train and test " +
            "ball detection and tracking. The file is not published. Detection models trained with it are " +
            "published, and stay public if the video is deleted later.",
    )

enum class BallKind(
    val code: String,
    val label: String,
) {
    LED_ON("led-on", "LED, lit"),
    LED_OFF("led-off", "LED, off"),
    PLAIN("plain", "Plain"),
}

enum class Lighting(
    val code: String,
    val label: String,
) {
    BRIGHT("bright", "Lights on"),
    DIM("dim", "Dim room"),
    OUTDOORS("outdoors", "Outdoors"),
}

/** What the player says about the clip, and which build and phone it came from. */
data class SubmissionInfo(
    val id: String,
    val video: String,
    val ballCount: Int,
    val balls: BallKind,
    val lighting: Lighting,
    val note: String,
    val appVersion: String,
    val commit: String,
    val phone: String,
)

const val MAX_NOTE_LENGTH = 300

/** What the submission page takes, about four minutes of video. */
const val MAX_SUBMISSION_BYTES = 500_000_000L

private const val FORMAT = "j-trak-clip-submission"
private const val FORMAT_VERSION = 1
private val prettyJson = Json { prettyPrint = true }

fun submissionJson(info: SubmissionInfo): String =
    prettyJson.encodeToString(
        JsonObject.serializer(),
        buildJsonObject {
            put("format", FORMAT)
            put("version", FORMAT_VERSION)
            put("id", info.id)
            put("consentVersion", CONSENT_VERSION)
            put("video", info.video)
            put("ballCount", info.ballCount)
            put("balls", info.balls.code)
            put("lighting", info.lighting.code)
            put("note", info.note.trim().take(MAX_NOTE_LENGTH))
            put("appVersion", info.appVersion)
            put("commit", info.commit)
            put("phone", info.phone)
        },
    )

private const val ID_LENGTH = 10

/** No 0, 1, i, l, o: the player may have to type it. */
private const val ID_LETTERS = "23456789abcdefghjkmnpqrstuvwxyz"

/** A random name for a submission. It says nothing about the player, who quotes it to have the video deleted. */
fun submissionId(random: Random): String =
    buildString {
        repeat(ID_LENGTH) { append(ID_LETTERS[random.nextInt(ID_LETTERS.length)]) }
    }

fun submissionFileName(id: String): String = "j-trak-clip-$id.zip"

/** A recorded round on the phone; [log] is null for a round that was canceled, which has no track log. */
data class RecordedRound(
    val video: File,
    val sidecar: File,
    val log: File?,
) {
    val files: List<File> get() = listOfNotNull(video, sidecar, log)
    val sizeBytes: Long get() = files.sumOf { it.length() }
}

/** The start of a track log is enough to name its video: `clip` is near the front of the meta. */
private const val LOG_HEAD_CHARS = 4096
private val LOG_CLIP = Regex("\"clip\":(\"(?:[^\"\\\\]|\\\\.)*\")")

/** The clip a track log names, from the log's first characters, or null. */
fun logClip(head: String): String? {
    val quoted = LOG_CLIP.find(head)?.groupValues?.get(1) ?: return null
    return (Json.parseToJsonElement(quoted) as? JsonPrimitive)?.content
}

private fun File.head(): String =
    bufferedReader().use { r ->
        val chars = CharArray(LOG_HEAD_CHARS)
        var n = 0
        while (n < chars.size) {
            val got = r.read(chars, n, chars.size - n)
            if (got < 0) break
            n += got
        }
        String(chars, 0, n)
    }

/**
 * The finished recordings in the app's rounds folder [dir], newest first. The sidecar is written once the video is
 * complete, so a video without one is still being recorded (or was cut off) and is left out.
 */
fun recordedRounds(dir: File): List<RecordedRound> {
    val files = dir.listFiles().orEmpty()
    val logs =
        files
            .filter { it.name.endsWith(".log.json") }
            .associateBy { runCatching { logClip(it.head()) }.getOrNull() }
    return files
        .filter { it.extension == "mp4" && it.length() > 0 }
        .sortedByDescending { it.name }
        .mapNotNull { video ->
            val sidecar = File(dir, "${video.nameWithoutExtension}.video.json")
            if (sidecar.isFile) RecordedRound(video, sidecar, logs[video.name]) else null
        }
}

/** Writes the zip of [round] and its [info] to [out], and closes it. */
fun writeSubmission(
    out: OutputStream,
    round: RecordedRound,
    info: SubmissionInfo,
) {
    ZipOutputStream(out.buffered()).use { zip ->
        zip.putNextEntry(ZipEntry("submission.json"))
        zip.write(submissionJson(info).toByteArray())
        zip.closeEntry()
        for (file in round.files) {
            // Video does not get smaller; trying only warms the phone.
            zip.setLevel(if (file == round.video) Deflater.NO_COMPRESSION else Deflater.DEFAULT_COMPRESSION)
            zip.putNextEntry(ZipEntry(file.name))
            file.inputStream().use { it.copyTo(zip) }
            zip.closeEntry()
        }
    }
}
