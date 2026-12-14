package com.klaviyo.inbox

import com.klaviyo.fixtures.BaseTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

internal class InboxMessageMapperTest : BaseTest() {

    /**
     * Every field holds a different value, so a swapped pair fails
     */
    private val entity = inboxMessageEntity(
        id = "tm-7",
        companyId = "company",
        title = "Sale today",
        body = "Everything is 20% off",
        defaultDestination = InboxRecordDestination("deep_link", "myapp://sale"),
        mediaUrl = "https://cdn.example.com/sale.png",
        mediaType = "png",
        customData = mapOf("promo" to "SALE20"),
        actions = listOf(
            InboxRecordAction("shop", "Shop", InboxRecordDestination("deep_link", "myapp://shop")),
            InboxRecordAction("site", "Visit", InboxRecordDestination("open_url", "https://a.com")),
            InboxRecordAction("open", "Open", InboxRecordDestination("open_app", null))
        ),
        sentAt = 5_000L,
        badge = 3,
        receivedAt = 6_000L,
        isRead = true,
        isArchived = true
    )

    @Test
    fun `a stored row maps every field to the public message`() {
        val message = entity.toInboxMessage()

        assertEquals("tm-7", message.id)
        assertEquals("Sale today", message.title)
        assertEquals("Everything is 20% off", message.body)
        assertEquals(InboxMessageType.PUSH, message.type)
        assertEquals("https://cdn.example.com/sale.png", message.thumbnailUrl)
        assertEquals(InboxMedia("https://cdn.example.com/sale.png", "png"), message.push.media)
        assertEquals("Sale today", message.push.title)
        assertEquals("Everything is 20% off", message.push.body)
        assertEquals(mapOf("promo" to "SALE20"), message.push.customData)
        assertEquals(5_000L, message.sentAt)
        assertEquals(6_000L, message.push.receivedAt)
        assertEquals(3, message.push.badge)
        assertEquals(true, message.state.isRead)
        assertEquals(true, message.state.isArchived)
        assertEquals(InboxMessageDelivery.CAPTURED, message.delivery)
    }

    @Test
    fun `a deep link default destination keeps its type and URL`() {
        val destination = entity.toInboxMessage().defaultDestination

        assertEquals(InboxDestinationType.DEEP_LINK, destination.type)
        assertEquals("myapp://sale", destination.url)
    }

    @Test
    fun `every action keeps its ID, label, type and URL in order`() {
        val actions = entity.toInboxMessage().push.actions

        assertEquals(listOf("shop", "site", "open"), actions.map { it.id })
        assertEquals(listOf("Shop", "Visit", "Open"), actions.map { it.label })
        assertEquals(
            listOf(
                InboxDestinationType.DEEP_LINK,
                InboxDestinationType.OPEN_URL,
                InboxDestinationType.OPEN_APP
            ),
            actions.map { it.destination.type }
        )
        assertEquals(
            listOf("myapp://shop", "https://a.com", null),
            actions.map { it.destination.url }
        )
    }

    @Test
    fun `a message with only the required fields maps its absent ones to null`() {
        val message = inboxMessageEntity(title = null).toInboxMessage()

        assertNull(message.title)
        assertNull(message.body)
        assertNull(message.thumbnailUrl)
        assertNull(message.push.media)
        assertEquals(1_000L, message.sentAt)
        assertNull(message.push.badge)
        assertEquals(emptyList<InboxAction>(), message.push.actions)
        assertEquals(false, message.state.isRead)
        assertEquals(false, message.state.isArchived)
        assertEquals(InboxDestinationType.OPEN_APP, message.defaultDestination.type)
        assertNull(message.defaultDestination.url)
    }

    @Test
    fun `the internal expiry and update time carry over`() {
        val message = inboxMessageEntity(expiresAt = 9_000L, updatedAt = 8_000L).toInboxMessage()

        assertEquals(9_000L, message.expiresAt)
        assertEquals(8_000L, message.state.updatedAt)
    }

    @Test
    fun `a message with no expiry or state change maps both to null`() {
        val message = inboxMessageEntity().toInboxMessage()

        assertNull(message.expiresAt)
        assertNull(message.state.updatedAt)
    }

    @Test
    fun `the attribution map stringifies every stored entry`() {
        val message = inboxMessageEntity(
            attributionJson = """{"tm":"tm-7","c":"company","flag":true,"off":false,""" +
                """"count":3,"nested":{"a":1},"gone":null}"""
        ).toInboxMessage()

        assertEquals(
            mapOf(
                "tm" to "tm-7",
                "c" to "company",
                "flag" to "1",
                "off" to "0",
                "count" to "3",
                "nested" to """{"a":1}"""
            ),
            message.attribution
        )
    }

    @Test
    fun `a missing or unreadable attribution maps to an empty map`() {
        assertEquals(
            emptyMap<String, String>(),
            inboxMessageEntity(attributionJson = null).toInboxMessage().attribution
        )
        assertEquals(
            emptyMap<String, String>(),
            inboxMessageEntity(attributionJson = "{not json").toInboxMessage().attribution
        )
    }

    @Test
    fun `a message prints without its attribution values`() {
        val message = inboxMessageEntity(attributionJson = """{"customer":"jane@example.com"}""")
            .toInboxMessage()

        assertEquals("jane@example.com", message.attribution["customer"])
        assertFalse(message.toString().contains("jane@example.com"))
    }

    @Test
    fun `unknown content prints without its raw payload`() {
        val content = InboxContent.Unknown("coupon", """{"code":"SECRET20"}""")

        assertEquals("""{"code":"SECRET20"}""", content.json)
        assertEquals("Unknown(rawType=coupon)", content.toString())
    }

    @Test
    fun `the message type is derived from its content`() {
        assertEquals(InboxMessageType.PUSH, entity.toInboxMessage().type)
        assertEquals(InboxMessageType.UNKNOWN, InboxContent.Unknown("coupon", "{}").type)
    }

    @Test
    fun `a stored delivery maps to the public delivery`() {
        assertEquals(
            InboxMessageDelivery.SERVER,
            inboxMessageEntity(delivery = "server").toInboxMessage().delivery
        )
    }

    @Test
    fun `a stored type with no case maps to unknown content kept as it was stored`() {
        val json = """{"code":"SAVE10"}"""

        val message = inboxMessageEntity(type = "coupon", contentJson = json).toInboxMessage()

        assertEquals(InboxMessageType.UNKNOWN, message.type)
        assertEquals(InboxContent.Unknown("coupon", json), message.content)
        assertEquals("Title tm-1", message.title)
    }

    @Test
    fun `a damaged push blob maps to the envelope text with defaults and the message stays a push`() {
        val message = inboxMessageEntity(
            title = "Envelope title",
            body = "Envelope body",
            sentAt = 2_000L,
            receivedAt = 3_000L,
            contentJson = "{not json"
        ).toInboxMessage()

        assertEquals(InboxMessageType.PUSH, message.type)
        assertEquals(
            PushContent(
                "Envelope title",
                "Envelope body",
                null,
                emptyList(),
                emptyMap(),
                null,
                2_000L
            ),
            message.push
        )
    }

    @Test
    fun `a damaged push blob with no envelope text maps to no text`() {
        val message = inboxMessageEntity(title = null, body = null, contentJson = "{not json")
            .toInboxMessage()

        assertEquals(null, message.push.title)
        assertEquals(null, message.push.body)
    }
}
