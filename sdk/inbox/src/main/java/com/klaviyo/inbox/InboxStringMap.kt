package com.klaviyo.inbox

import org.json.JSONArray
import org.json.JSONObject

/**
 * Reads a JSON object as a map of text, so the inbox shows the same values on every platform:
 *
 * | JSON value | Text |
 * |---|---|
 * | `true`, `false` | `"1"`, `"0"` |
 * | a number | its shortest text, so `3` is `"3"` and `1.0` is `"1"` |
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
    is Number -> JSONObject.numberToString(this)
    is String -> this
    else -> asCompactJson()
}

/**
 * JSON text with no whitespace and object keys in sorted order. `JSONObject.toString()` keeps
 * insertion order, so the same data would otherwise produce different text on each platform.
 */
private fun Any?.asCompactJson(): String = when (this) {
    is JSONObject -> keys().asSequence().sorted().joinToString(",", "{", "}") {
        "${JSONObject.quote(it)}:${opt(it).asCompactJson()}"
    }
    is JSONArray -> (0 until length()).joinToString(",", "[", "]") { opt(it).asCompactJson() }
    null, JSONObject.NULL -> "null"
    is Boolean -> toString()
    is Number -> JSONObject.numberToString(this)
    else -> JSONObject.quote(toString())
}
