package dev.jtrack.core.game

import dev.jtrack.core.util.asNumber
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.IOException
import java.io.Reader

/** The biggest single round (record plus detail) an import accepts, in characters; a bigger one is a corrupt file. */
const val MAX_ENTRY_CHARS = 64 * 1024 * 1024

/**
 * The rounds of an export file read from [reader] lazily, one at a time, so a file of any size needs memory for one
 * round only (use the sequence once, and close the reader afterwards). A file that is not an export, or has another
 * version, gives none; a bad round is skipped. The file's `version` must come before `rounds` (both apps write it
 * first); a file that lists the rounds first gives none.
 *
 * Reading the sequence throws an [IOException] if [reader] fails, the file ends in the middle of a value or one round
 * is over [MAX_ENTRY_CHARS].
 */
fun exportRounds(reader: Reader): Sequence<StoredRound> =
    sequence {
        val src = Source(reader.buffered())
        if (src.skipSpace() != '{'.code) return@sequence
        src.next()
        var versionOk = false
        while (true) {
            val c = src.skipSpace()
            if (c == '}'.code || c < 0) return@sequence
            if (c == ','.code) {
                src.next()
                continue
            }
            if (c != '"'.code) return@sequence
            val key = (parseValue(src.value()) as? JsonPrimitive)?.content
            if (src.skipSpace() != ':'.code) return@sequence
            src.next()
            src.skipSpace()
            if (key == "rounds" && versionOk && src.peek() == '['.code) {
                src.next()
                while (true) {
                    val d = src.skipSpace()
                    if (d < 0) throw IOException("the file ends in the middle of the rounds")
                    if (d == ']'.code) {
                        src.next()
                        break
                    }
                    if (d == ','.code) {
                        src.next()
                        continue
                    }
                    val obj = parseValue(src.value()) as? JsonObject ?: continue
                    val record = parseRound(obj["record"]) ?: continue
                    yield(StoredRound(record, parseDetail(obj["detail"])))
                }
            } else {
                val v = parseValue(src.value())
                if (key == "version") versionOk = v.asNumber() == EXPORT_VERSION.toDouble()
            }
        }
    }

/** The element for one value's text, or null when it is not valid JSON. */
private fun parseValue(text: String): JsonElement? = runCatching { Json.parseToJsonElement(text) }.getOrNull()

private const val BARE_END = ",}]:"

private fun endsBareWord(
    inString: Boolean,
    depth: Int,
    out: CharSequence,
    ch: Char,
): Boolean = !inString && depth == 0 && out.isNotEmpty() && ch in BARE_END

/** A character source with one character of lookahead, which can cut out the text of one JSON value. */
private class Source(
    private val reader: Reader,
) {
    private var ahead = -2 // -2: not read yet

    fun peek(): Int {
        if (ahead == -2) ahead = reader.read()
        return ahead
    }

    fun next(): Int {
        val c = peek()
        ahead = -2
        return c
    }

    /** The next character that is not white space (not consumed), or -1 at the end. */
    fun skipSpace(): Int {
        while (true) {
            val c = peek()
            if (c < 0 || !c.toChar().isWhitespace()) return c
            next()
        }
    }

    /** The text of the value that starts here, consumed. A string, an object or array, or a bare word. */
    fun value(): String {
        val out = StringBuilder()
        var depth = 0
        var inString = false
        var escaped = false
        while (true) {
            val c = peek()
            if (c < 0) {
                if (depth > 0 || inString) throw IOException("the file ends in the middle of a value")
                return out.toString()
            }
            val ch = c.toChar()
            if (endsBareWord(inString, depth, out, ch)) {
                return out.toString() // a bare word ends before its delimiter
            }
            next()
            out.append(ch)
            if (out.length > MAX_ENTRY_CHARS) throw IOException("a round in the file is too big")
            when {
                inString -> {
                    when {
                        escaped -> escaped = false
                        ch == '\\' -> escaped = true
                        ch == '"' -> {
                            inString = false
                            if (depth == 0) return out.toString()
                        }
                    }
                }
                ch == '"' -> inString = true
                ch == '{' || ch == '[' -> depth++
                ch == '}' || ch == ']' -> {
                    depth--
                    if (depth == 0) return out.toString()
                }
            }
        }
    }
}
