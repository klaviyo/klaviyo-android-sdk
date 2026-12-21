package com.klaviyo.inbox

import com.klaviyo.fixtures.BaseTest
import io.mockk.verify
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

internal class InboxContentCodecTest : BaseTest() {

    private val sentAt = 5_000L

    private val content = InboxPushContentRecord(
        title = "Sale today",
        body = "Everything is 20% off",
        media = InboxRecordMedia("https://cdn.example.com/sale.png", "png"),
        actions = listOf(
            InboxRecordAction("shop", "Shop", InboxRecordDestination("deep_link", "myapp://shop")),
            InboxRecordAction("open", "Open", InboxRecordDestination("open_app", null))
        ),
        customData = mapOf("promo" to "SALE20"),
        badge = 3,
        receivedAt = 6_000L
    )

    // Stored v1 layout. Rows written by a released SDK must keep reading back, so changing this
    // fixture means adding a migration.
    private val v1Json = """
        {
          "title":"Sale today",
          "body":"Everything is 20% off",
          "media":{"url":"https://cdn.example.com/sale.png","type":"png"},
          "actions":[
            {"id":"shop","label":"Shop","type":"deep_link","url":"myapp://shop"},
            {"id":"open","label":"Open","type":"open_app","url":null}
          ],
          "customData":{"promo":"SALE20"},
          "badge":3,
          "receivedAt":6000
        }
    """.trimIndent()

    private fun decode(json: String) = InboxContentCodec.decodePush(json, sentAt)

    /** Replaces one key of the v1 layout, or removes it for a null value */
    private fun v1With(key: String, value: Any?): String = JSONObject(v1Json).apply {
        if (value == null) remove(key) else put(key, value)
    }.toString()

    @Test
    fun `push content is written in the v1 layout`() {
        assertEquals(
            structure(JSONObject(v1Json)),
            structure(JSONObject(InboxContentCodec.encode(content)))
        )
    }

    @Test
    fun `push content is read from the v1 layout`() {
        assertEquals(content, decode(v1Json))
    }

    @Test
    fun `push content round trips`() {
        assertEquals(content, decode(InboxContentCodec.encode(content)))
    }

    @Test
    fun `content with nothing optional round trips`() {
        val bare = InboxPushContentRecord(null, null, null, emptyList(), emptyMap(), null, 7L)

        assertEquals(bare, decode(InboxContentCodec.encode(bare)))
    }

    @Test
    fun `an action without a url key reads as having no url`() {
        val json = v1With(
            "actions",
            JSONArray("""[{"id":"o","label":"O","type":"open_app"}]""")
        )

        assertEquals(
            listOf(InboxRecordAction("o", "O", InboxRecordDestination("open_app", null))),
            decode(json).actions
        )
    }

    @Test
    fun `a button that cannot be read is skipped and the others are kept`() {
        val json = v1With(
            "actions",
            JSONArray(
                """[{"id":"a","label":"A","type":"open_app"},{"id":"b"},""" +
                    """{"id":"c","label":"C","type":"open_app"}]"""
            )
        )

        assertEquals(listOf("a", "c"), decode(json).actions.map { it.id })
        verify { spyLog.warning(any(), any()) }
    }

    @Test
    fun `actions that are not a list read as empty and the rest is kept`() {
        val record = decode(v1With("actions", "nope"))

        assertEquals(emptyList<InboxRecordAction>(), record.actions)
        assertEquals(content.copy(actions = emptyList()), record)
        verify { spyLog.warning(any(), any()) }
    }

    @Test
    fun `custom data with a value that is not text reads as empty and the rest is kept`() {
        val record = decode(v1With("customData", JSONObject("""{"promo":"SALE20","n":3}""")))

        assertEquals(emptyMap<String, String>(), record.customData)
        assertEquals(content.copy(customData = emptyMap()), record)
    }

    @Test
    fun `media that cannot be read reads as none and the rest is kept`() {
        val record = decode(v1With("media", JSONObject("""{"type":"png"}""")))

        assertNull(record.media)
        assertEquals(content.copy(media = null), record)
    }

    @Test
    fun `a badge that is not a number reads as none`() {
        assertNull(decode(v1With("badge", "lots")).badge)
    }

    @Test
    fun `a missing or unreadable receive time falls back to the send time`() {
        assertEquals(sentAt, decode(v1With("receivedAt", null)).receivedAt)
        assertEquals(sentAt, decode(v1With("receivedAt", "soon")).receivedAt)
    }

    @Test
    fun `a blob that is not JSON reads as default push content`() {
        assertEquals(
            InboxPushContentRecord(null, null, null, emptyList(), emptyMap(), null, sentAt),
            decode("{not json")
        )
        verify { spyLog.warning(any(), any()) }
    }

    @Test
    fun `a blob that is not JSON reads as the fallback text and default push content`() {
        assertEquals(
            InboxPushContentRecord("Title", "Body", null, emptyList(), emptyMap(), null, sentAt),
            InboxContentCodec.decodePush("{not json", sentAt, "Title", "Body")
        )
    }

    /** The JSON as plain maps and lists, so key order is not part of the comparison */
    private fun structure(value: Any?): Any? = when (value) {
        is JSONObject -> value.keys().asSequence().associateWith { structure(value.get(it)) }
        is JSONArray -> List(value.length()) { structure(value.get(it)) }
        JSONObject.NULL -> null
        else -> value
    }
}
