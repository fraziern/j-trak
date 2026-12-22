package dev.jtrack.app.labeler

import android.content.Context
import android.graphics.Bitmap
import dev.jtrack.core.labeler.ClipLabels
import dev.jtrack.core.labeler.ClipPeaks
import dev.jtrack.core.labeler.clipStem
import dev.jtrack.core.labeler.parseLabels
import dev.jtrack.core.labeler.parsePeaks
import dev.jtrack.core.labeler.serializeLabels
import dev.jtrack.core.labeler.serializePeaks
import java.io.File

/** A video the labelers can open, and how far its labels are. */
data class ClipEntry(
    val file: File,
    /** Accepted frames in its labels file; null when the file is there but unreadable. */
    val labeledFrames: Int?,
    /** Marks in its peaks file; null when the file is there but unreadable. */
    val peaks: Int?,
)

/**
 * Where the labelers read and write, all in the app's own external files folder (no storage permission, nothing
 * leaves the phone). Videos: the MP4 files in `rounds/` (Record the camera in rounds) and at the top (clips pushed for
 * dev runs). Labels mirror `fixtures-private/`: `labels/<stem>.json`, `labels/<stem>/<frameKey>.jpg` and
 * `peaks/<stem>.json`, so `adb pull` of `labels/` and `peaks/` into `fixtures-private/` is all the PC needs.
 */
class LabelerFiles(
    context: Context,
) {
    val root: File = checkNotNull(context.getExternalFilesDir(null)) { "no external files folder" }
    private val labelsDir = File(root, "labels")
    private val peaksDir = File(root, "peaks")

    init {
        // Made by the app, so files pushed into them with adb can be read (folders adb makes are not the app's).
        listOf(File(root, "rounds"), labelsDir, peaksDir).forEach { it.mkdirs() }
    }

    fun clips(): List<ClipEntry> {
        val videos =
            listOf(File(root, "rounds"), root)
                .flatMap { dir -> dir.listFiles { f -> f.isFile && f.name.endsWith(".mp4", ignoreCase = true) }.orEmpty().toList() }
        return videos
            .sortedByDescending { it.lastModified() }
            .map {
                ClipEntry(
                    it,
                    countOf(labelsFile(it.name)) { t -> parseLabels(t).frames.size },
                    countOf(peaksFile(it.name)) { t -> parsePeaks(t).peaks.size },
                )
            }
    }

    fun labelsFile(clip: String) = File(labelsDir, "${clipStem(clip)}.json")

    fun peaksFile(clip: String) = File(peaksDir, "${clipStem(clip)}.json")

    fun frameImage(
        clip: String,
        key: String,
    ) = File(File(labelsDir, clipStem(clip)), "$key.jpg")

    /** The clip's labels, or null if it has none yet. Throws if the file is there but not valid. */
    fun loadLabels(clip: String): ClipLabels? = labelsFile(clip).takeIf { it.exists() }?.let { parseLabels(it.readText()) }

    fun saveLabels(labels: ClipLabels) = writeAtomically(labelsFile(labels.clip), serializeLabels(labels).toByteArray())

    fun loadPeaks(clip: String): ClipPeaks? = peaksFile(clip).takeIf { it.exists() }?.let { parsePeaks(it.readText()) }

    fun savePeaks(peaks: ClipPeaks) = writeAtomically(peaksFile(peaks.clip), serializePeaks(peaks).toByteArray())

    /** The accepted frame's picture for training, as the web labeler saves it (JPEG, quality 95). */
    fun saveFrameImage(
        clip: String,
        key: String,
        bitmap: Bitmap,
    ) {
        val bytes = java.io.ByteArrayOutputStream()
        check(bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, bytes)) { "JPEG encoding failed" }
        writeAtomically(frameImage(clip, key), bytes.toByteArray())
    }

    fun deleteFrameImage(
        clip: String,
        key: String,
    ) {
        frameImage(clip, key).delete()
    }

    private fun countOf(
        file: File,
        count: (String) -> Int,
    ): Int? = if (!file.exists()) 0 else runCatching { count(file.readText()) }.getOrNull()

    private companion object {
        const val JPEG_QUALITY = 95

        /** Via a temporary file, so a crash never leaves a half-written file. */
        fun writeAtomically(
            file: File,
            bytes: ByteArray,
        ) {
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeBytes(bytes)
            check(tmp.renameTo(file) || (file.delete() && tmp.renameTo(file))) { "could not write ${file.name}" }
        }
    }
}

/** The web labelers' check: a saved file for another video size would put every box or mark in the wrong place. */
internal fun checkSameSize(
    what: String,
    savedWidthPx: Double,
    savedHeightPx: Double,
    widthPx: Double,
    heightPx: Double,
) {
    check(savedWidthPx == widthPx && savedHeightPx == heightPx) {
        "Saved $what are for ${savedWidthPx.toLong()}×${savedHeightPx.toLong()}, the clip is ${widthPx.toLong()}×${heightPx.toLong()}"
    }
}
