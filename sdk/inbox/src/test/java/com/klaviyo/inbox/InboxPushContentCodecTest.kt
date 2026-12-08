package com.klaviyo.inbox

import com.klaviyo.fixtures.BaseTest
import io.mockk.verify
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

internal class InboxPushContentCodecTest : BaseTest() {

    private val content = InboxPushContent(
        customData = mapOf("promo" to "SALE20", "tier" to "gold"),
        actions = listOf(
            InboxRecordAction("shop", "Shop", InboxRecordDestination("deep_link", "myapp://shop")),
            InboxRecordAction("open", "Open", InboxRecordDestination("open_app", null))
        ),
        collapseId = "sale",
        badge = 3
    )

    // Stored v1 layout. Rows written by a released SDK must keep reading back, so changing this
    // fixture means adding a migration.
    private val v1Json = """
        {
          "customData": {"promo":"SALE20","tier":"gold"},
          "actions": [
            {"id":"shop","label":"Shop","type":"deep_link","url":"myapp://shop"},
            {"id":"open","label":"Open","type":"open_app","url":null}
          ],
          "collapseId": "sale",
          "badge": 3
        }
    """.trimIndent()

    @Test
    fun `content is written in the v1 layout`() {
        assertTrue(JSONObject(v1Json).similar(JSONObject(InboxPushContentCodec.encode(content))))
    }

    @Test
    fun `content is read from the v1 layout`() {
        assertEquals(content, InboxPushContentCodec.decode(v1Json))
    }

    @Test
    fun `content round trips`() {
        assertEquals(content, InboxPushContentCodec.decode(InboxPushContentCodec.encode(content)))
    }

    @Test
    fun `empty content round trips`() {
        val empty = InboxPushContent()

        assertEquals(empty, InboxPushContentCodec.decode(InboxPushContentCodec.encode(empty)))
    }

    @Test
    fun `an action without a url key reads as having no url`() {
        val json = """{"actions":[{"id":"open","label":"Open","type":"open_app"}]}"""

        assertEquals(
            listOf(InboxRecordAction("open", "Open", InboxRecordDestination("open_app", null))),
            InboxPushContentCodec.decode(json).actions
        )
    }

    @Test
    fun `missing keys read as empty values`() {
        assertEquals(InboxPushContent(), InboxPushContentCodec.decode("{}"))
    }

    @Test
    fun `malformed stored content reads as empty and logs a warning`() {
        assertEquals(InboxPushContent(), InboxPushContentCodec.decode("{not json"))

        verify { spyLog.warning(any(), any()) }
    }

    @Test
    fun `an action missing a required key reads the whole content as empty and logs a warning`() {
        val withoutKey = mapOf(
            "id" to """{"actions":[{"label":"Shop","type":"open_app"}]}""",
            "label" to """{"actions":[{"id":"shop","type":"open_app"}]}""",
            "type" to """{"actions":[{"id":"shop","label":"Shop"}]}"""
        )

        withoutKey.forEach { (missing, json) ->
            assertEquals("missing $missing", InboxPushContent(), InboxPushContentCodec.decode(json))
        }

        verify(exactly = withoutKey.size) { spyLog.warning(any(), any()) }
    }
}
