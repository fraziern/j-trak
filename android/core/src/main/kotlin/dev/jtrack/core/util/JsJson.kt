package dev.jtrack.core.util

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonUnquotedLiteral

/*
 * Helpers for reading and writing the web app's JSON the way its TypeScript does: `typeof v === 'number'` is a JSON
 * number (not text that looks like one), `typeof v === 'boolean'` a JSON true or false, `typeof v === 'string'` text.
 */

/** The number, if this is a JSON number (not text, not null). */
internal fun JsonElement?.asNumber(): Double? {
    val p = this as? JsonPrimitive ?: return null
    return if (p.isString || this is JsonNull) null else p.content.toDoubleOrNull()
}

/** The number, if this is a finite JSON number. */
internal fun JsonElement?.asFinite(): Double? = asNumber()?.takeIf { it.isFinite() }

/** The boolean, if this is a JSON true or false (not text). */
internal fun JsonElement?.asBoolean(): Boolean? {
    val p = this as? JsonPrimitive ?: return null
    if (p.isString || this is JsonNull) return null
    return when (p.content) {
        "true" -> true
        "false" -> false
        else -> null
    }
}

/** The text, if this is a JSON string. */
internal fun JsonElement?.asString(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.content

/** A number as `JSON.stringify` writes it: JavaScript's digits, and `null` when it is not finite. */
@OptIn(ExperimentalSerializationApi::class)
internal fun jsonNumber(x: Double) = if (x.isFinite()) JsonUnquotedLiteral(jsNumberToString(x)) else JsonNull

/** A whole number as JSON. */
internal fun jsonNumber(x: Int): JsonElement = JsonPrimitive(x)

/** A whole number as JSON. */
internal fun jsonNumber(x: Long): JsonElement = JsonPrimitive(x)
