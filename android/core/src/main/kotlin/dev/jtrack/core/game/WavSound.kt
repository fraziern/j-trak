package dev.jtrack.core.game

// A WAV file of the sound pack (public/sounds), read to 16-bit mono samples. Pure, so the files can be checked in
// JVM tests. Reads PCM, 8 or 16 bit, one or two channels (two are averaged); anything else is not a sound.

class WavSound(
    val sampleRate: Int,
    val samples: ShortArray,
)

private const val RIFF_HEADER_BYTES = 12
private const val CHUNK_HEADER_BYTES = 8
private const val PCM = 1
private val SUPPORTED_BITS = listOf(8, 16)
private const val BYTE_MASK = 0xFF
private const val BYTE_BITS = 8
private const val EIGHT_BIT_CENTER = 128
private const val EIGHT_BIT_SHIFT = 8

private fun ByteArray.u8(at: Int): Int = this[at].toInt() and BYTE_MASK

private fun ByteArray.u16(at: Int): Int = u8(at) or (u8(at + 1) shl BYTE_BITS)

private fun ByteArray.u32(at: Int): Long = u16(at).toLong() or (u16(at + 2).toLong() shl (2 * BYTE_BITS))

private fun ByteArray.tag(
    at: Int,
    text: String,
): Boolean = at + text.length <= size && text.indices.all { this[at + it].toInt() == text[it].code }

/** The samples of a WAV file, or null when it is not one this reads. */
fun parseWav(bytes: ByteArray): WavSound? {
    if (bytes.size < RIFF_HEADER_BYTES || !bytes.tag(0, "RIFF") || !bytes.tag(8, "WAVE")) return null
    var channels = 0
    var rate = 0
    var bits = 0
    var at = RIFF_HEADER_BYTES
    while (at + CHUNK_HEADER_BYTES <= bytes.size) {
        val size = bytes.u32(at + 4).coerceAtMost((bytes.size - at - CHUNK_HEADER_BYTES).toLong()).toInt()
        val body = at + CHUNK_HEADER_BYTES
        if (bytes.tag(at, "fmt ") && size >= 16) {
            if (bytes.u16(body) != PCM) return null
            channels = bytes.u16(body + 2)
            rate = bytes.u32(body + 4).toInt()
            bits = bytes.u16(body + 14)
        } else if (bytes.tag(at, "data")) {
            if (rate <= 0 || channels !in 1..2 || bits !in SUPPORTED_BITS) return null
            return WavSound(rate, decode(bytes, body, size, channels, bits))
        }
        at = body + size + (size and 1)
    }
    return null
}

private fun decode(
    bytes: ByteArray,
    start: Int,
    size: Int,
    channels: Int,
    bits: Int,
): ShortArray {
    val width = bits / BYTE_BITS
    val frames = size / (width * channels)
    return ShortArray(frames) { f ->
        var sum = 0
        for (c in 0 until channels) {
            val p = start + (f * channels + c) * width
            sum +=
                if (bits == BYTE_BITS) {
                    ((bytes[p].toInt() and BYTE_MASK) - EIGHT_BIT_CENTER) shl EIGHT_BIT_SHIFT
                } else {
                    bytes.u16(p).toShort().toInt()
                }
        }
        (sum / channels).toShort()
    }
}
