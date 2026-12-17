package com.klaviyo.inbox

import com.klaviyo.core.Constants
import com.klaviyo.fixtures.BaseTest
import com.klaviyo.inbox.InboxPushFixtures.COMPANY_ID
import com.klaviyo.inbox.InboxPushFixtures.FCM_MESSAGE_ID
import com.klaviyo.inbox.InboxPushFixtures.SENT_AT_MILLIS
import com.klaviyo.inbox.InboxPushFixtures.TRANSMISSION_ID
import com.klaviyo.inbox.InboxPushFixtures.actionButtons
import com.klaviyo.inbox.InboxPushFixtures.canonicalPayload
import com.klaviyo.inbox.InboxPushFixtures.remoteMessage
import com.klaviyo.inbox.InboxPushFixtures.tracking
import com.klaviyo.inbox.InboxPushNormalizer.toInboxMessageEntity
import io.mockk.clearMocks
import io.mockk.verify
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

internal class InboxPushNormalizerTest : BaseTest() {

    private val receivedAt = 1_791_313_260_000L

    @Before
    override fun setup() {
        super.setup()
        InboxPushFixtures.mockUriParsing()
    }

    @After
    override fun cleanup() {
        InboxPushFixtures.unmockUriParsing()
        super.cleanup()
    }

    private fun normalize(
        data: Map<String, String> = canonicalPayload(),
        messageId: String? = FCM_MESSAGE_ID
    ) = remoteMessage(data, messageId).toInboxMessageEntity(receivedAt)

    private fun canonicalWith(vararg changes: Pair<String, String?>) = canonicalPayload().apply {
        changes.forEach { (key, value) -> if (value == null) remove(key) else put(key, value) }
    }

    @Test
    fun `canonical payload maps every field`() {
        val expected = inboxMessageEntity(
            id = TRANSMISSION_ID,
            companyId = COMPANY_ID,
            title = "Sale today",
            body = "Everything is 20% off",
            defaultDestination = InboxRecordDestination(
                Constants.ACTION_TYPE_DEEP_LINK,
                "myapp://sale"
            ),
            mediaUrl = "https://cdn.example.com/sale.png",
            mediaType = "png",
            customData = mapOf("promo" to "SALE20"),
            actions = listOf(
                InboxRecordAction(
                    "shop",
                    "Shop",
                    InboxRecordDestination(Constants.ACTION_TYPE_DEEP_LINK, "myapp://shop")
                ),
                InboxRecordAction(
                    "site",
                    "Website",
                    InboxRecordDestination(Constants.ACTION_TYPE_OPEN_URL, "https://example.com")
                ),
                InboxRecordAction(
                    "open",
                    "Open",
                    InboxRecordDestination(Constants.ACTION_TYPE_OPEN_APP, null)
                )
            ),
            sentAt = SENT_AT_MILLIS,
            badge = 3,
            receivedAt = receivedAt,
            attributionJson = null
        )

        assertEquals(expected, normalize()?.copy(attributionJson = null))
    }

    @Test
    fun `new messages are unread and unarchived`() {
        val entity = normalize()

        assertFalse(entity?.isRead ?: true)
        assertFalse(entity?.isArchived ?: true)
    }

    @Test
    fun `raw tracking data keeps every key except the push token`() {
        val raw = JSONObject(normalize()?.attributionJson.orEmpty())

        assertFalse(raw.has("pt"))
        assertEquals(TRANSMISSION_ID, raw.getString("tm"))
        assertEquals("campaign-1", raw.getString("\$campaign"))
    }

    @Test
    fun `title-only and body-only payloads are captured`() {
        assertEquals("Sale today", normalize(canonicalWith("body" to null))?.title)
        assertEquals("Everything is 20% off", normalize(canonicalWith("title" to null))?.body)
    }

    @Test
    fun `a push without title or body is not captured`() {
        assertNull(normalize(canonicalWith("title" to null, "body" to null)))
    }

    @Test
    fun `web_url is the default destination when there is no deep link`() {
        val record = normalize(
            canonicalWith("url" to null, "web_url" to "https://example.com/sale")
        )

        assertEquals(
            InboxRecordDestination(Constants.ACTION_TYPE_OPEN_URL, "https://example.com/sale"),
            record?.defaultDestination
        )
    }

    @Test
    fun `a disallowed web_url scheme falls back to opening the app`() {
        val record = normalize(canonicalWith("url" to null, "web_url" to "javascript:alert(1)"))

        assertEquals(
            InboxRecordDestination(Constants.ACTION_TYPE_OPEN_APP, null),
            record?.defaultDestination
        )
    }

    @Test
    fun `unknown and invalid actions are dropped and at most three are kept`() {
        val buttons = actionButtons(
            mapOf("id" to "a", "label" to "A", "action" to "share"),
            mapOf(
                "id" to "b",
                "label" to "B",
                "action" to "open_url",
                "url" to "javascript:alert(1)"
            ),
            mapOf("id" to "c", "label" to "C", "action" to "open_app"),
            mapOf("id" to "d", "label" to "D", "action" to "open_app"),
            mapOf("id" to "e", "label" to "E", "action" to "open_app"),
            mapOf("id" to "f", "label" to "F", "action" to "open_app")
        )

        val record = normalize(canonicalWith("action_buttons" to buttons))

        assertEquals(listOf("c", "d", "e"), record?.pushContent()?.actions?.map { it.id })
    }

    @Test
    fun `missing optional fields map to empty values`() {
        val record = normalize(
            canonicalWith(
                "url" to null,
                "image_url" to null,
                "image_type" to null,
                "key_value_pairs" to null,
                "action_buttons" to null,
                "notification_tag" to null
            )
        )

        assertEquals(
            InboxRecordDestination(Constants.ACTION_TYPE_OPEN_APP, null),
            record?.defaultDestination
        )
        assertNull(record?.pushContent()?.media?.url)
        assertNull(record?.pushContent()?.media?.type)
        assertEquals(emptyMap<String, String>(), record?.pushContent()?.customData)
        assertEquals(emptyList<InboxRecordAction>(), record?.pushContent()?.actions)
    }

    @Test
    fun `malformed key_value_pairs map to empty custom data`() {
        assertEquals(
            emptyMap<String, String>(),
            normalize(canonicalWith("key_value_pairs" to "{not json"))?.pushContent()?.customData
        )
    }

    @Test
    fun `a push without a transmission ID is not captured`() {
        assertNull(normalize(canonicalWith("_k" to tracking("tm" to null))))
        assertNull(normalize(canonicalWith("_k" to tracking("tm" to ""))))
    }

    @Test
    fun `the company is the one in the payload, not the configured key`() {
        assertEquals(COMPANY_ID, normalize()?.companyId)
        assertEquals(
            "Other1",
            normalize(canonicalWith("_k" to tracking("c" to "Other1")))?.companyId
        )
    }

    @Test
    fun `a push without a company ID is not captured`() {
        assertNull(normalize(canonicalWith("_k" to tracking("c" to null))))
        assertNull(normalize(canonicalWith("_k" to tracking("c" to ""))))
    }

    @Test
    fun `a push without tracking data is not captured`() {
        assertNull(normalize(canonicalWith("_k" to "{not json")))
        verify { spyLog.warning(any(), null) }
    }

    @Test
    fun `a push without a valid timestamp is not captured and logs a warning`() {
        listOf("yesterday", "", null).forEach { timestamp ->
            clearMocks(spyLog, answers = false)
            assertNull(normalize(canonicalWith("_k" to tracking("timestamp" to timestamp))))
            verify { spyLog.warning(any(), null) }
        }
    }

    @Test
    fun `badge is empty when absent or not a number`() {
        assertNull(normalize(canonicalWith("notification_count" to null))?.pushContent()?.badge)
        assertNull(normalize(canonicalWith("notification_count" to "lots"))?.pushContent()?.badge)
    }

    // Thumbnail rule

    private fun thumbnailOf(imageType: String?, imageUrl: String = "https://cdn.example.com/a.png") =
        normalize(canonicalWith("image_url" to imageUrl, "image_type" to imageType))?.thumbnailUrl

    @Test
    fun `an image extension or MIME type gives a thumbnail in any case`() {
        listOf(
            "jpg", "jpeg", "png", "gif", "webp",
            "image/jpeg", "image/png", "image/gif", "image/webp",
            "PNG", "Image/PNG", " png "
        ).forEach { type ->
            assertEquals("type '$type'", "https://cdn.example.com/a.png", thumbnailOf(type))
        }
    }

    @Test
    fun `a missing or blank image type gives a thumbnail`() {
        assertEquals("https://cdn.example.com/a.png", thumbnailOf(null))
        assertEquals("https://cdn.example.com/a.png", thumbnailOf(""))
    }

    @Test
    fun `a type that is not an image gives no thumbnail but keeps the media`() {
        listOf("mp4", "video/mp4", "audio/mpeg", "svg").forEach { type ->
            val entity = normalize(
                canonicalWith("image_url" to "https://cdn.example.com/a.mp4", "image_type" to type)
            )

            assertNull("type '$type'", entity?.thumbnailUrl)
            assertEquals(
                InboxRecordMedia("https://cdn.example.com/a.mp4", type),
                entity?.pushContent()?.media
            )
        }
    }

    @Test
    fun `a URL that is not http or https gives no thumbnail but keeps the media`() {
        val entity = normalize(canonicalWith("image_url" to "ftp://cdn.example.com/a.png"))

        assertNull(entity?.thumbnailUrl)
        assertEquals("ftp://cdn.example.com/a.png", entity?.pushContent()?.media?.url)
    }

    @Test
    fun `an http URL gives a thumbnail`() {
        assertEquals(
            "http://cdn.example.com/a.png",
            thumbnailOf("png", "http://cdn.example.com/a.png")
        )
    }

    // Custom data

    @Test
    fun `custom data is stringified by the shared rule`() {
        val pairs = """{"on":true,"off":false,"n":3,"whole":1.0,"nested":{"b":1,"a":2},""" +
            """"list":[1,2],"gone":null,"s":"x"}"""

        assertEquals(
            mapOf(
                "on" to "1",
                "off" to "0",
                "n" to "3",
                "whole" to "1",
                "nested" to """{"a":2,"b":1}""",
                "list" to "[1,2]",
                "s" to "x"
            ),
            normalize(canonicalWith("key_value_pairs" to pairs))?.pushContent()?.customData
        )
    }

    // Attribution

    @Test
    fun `attribution keeps tm, c, timestamp and the rest of _k except the push token`() {
        val attribution = normalize(
            canonicalWith("_k" to tracking("t" to "flow", "flag" to true, "n" to 2))
        )?.toInboxMessage()?.attribution

        assertEquals(TRANSMISSION_ID, attribution?.get("tm"))
        assertEquals(COMPANY_ID, attribution?.get("c"))
        assertEquals("2026-10-06T19:00:00.123456+00:00", attribution?.get("timestamp"))
        assertEquals("flow", attribution?.get("t"))
        assertEquals("1", attribution?.get("flag"))
        assertEquals("2", attribution?.get("n"))
        assertNull(attribution?.get("pt"))
    }

    // Unreadable pieces keep their defaults

    @Test
    fun `unreadable pieces keep their defaults and the push is still captured`() {
        val entity = normalize(
            canonicalWith(
                "action_buttons" to "{not json",
                "key_value_pairs" to "{not json",
                "image_url" to "not a url",
                "notification_count" to "lots",
                "url" to null,
                "web_url" to "javascript:alert(1)"
            )
        )

        val content = entity?.pushContent()
        assertEquals(emptyList<InboxRecordAction>(), content?.actions)
        assertEquals(emptyMap<String, String>(), content?.customData)
        assertNull(content?.media)
        assertNull(entity?.thumbnailUrl)
        assertNull(content?.badge)
        assertEquals(
            InboxRecordDestination(Constants.ACTION_TYPE_OPEN_APP, null),
            entity?.defaultDestination
        )
        assertEquals(InboxMessageEntity.TYPE_PUSH, entity?.type)
    }

    // Expiry from the payload

    private fun expiresAtOf(value: String?) = normalize(canonicalWith("expires_at" to value))?.expiresAt

    @Test
    fun `expires_at is stored as epoch milliseconds`() {
        val expected = 1_798_124_351_000L // 2026-12-24T14:59:11Z

        assertEquals(expected, expiresAtOf("2026-12-24T14:59:11+00:00"))
        assertEquals(expected, expiresAtOf("2026-12-24T14:59:11Z"))
        assertEquals(expected, expiresAtOf("2026-12-24T09:59:11-05:00"))
        assertEquals(expected + 123, expiresAtOf("2026-12-24T14:59:11.123Z"))
        assertEquals(expected + 123, expiresAtOf("2026-12-24T14:59:11.123456+00:00"))
    }

    @Test
    fun `expires_at in epoch seconds is stored as epoch milliseconds`() {
        assertEquals(1_798_124_351_000L, expiresAtOf("1798124351"))
        assertEquals(1_798_124_351_000L, expiresAtOf(" 1798124351 "))
    }

    @Test
    fun `a missing or unreadable expires_at stores no expiry and still captures the push`() {
        listOf(null, "", "abc", "2026-12-24", "2026-12-24T14:59:11", "0", "-5", "1.5", "99999999999999999").forEach { value ->
            val entity = normalize(canonicalWith("expires_at" to value))

            assertEquals("value '$value'", TRANSMISSION_ID, entity?.id)
            assertNull("value '$value'", entity?.expiresAt)
        }
    }

    @Test
    fun `an expires_at in the past is stored as it is`() {
        assertEquals(1_000L, expiresAtOf("1970-01-01T00:00:01Z"))
    }
}
