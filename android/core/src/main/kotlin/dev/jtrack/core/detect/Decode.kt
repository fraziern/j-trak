package dev.jtrack.core.detect

import kotlin.math.floor

data class DecodeOptions(
    /** Keep detections scoring at least this. */
    val minScore: Double,
    /** Keep only detections whose best class is one of these (as Ultralytics' `classes`). Null keeps all. */
    val classIds: Set<Int>? = null,
)

/** The two output layouts our exported models produce. */
enum class OutputLayout { RAW, END2END }

/** Picks the layout from the output dims: [1, 4+C, N] raw or [1, K, 6] end-to-end. */
fun detectLayout(dims: IntArray): OutputLayout {
    if (dims.size == 3 && dims[0] == 1) {
        val a = dims[1]
        val b = dims[2]
        // [1, 84, 6] would read as end-to-end, but raw anchor counts are 21*(S/32)^2, never 6.
        if (b == 6 && a != 6) return OutputLayout.END2END
        if (a > 4 && b > 0) return OutputLayout.RAW
    }
    throw IllegalArgumentException("unsupported output dims [${dims.joinToString(", ")}]")
}

private fun checkLength(
    data: FloatArray,
    dims: IntArray,
) {
    val expected = dims.fold(1) { n, d -> n * d }
    require(data.size == expected) { "output has ${data.size} values, dims say $expected" }
}

/** JavaScript's Math.round: halves go up (towards positive infinity), unlike Kotlin's roundToInt. */
internal fun jsRound(x: Double): Int = floor(x + 0.5).toInt()

/**
 * Raw YOLO head [1, 4+C, N]: per anchor (column) cx, cy, w, h in input px, then C class scores (already sigmoid).
 * Takes each anchor's best allowed class. Needs NMS afterwards.
 */
fun decodeRaw(
    data: FloatArray,
    dims: IntArray,
    opts: DecodeOptions,
): List<Detection> {
    checkLength(data, dims)
    val n = dims[2]
    val numClasses = dims[1] - 4
    // Best class per anchor; rows outer, columns inner, to read the row-major tensor sequentially.
    val bestScore = FloatArray(n) { -1f }
    val bestClass = IntArray(n) { -1 }
    for (c in 0 until numClasses) {
        val base = (4 + c) * n
        for (col in 0 until n) {
            val score = data[base + col]
            if (score > bestScore[col]) {
                bestScore[col] = score
                bestClass[col] = c
            }
        }
    }
    val out = ArrayList<Detection>()
    for (col in 0 until n) {
        val score = bestScore[col].toDouble()
        val classId = bestClass[col]
        if (classId < 0 || score < opts.minScore) continue
        if (opts.classIds != null && classId !in opts.classIds) continue
        val cx = data[col].toDouble()
        val cy = data[n + col].toDouble()
        val halfW = data[2 * n + col] / 2.0
        val halfH = data[3 * n + col] / 2.0
        out.add(Detection(Box(cx - halfW, cy - halfH, cx + halfW, cy + halfH), score, classId))
    }
    return out
}

/** End-to-end (NMS-free) head [1, K, 6]: rows of x1, y1, x2, y2 (input px), score, class. */
fun decodeEnd2End(
    data: FloatArray,
    dims: IntArray,
    opts: DecodeOptions,
): List<Detection> {
    checkLength(data, dims)
    val out = ArrayList<Detection>()
    for (r in 0 until dims[1]) {
        val o = r * 6
        val score = data[o + 4].toDouble()
        val classId = jsRound(data[o + 5].toDouble())
        if (score < opts.minScore) continue
        if (opts.classIds != null && classId !in opts.classIds) continue
        val box = Box(data[o].toDouble(), data[o + 1].toDouble(), data[o + 2].toDouble(), data[o + 3].toDouble())
        out.add(Detection(box, score, classId))
    }
    return out
}
