package com.klaviyo.inbox

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The expected text for each JSON value, which the iOS tests assert with the same inputs:
 *
 * | Input | Text |
 * |---|---|
 * | `true` | `1` |
 * | `false` | `0` |
 * | `3` | `3` |
 * | `1.0` | `1` |
 * | `1.5` | `1.5` |
 * | `"text"` | `text` |
 * | `{"b":2,"a":{"d":1,"c":true}}` | `{"a":{"c":true,"d":1},"b":2}` |
 * | `[3,{"b":1,"a":2},"x"]` | `[3,{"a":2,"b":1},"x"]` |
 * | `null` | left out |
 * | `{"a10":1,"a2":2,"B":3,"b":4}` | the same text: keys in UTF-16 order |
 * | `"a/b"` nested | `"a/b"`: a slash is not escaped |
 * | `1e21` | `1000000000000000000000` |
 */
internal class InboxStringMapTest {

    private fun textOf(json: String) = JSONObject(json).toStringMap()

    @Test
    fun `a boolean is 1 or 0`() {
        assertEquals(mapOf("on" to "1", "off" to "0"), textOf("""{"on":true,"off":false}"""))
    }

    @Test
    fun `a number is its shortest text`() {
        assertEquals(
            mapOf("int" to "3", "whole" to "1", "fraction" to "1.5", "negative" to "-2"),
            textOf("""{"int":3,"whole":1.0,"fraction":1.5,"negative":-2}""")
        )
    }

    @Test
    fun `a string is kept as it is`() {
        assertEquals(mapOf("s" to "text", "empty" to ""), textOf("""{"s":"text","empty":""}"""))
    }

    @Test
    fun `a nested object is compact JSON with its keys sorted`() {
        assertEquals(
            mapOf("o" to """{"a":{"c":true,"d":1},"b":2}"""),
            textOf("""{"o":{"b":2,"a":{"d":1,"c":true}}}""")
        )
    }

    @Test
    fun `an array keeps its order and sorts the keys of the objects in it`() {
        assertEquals(
            mapOf("a" to """[3,{"a":2,"b":1},"x"]"""),
            textOf("""{"a":[3,{"b":1,"a":2},"x"]}""")
        )
    }

    @Test
    fun `a null entry is left out`() {
        assertEquals(mapOf("keep" to "1"), textOf("""{"gone":null,"keep":1}"""))
    }

    @Test
    fun `a null inside a nested value is kept as null`() {
        assertEquals(mapOf("o" to """{"a":null}"""), textOf("""{"o":{"a":null}}"""))
    }

    @Test
    fun `nested strings are quoted and escaped`() {
        assertEquals(
            mapOf("o" to """{"q":"say \"hi\""}"""),
            textOf("""{"o":{"q":"say \"hi\""}}""")
        )
    }

    @Test
    fun `nested keys are in UTF-16 order, not numeric or case-insensitive order`() {
        assertEquals(
            mapOf("o" to """{"B":3,"a10":1,"a2":2,"b":4}"""),
            textOf("""{"o":{"a2":2,"b":4,"a10":1,"B":3}}""")
        )
    }

    @Test
    fun `a slash is written as it is`() {
        assertEquals(
            mapOf("o" to """{"url":"https://x.com/a"}"""),
            textOf("""{"o":{"url":"https:\/\/x.com\/a"}}""")
        )
    }

    @Test
    fun `non-ASCII text and DEL are written as they are`() {
        assertEquals(
            mapOf("o" to "{\"s\":\"é€\u2028\u007f\"}"),
            textOf("""{"o":{"s":"é€\u2028\u007f"}}""")
        )
    }

    @Test
    fun `control characters are escaped`() {
        assertEquals(
            mapOf("o" to """["\u0001\b\f\n\r\t\u001f"]"""),
            textOf("""{"o":["\u0001\b\f\n\r\t\u001f"]}""")
        )
    }

    @Test
    fun `a backslash is escaped`() {
        assertEquals(mapOf("o" to """["a\\b"]"""), textOf("""{"o":["a\\b"]}"""))
    }

    @Test
    fun `a number is plain decimal text with no exponent`() {
        assertEquals(
            mapOf(
                "big" to "1000000000000000000000",
                "small" to "0.0000001",
                "tenth" to "0.1",
                "o" to """[1000000000000000000000,0.0000001,0.1,-2.5,3]"""
            ),
            textOf(
                """{"big":1e21,"small":1.0E-7,"tenth":0.1,"o":[1e21,1.0E-7,0.1,-2.5,3.0]}"""
            )
        )
    }
}
