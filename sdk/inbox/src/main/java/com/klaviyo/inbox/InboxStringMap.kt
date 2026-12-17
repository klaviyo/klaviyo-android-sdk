package com.klaviyo.inbox

import java.math.BigDecimal
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

private const val HEX_RADIX = 16
private const val HEX_DIGITS = 4

/**
 * Reads a JSON object as a map of text, so the inbox shows the same values on every platform:
 *
 * | JSON value | Text |
 * |---|---|
 * | `true`, `false` | `"1"`, `"0"` |
 * | a number | its shortest decimal text with no exponent, so `3` is `"3"`, `1.0` is `"1"` and `1e21` is `"1000000000000000000000"` |
 * | a string | the string |
 * | an object or array | compact JSON with the object keys sorted |
 * | `null` | the entry is left out |
 */
internal fun JSONObject.toStringMap(): Map<String, String> = buildMap {
    keys().forEach { key -> opt(key).asText()?.let { put(key, it) } }
}

private fun Any?.asText(): String? = when (this) {
    null, JSONObject.NULL -> null
    is Boolean -> if (this) "1" else "0"
    is Number -> asDecimalText()
    is String -> this
    else -> asCompactJson()
}

/**
 * JSON text with no whitespace and object keys in sorted order. `JSONObject.toString()` keeps
 * insertion order, so the same data would otherwise produce different text on each platform.
 */
private fun Any?.asCompactJson(): String = when (this) {
    is JSONObject -> keys().asSequence().sorted().joinToString(",", "{", "}") {
        "${it.asJsonString()}:${opt(it).asCompactJson()}"
    }
    is JSONArray -> (0 until length()).joinToString(",", "[", "]") { opt(it).asCompactJson() }
    null, JSONObject.NULL -> "null"
    is Boolean -> toString()
    is Number -> asDecimalText()
    else -> toString().asJsonString()
}

/**
 * The number as shortest decimal text with no exponent. `JSONObject.numberToString` writes `1.0E21`
 * and the platform's own number formatting writes `1e+21`, so neither can be shared.
 */
private fun Number.asDecimalText(): String = when (this) {
    is Int, is Long, is Short, is Byte -> toString()
    else -> {
        // The platform's array parser keeps an infinite or NaN value that its object parser rejects
        if (toDouble().isNaN() || toDouble().isInfinite()) {
            throw JSONException("Forbidden numeric value: $this")
        }
        BigDecimal(toString()).stripTrailingZeros().toPlainString()
    }
}

/**
 * A JSON string literal that escapes only what JSON requires: `"`, `\` and the control
 * characters below U+0020. `JSONObject.quote` also writes every `/` as `\/` on a device, but not
 * under the reference library the unit tests run on, so the same input would give different text.
 */
private fun String.asJsonString(): String = buildString(length + 2) {
    append('"')
    for (char in this@asJsonString) {
        when (char) {
            '"' -> append("\\\"")
            '\\' -> append("\\\\")
            '\b' -> append("\\b")
            '\u000C' -> append("\\f")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            else -> if (char < ' ') {
                append("\\u").append(
                    char.code.toString(HEX_RADIX).padStart(HEX_DIGITS, '0')
                )
            } else {
                append(char)
            }
        }
    }
    append('"')
}
