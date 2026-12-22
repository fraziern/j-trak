package dev.jtrack.core.labeler

import java.nio.ByteBuffer

/*
 * Exact frame presentation times for the first video track of an MP4/MOV file, a port of `src/labeler/mp4Index.ts`:
 * read from its sample tables (stts + ctts, timescale from mdhd, start offset from edts/elst), as a player shows them.
 * The labelers step frame by frame with these and stamp labels with them, so a frame has the same time (and so the
 * same `frameKey`) here as in the web labeler, which stamps the browser's presentation time.
 */

private class Mp4Box(
    val type: String,
    /** Payload start and end (after the header), absolute offsets in the buffer. */
    val start: Int,
    val end: Int,
)

private class BoxHeader(
    val type: String,
    val headerSize: Int,
    val size: Long,
)

private fun ByteBuffer.u8(at: Int): Int = get(at).toInt() and BYTE_MASK

private fun ByteBuffer.u32(at: Int): Long = getInt(at).toLong() and U32_MASK

private fun ByteBuffer.type(at: Int): String = String(CharArray(FOURCC) { (u8(at + it)).toChar() })

/** Box header at [at]; size 1 = 64-bit size follows, size 0 = to the end of [limit]. */
private fun ByteBuffer.boxHeader(
    at: Int,
    limit: Int,
): BoxHeader {
    var size = u32(at)
    val type = type(at + FOURCC)
    var headerSize = HEADER
    if (size == 1L) {
        size = getLong(at + HEADER)
        headerSize = LARGE_HEADER
    } else if (size == 0L) {
        size = (limit - at).toLong()
    }
    require(size >= headerSize && at + size <= limit) { "Malformed MP4 box '$type'" }
    return BoxHeader(type, headerSize, size)
}

private fun ByteBuffer.children(parent: Mp4Box): List<Mp4Box> {
    val boxes = ArrayList<Mp4Box>()
    var at = parent.start
    while (at + HEADER <= parent.end) {
        val h = boxHeader(at, parent.end)
        boxes.add(Mp4Box(h.type, at + h.headerSize, (at + h.size).toInt()))
        at += h.size.toInt()
    }
    return boxes
}

private fun ByteBuffer.child(
    parent: Mp4Box,
    type: String,
): Mp4Box? = children(parent).firstOrNull { it.type == type }

private fun need(
    box: Mp4Box?,
    what: String,
): Mp4Box = box ?: throw IllegalArgumentException("MP4 has no $what")

/** The timescale field of an mvhd or mdhd box (its offset depends on the version). */
private fun ByteBuffer.timescale(box: Mp4Box): Long =
    u32(
        box.start + if (u8(box.start) == 1) V1_TIMESCALE_AT else V0_TIMESCALE_AT,
    )

/**
 * Frame presentation times (seconds, ascending) of the first video track, from the bytes of a `moov` box (header
 * included): composition times, shifted so the edit list's media start is at its presentation start.
 */
fun frameTimesFromMoov(moovBytes: ByteArray): List<Double> {
    val view = ByteBuffer.wrap(moovBytes)
    val head = view.boxHeader(0, moovBytes.size)
    require(head.type == "moov") { "Not a moov box" }
    val moov = Mp4Box("moov", head.headerSize, head.size.toInt())
    val movieTimescale = view.timescale(need(view.child(moov, "mvhd"), "mvhd")).toDouble()

    for (trak in view.children(moov).filter { it.type == "trak" }) {
        val mdia = need(view.child(trak, "mdia"), "mdia")
        val hdlr = need(view.child(mdia, "hdlr"), "hdlr")
        if (view.type(hdlr.start + HEADER) != "vide") continue
        val timescale = view.timescale(need(view.child(mdia, "mdhd"), "mdhd")).toDouble()
        val stbl = need(view.child(need(view.child(mdia, "minf"), "minf"), "stbl"), "stbl")

        // Decode times from stts.
        val stts = need(view.child(stbl, "stts"), "stts")
        val decodeTimes = ArrayList<Long>()
        var dts = 0L
        for (i in 0 until view.u32(stts.start + ENTRY_COUNT_AT).toInt()) {
            val count = view.u32(stts.start + TABLE_AT + i * PAIR)
            val delta = view.u32(stts.start + TABLE_AT + FIELD + i * PAIR)
            repeat(count.toInt()) {
                decodeTimes.add(dts)
                dts += delta
            }
        }

        // Composition offsets from ctts (read as signed: common in version 0 files too).
        val offsets = LongArray(decodeTimes.size)
        view.child(stbl, "ctts")?.let { ctts ->
            var s = 0
            for (i in 0 until view.u32(ctts.start + ENTRY_COUNT_AT).toInt()) {
                val count = view.u32(ctts.start + TABLE_AT + i * PAIR)
                val offset = view.getInt(ctts.start + TABLE_AT + FIELD + i * PAIR).toLong()
                var k = 0L
                while (k < count && s < offsets.size) {
                    offsets[s++] = offset
                    k++
                }
            }
        }

        // Edit list: leading empty edits delay the start; the first real edit's media_time is the media time shown
        // at that point.
        var startDelaySec = 0.0
        var mediaStart = 0L
        var editEndSec = Double.POSITIVE_INFINITY
        val edts = view.child(trak, "edts")
        val elst = edts?.let { view.child(it, "elst") }
        if (elst != null) {
            val v1 = view.u8(elst.start) == 1
            val entrySize = if (v1) ELST_V1_ENTRY else ELST_V0_ENTRY
            for (i in 0 until view.u32(elst.start + ENTRY_COUNT_AT).toInt()) {
                val at = elst.start + TABLE_AT + i * entrySize
                val duration = if (v1) view.getLong(at) else view.u32(at)
                val mediaTime = if (v1) view.getLong(at + HEADER) else view.getInt(at + FIELD).toLong()
                if (mediaTime == -1L) {
                    startDelaySec += duration / movieTimescale
                    continue
                }
                mediaStart = mediaTime
                // Duration 0 means "to the end"; otherwise frames after the edit aren't shown.
                if (duration > 0) editEndSec = startDelaySec + duration / movieTimescale
                break
            }
        }

        val times =
            decodeTimes
                .mapIndexed { i, d -> (d + offsets[i] - mediaStart) / timescale + startDelaySec }
                .sorted()
        // Frames before the edit's start (e.g. B-frame lead-in) or after its end aren't shown.
        return times.filter { it >= -EPS && it < editEndSec - EPS }.map { maxOf(0.0, it) }
    }
    throw IllegalArgumentException("MP4 has no video track")
}

/** Finds the top-level moov box and returns its bytes, reading only box headers and moov ([read]: offset, length). */
fun readMoov(
    fileSize: Long,
    read: (offset: Long, length: Int) -> ByteArray,
): ByteArray {
    var at = 0L
    while (at + HEADER <= fileSize) {
        val header = ByteBuffer.wrap(read(at, minOf(LARGE_HEADER.toLong(), fileSize - at).toInt()))
        var size = header.u32(0)
        val type = header.type(FOURCC)
        if (size == 1L) {
            require(header.limit() >= LARGE_HEADER) { "Truncated MP4 box '$type'" }
            size = header.getLong(HEADER)
        } else if (size == 0L) {
            size = fileSize - at
        }
        require(size >= HEADER) { "Malformed MP4 box '$type'" }
        if (type == "moov") return read(at, size.toInt())
        at += size
    }
    throw IllegalArgumentException("MP4 has no moov box")
}

/**
 * Index of the frame shown at tSec: the last frame starting at or before it. [slackSec] absorbs rounding (reported
 * times are whole microseconds); keep it far below a frame.
 */
fun frameIndexAt(
    times: List<Double>,
    tSec: Double,
    slackSec: Double = 1e-6,
): Int {
    if (times.isEmpty()) return -1
    if (tSec < times[0]) return 0
    var lo = 0
    var hi = times.size - 1
    while (lo < hi) {
        val mid = (lo + hi + 1) ushr 1
        if (times[mid] <= tSec + slackSec) lo = mid else hi = mid - 1
    }
    return lo
}

private const val BYTE_MASK = 0xff
private const val U32_MASK = 0xffffffffL
private const val FOURCC = 4
private const val HEADER = 8
private const val LARGE_HEADER = 16
private const val V0_TIMESCALE_AT = 12
private const val V1_TIMESCALE_AT = 20
private const val ENTRY_COUNT_AT = 4
private const val TABLE_AT = 8
private const val FIELD = 4
private const val PAIR = 8
private const val ELST_V0_ENTRY = 12
private const val ELST_V1_ENTRY = 20
private const val EPS = 1e-9
