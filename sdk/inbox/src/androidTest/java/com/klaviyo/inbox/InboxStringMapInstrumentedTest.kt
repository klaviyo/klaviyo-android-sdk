package com.klaviyo.inbox

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The nested-value text on a device, where `org.json` is the platform's own and not the reference
 * library the unit tests run on. The expected text matches the iOS tests.
 */
@RunWith(AndroidJUnit4::class)
class InboxStringMapInstrumentedTest {

    private fun textOf(json: String) = JSONObject(json).toStringMap()

    @Test
    fun aSlashInANestedValueIsNotEscaped() {
        assertEquals(
            mapOf("o" to """{"url":"https://x.com/a"}"""),
            textOf("""{"o":{"url":"https:\/\/x.com\/a"}}""")
        )
    }

    @Test
    fun nestedKeysAreInUtf16Order() {
        assertEquals(
            mapOf("o" to """{"B":3,"a10":1,"a2":2,"b":4}"""),
            textOf("""{"o":{"a2":2,"b":4,"a10":1,"B":3}}""")
        )
    }

    @Test
    fun controlCharactersAreEscapedAndOtherTextIsKept() {
        assertEquals(
            mapOf("o" to "[\"\\u0001\\b\\f\\n\\r\\t\\u001f\",\"é€ \u007f\"]"),
            textOf("""{"o":["\u0001\b\f\n\r\t\u001f","é€ \u007f"]}""")
        )
    }

    @Test
    fun aNumberIsPlainDecimalTextWithNoExponent() {
        assertEquals(
            mapOf("o" to "[1000000000000000000000,0.0000001,0.1,-2.5,3]", "n" to "0.0000001"),
            textOf("""{"n":1.0E-7,"o":[1e21,1.0E-7,0.1,-2.5,3.0]}""")
        )
    }
}
