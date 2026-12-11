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
}
