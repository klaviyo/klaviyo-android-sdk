package com.klaviyo.inbox

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONException
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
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

    @Test
    fun aNumberTooLargeForADoubleIsRejectedLikeBefore() {
        assertThrows(JSONException::class.java) { textOf("""{"n":[1e309]}""") }
    }

    @Test
    fun theNumbersTheIosTestsPinAreTheSameText() {
        val cases = mapOf(
            "1e21" to "1000000000000000000000",
            "1e16" to "10000000000000000",
            "1e15" to "1000000000000000",
            "1e-5" to "0.00001",
            "1.0E-7" to "0.0000001",
            "0.30000000000000004" to "0.30000000000000004",
            "-0.0" to "0",
            "1.0" to "1",
            "1.5" to "1.5",
            "-2.50" to "-2.5",
            "0.1" to "0.1",
            "123456.789" to "123456.789",
            "3" to "3",
            "-7" to "-7"
        )
        cases.forEach { (json, text) ->
            assertEquals("top level $json", mapOf("n" to text), textOf("""{"n":$json}"""))
            assertEquals("nested $json", mapOf("o" to "[$text]"), textOf("""{"o":[$json]}"""))
        }
    }
}
