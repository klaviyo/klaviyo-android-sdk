package com.klaviyo.pushFcm

import android.content.Intent
import android.net.Uri
import com.google.firebase.messaging.RemoteMessage
import com.klaviyo.fixtures.BaseTest
import com.klaviyo.pushFcm.KlaviyoNotification.Companion.ACTION_BUTTONS_KEY
import com.klaviyo.pushFcm.KlaviyoNotification.Companion.BODY_KEY
import com.klaviyo.pushFcm.KlaviyoNotification.Companion.KEY_VALUE_PAIRS_KEY
import com.klaviyo.pushFcm.KlaviyoNotification.Companion.TITLE_KEY
import com.klaviyo.pushFcm.KlaviyoRemoteMessage.ActionButton
import com.klaviyo.pushFcm.KlaviyoRemoteMessage.CarouselCard
import com.klaviyo.pushFcm.KlaviyoRemoteMessage.CarouselCardAction
import com.klaviyo.pushFcm.KlaviyoRemoteMessage.actionButtons
import com.klaviyo.pushFcm.KlaviyoRemoteMessage.appendActionButtonExtras
import com.klaviyo.pushFcm.KlaviyoRemoteMessage.appendCarouselCardExtras
import com.klaviyo.pushFcm.KlaviyoRemoteMessage.carouselBody
import com.klaviyo.pushFcm.KlaviyoRemoteMessage.carouselCards
import com.klaviyo.pushFcm.KlaviyoRemoteMessage.carouselTitle
import com.klaviyo.pushFcm.KlaviyoRemoteMessage.hasKlaviyoKeyValuePairs
import com.klaviyo.pushFcm.KlaviyoRemoteMessage.isKlaviyoMessage
import com.klaviyo.pushFcm.KlaviyoRemoteMessage.isKlaviyoNotification
import com.klaviyo.pushFcm.KlaviyoRemoteMessage.keyValuePairs
import com.klaviyo.pushFcm.KlaviyoRemoteMessage.webUrl
import com.klaviyo.pushFcm.carousel.CarouselConstants.CAROUSEL_BODY_PARAMETER
import com.klaviyo.pushFcm.carousel.CarouselConstants.CAROUSEL_TITLE_PARAMETER
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.verify
import java.net.URL
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class KlaviyoRemoteMessageTest : BaseTest() {
    private companion object {
        /** Payload key holding the carousel card array; mirrors `CarouselConstants.CAROUSEL_CARDS_PARAMETER`. */
        const val CAROUSEL_CARDS_KEY = "carousel_cards"
    }

    @Before
    override fun setup() {
        super.setup()
        mockkStatic(Uri::class)
    }

    @After
    override fun cleanup() {
        unmockkStatic(Uri::class)
        super.cleanup()
    }

    private val stubKeyValuePairs = mapOf(
        "test_key_1" to "test_value_1",
        "test_key_2" to "test_value_2",
        "test_key_3" to "test_value_3"
    )
    private val stubMessage = mutableMapOf(
        "_k" to "",
        TITLE_KEY to "test title",
        BODY_KEY to "test body",
        KEY_VALUE_PAIRS_KEY to JSONObject(stubKeyValuePairs).toString()
    )

    @Test
    fun `Test isKlaviyoMessage`() {
        val msg = mockk<RemoteMessage>()
        every { msg.data } returns stubMessage

        assert(msg.isKlaviyoMessage)
    }

    @Test
    fun `Test isKlaviyoNotification`() {
        val msg = mockk<RemoteMessage>()
        every { msg.data } returns stubMessage

        assert(msg.isKlaviyoNotification)
    }

    @Test
    fun `Test message is silent push`() {
        val msg = mockk<RemoteMessage>()

        stubMessage.remove("title")
        stubMessage.remove("body")
        every { msg.data } returns stubMessage

        assert(!msg.isKlaviyoNotification)
    }

    @Test
    fun `Test Key-Value Pairs Deserialization`() {
        val msg = mockk<RemoteMessage>()
        every { msg.data } returns stubMessage

        assert(msg.hasKlaviyoKeyValuePairs)
        assert(msg.keyValuePairs == stubKeyValuePairs)
    }

    @Test
    fun `Test Action Buttons Deserialization`() {
        val actionButtonsData = listOf(
            mapOf(
                "id" to "com.klaviyo.test.view",
                "label" to "View Order",
                "action" to "deep_link",
                "url" to "klaviyotest://view-order"
            ),
            mapOf(
                "id" to "com.klaviyo.test.open",
                "label" to "Open App",
                "action" to "open_app"
            )
        )
        val actionButtonsJson = JSONArray(actionButtonsData).toString()

        val messageWithActions = stubMessage.toMutableMap().apply {
            put(ACTION_BUTTONS_KEY, actionButtonsJson)
        }

        val msg = mockk<RemoteMessage>()
        every { msg.data } returns messageWithActions

        val buttons = msg.actionButtons
        assert(buttons != null)
        assert(buttons?.size == 2)

        // First button is DeepLink type
        val firstButton = buttons?.get(0)
        assert(firstButton is ActionButton.DeepLink)
        assert(firstButton?.id == "com.klaviyo.test.view")
        assert(firstButton?.label == "View Order")
        assert((firstButton as? ActionButton.DeepLink)?.url == "klaviyotest://view-order")

        // Second button is OpenApp type
        val secondButton = buttons?.get(1)
        assert(secondButton is ActionButton.OpenApp)
        assert(secondButton?.id == "com.klaviyo.test.open")
        assert(secondButton?.label == "Open App")
    }

    @Test
    fun `Test Action Buttons returns null when not present`() {
        val msg = mockk<RemoteMessage>()
        every { msg.data } returns stubMessage

        assert(msg.actionButtons == null)
    }

    @Test
    fun `Test parser correctly handles exact case-sensitive action types`() {
        val actionButtonsData = listOf(
            mapOf(
                "id" to "deepLink",
                "label" to "Deep Link Button",
                "action" to "deep_link", // Correct case
                "url" to "test://url"
            ),
            mapOf(
                "id" to "openApp",
                "label" to "Open App Button",
                "action" to "open_app" // Correct case
            )
        )
        val actionButtonsJson = JSONArray(actionButtonsData).toString()

        val messageWithActions = stubMessage.toMutableMap().apply {
            put(ACTION_BUTTONS_KEY, actionButtonsJson)
        }

        val msg = mockk<RemoteMessage>()
        every { msg.data } returns messageWithActions

        val buttons = msg.actionButtons
        assert(buttons != null)
        assert(buttons?.size == 2)
        assert(buttons?.get(0) is ActionButton.DeepLink)
        assert(buttons?.get(1) is ActionButton.OpenApp)
    }

    @Test
    fun `Test parser is case-sensitive and skips incorrect casing`() {
        val actionButtonsData = listOf(
            mapOf(
                "id" to "test1",
                "label" to "Test 1",
                "action" to "DEEP_LINK", // Wrong case
                "url" to "test://url1"
            ),
            mapOf(
                "id" to "test2",
                "label" to "Test 2",
                "action" to "Deep_Link", // Wrong case
                "url" to "test://url2"
            ),
            mapOf(
                "id" to "test3",
                "label" to "Test 3",
                "action" to "OPEN_APP" // Wrong case
            )
        )
        val actionButtonsJson = JSONArray(actionButtonsData).toString()

        val messageWithActions = stubMessage.toMutableMap().apply {
            put(ACTION_BUTTONS_KEY, actionButtonsJson)
        }

        val msg = mockk<RemoteMessage>()
        every { msg.data } returns messageWithActions

        val buttons = msg.actionButtons
        // All buttons should be skipped due to incorrect casing
        assert(buttons == null)
    }

    @Test
    fun `Test parser skips buttons with unknown action types`() {
        val actionButtonsData = listOf(
            mapOf("id" to "test1", "label" to "Test 1", "action" to "unknown_action"),
            mapOf("id" to "test2", "label" to "Test 2", "action" to "invalid"),
            mapOf("id" to "test3", "label" to "Test 3", "action" to "future_type")
        )
        val actionButtonsJson = JSONArray(actionButtonsData).toString()

        val messageWithActions = stubMessage.toMutableMap().apply {
            put(ACTION_BUTTONS_KEY, actionButtonsJson)
        }

        val msg = mockk<RemoteMessage>()
        every { msg.data } returns messageWithActions

        val buttons = msg.actionButtons
        // All buttons should be skipped due to unknown action types
        assert(buttons == null)
    }

    @Test
    fun `Test Action Button with OPEN_APP and no URL`() {
        val actionButtonsData = listOf(
            mapOf(
                "id" to "com.klaviyo.test.open",
                "label" to "Open App",
                "action" to "open_app"
                // No URL provided
            )
        )
        val actionButtonsJson = JSONArray(actionButtonsData).toString()

        val messageWithActions = stubMessage.toMutableMap().apply {
            put(ACTION_BUTTONS_KEY, actionButtonsJson)
        }

        val msg = mockk<RemoteMessage>()
        every { msg.data } returns messageWithActions

        val buttons = msg.actionButtons
        assert(buttons != null)
        assert(buttons?.size == 1)

        val button = buttons?.get(0)
        assert(button is ActionButton.OpenApp)
        assert(button?.id == "com.klaviyo.test.open")
        assert(button?.label == "Open App")
    }

    @Test
    fun `Test Action Button with empty URL creates OpenApp type`() {
        val actionButtonsData = listOf(
            mapOf(
                "id" to "open.app",
                "label" to "Open App",
                "action" to "open_app",
                "url" to ""
            )
        )
        val actionButtonsJson = JSONArray(actionButtonsData).toString()

        val messageWithActions = stubMessage.toMutableMap().apply {
            put(ACTION_BUTTONS_KEY, actionButtonsJson)
        }

        val msg = mockk<RemoteMessage>()
        every { msg.data } returns messageWithActions

        val buttons = msg.actionButtons
        assert(buttons != null)
        assert(buttons?.size == 1)
        assert(buttons?.get(0) is ActionButton.OpenApp)
    }

    @Test
    fun `Test Action Button with blank URL creates OpenApp type`() {
        val actionButtonsData = listOf(
            mapOf(
                "id" to "open.app",
                "label" to "Open App",
                "action" to "open_app",
                "url" to "   "
            )
        )
        val actionButtonsJson = JSONArray(actionButtonsData).toString()

        val messageWithActions = stubMessage.toMutableMap().apply {
            put(ACTION_BUTTONS_KEY, actionButtonsJson)
        }

        val msg = mockk<RemoteMessage>()
        every { msg.data } returns messageWithActions

        val buttons = msg.actionButtons
        assert(buttons != null)
        assert(buttons?.size == 1)
        assert(buttons?.get(0) is ActionButton.OpenApp)
    }

    @Test
    fun `Test Action Button with blank label is skipped`() {
        val actionButtonsData = listOf(
            mapOf(
                "id" to "open.app",
                "label" to "",
                "action" to "open_app"
            )
        )
        val actionButtonsJson = JSONArray(actionButtonsData).toString()

        val messageWithActions = stubMessage.toMutableMap().apply {
            put(ACTION_BUTTONS_KEY, actionButtonsJson)
        }

        val msg = mockk<RemoteMessage>()
        every { msg.data } returns messageWithActions

        val buttons = msg.actionButtons
        assert(buttons == null)
    }

    @Test
    fun `Test Action Button with null label is skipped`() {
        val actionButtonsJson = JSONArray().put(
            JSONObject()
                .put("id", "open.app")
                .put("label", JSONObject.NULL)
                .put("action", "open_app")
        ).toString()

        val messageWithActions = stubMessage.toMutableMap().apply {
            put(ACTION_BUTTONS_KEY, actionButtonsJson)
        }

        val msg = mockk<RemoteMessage>()
        every { msg.data } returns messageWithActions

        val buttons = msg.actionButtons
        assert(buttons == null)
    }

    @Test
    fun `Test DEEP_LINK Action Button without URL is skipped`() {
        val actionButtonsData = listOf(
            mapOf(
                "id" to "deep.link",
                "label" to "Deep Link",
                "action" to "deep_link"
                // No URL
            )
        )
        val actionButtonsJson = JSONArray(actionButtonsData).toString()

        val messageWithActions = stubMessage.toMutableMap().apply {
            put(ACTION_BUTTONS_KEY, actionButtonsJson)
        }

        val msg = mockk<RemoteMessage>()
        every { msg.data } returns messageWithActions

        val buttons = msg.actionButtons
        assert(buttons == null)
    }

    @Test
    fun `Test DEEP_LINK Action Button with null URL is skipped`() {
        val actionButtonsJson = JSONArray().put(
            JSONObject()
                .put("id", "deep.link")
                .put("label", "Deep Link")
                .put("action", "deep_link")
                .put("url", JSONObject.NULL)
        ).toString()

        val messageWithActions = stubMessage.toMutableMap().apply {
            put(ACTION_BUTTONS_KEY, actionButtonsJson)
        }

        val msg = mockk<RemoteMessage>()
        every { msg.data } returns messageWithActions

        val buttons = msg.actionButtons
        assert(buttons == null)
    }

    @Test
    fun `Test parser filters out invalid buttons but keeps valid ones`() {
        val actionButtonsData = listOf(
            mapOf(
                "id" to "valid.deep.link",
                "label" to "Valid Deep Link",
                "action" to "deep_link",
                "url" to "test://valid"
            ),
            mapOf(
                "id" to "invalid.deep.link",
                "label" to "Invalid - deep link no url",
                "action" to "deep_link"
            ),
            mapOf(
                "id" to "valid.button",
                "label" to "Valid Button",
                "action" to "open_app"
            ),
            mapOf(
                "id" to "invalid.button",
                "label" to "Invalid - wrong case",
                "action" to "OPEN_APP"
            ),
            mapOf(
                "id" to "",
                "label" to "",
                "action" to "open_app"
            )
        )
        val actionButtonsJson = JSONArray(actionButtonsData).toString()

        val messageWithActions = stubMessage.toMutableMap().apply {
            put(ACTION_BUTTONS_KEY, actionButtonsJson)
        }

        val msg = mockk<RemoteMessage>()
        every { msg.data } returns messageWithActions

        val buttons = msg.actionButtons
        assert(buttons != null)
        assert(buttons?.size == 2)
        assert(buttons?.get(0) is ActionButton.DeepLink)
        assert(buttons?.get(0)?.label == "Valid Deep Link")
        assert(buttons?.get(1) is ActionButton.OpenApp)
        assert(buttons?.get(1)?.label == "Valid Button")
    }

    @Test
    fun `Test appendActionButtonExtras adds tracking data for OpenApp button`() {
        val intent = mockk<Intent>(relaxed = true)
        val button = ActionButton.OpenApp(
            id = "open.app",
            label = "Open App"
        )

        every { intent.putExtra(any<String>(), any<String>()) } returns intent

        intent.appendActionButtonExtras(button)

        verify { intent.putExtra("com.klaviyo.Button ID", "open.app") }
        verify { intent.putExtra("com.klaviyo.Button Label", "Open App") }
        verify { intent.putExtra("com.klaviyo.Button Action", "Open App") }
        verify(exactly = 0) { intent.putExtra("com.klaviyo.Button Link", any<String>()) }
    }

    @Test
    fun `Test appendActionButtonExtras adds tracking data for DeepLink button`() {
        val intent = mockk<Intent>(relaxed = true)
        val button = ActionButton.DeepLink(
            id = "view.order",
            label = "View Order",
            url = "klaviyotest://order/123"
        )

        every { intent.putExtra(any<String>(), any<String>()) } returns intent

        intent.appendActionButtonExtras(button)

        verify { intent.putExtra("com.klaviyo.Button ID", "view.order") }
        verify { intent.putExtra("com.klaviyo.Button Label", "View Order") }
        verify { intent.putExtra("com.klaviyo.Button Action", "Deep Link") }
        verify { intent.putExtra("com.klaviyo.Button Link", "klaviyotest://order/123") }
    }

    private fun appendCardExtras(title: String?, action: CarouselCardAction): Intent {
        val intent = mockk<Intent>(relaxed = true)
        every { intent.putExtra(any<String>(), any<String>()) } returns intent
        val card = CarouselCard(
            position = 2,
            imageUrl = mockk<URL>(),
            title = title,
            description = "Not reported",
            action = action
        )
        intent.appendCarouselCardExtras(card)
        return intent
    }

    @Test
    fun `Test appendCarouselCardExtras omits title and link for an untitled OpenApp card`() {
        val intent = appendCardExtras(title = null, action = CarouselCardAction.OpenApp)

        verify { intent.putExtra("com.klaviyo.Card Position", "2") }
        verify { intent.putExtra("com.klaviyo.Card Action", "Open App") }
        verify(exactly = 0) { intent.putExtra("com.klaviyo.Card Title", any<String>()) }
        verify(exactly = 0) { intent.putExtra("com.klaviyo.Card Link", any<String>()) }
    }

    @Test
    fun `Test appendCarouselCardExtras adds tracking data for a DeepLink card`() {
        val link = mockk<Uri>()
        every { link.toString() } returns "klaviyotest://product/7"

        val intent = appendCardExtras(title = "Boots", action = CarouselCardAction.DeepLink(link))

        verify { intent.putExtra("com.klaviyo.Card Position", "2") }
        verify { intent.putExtra("com.klaviyo.Card Title", "Boots") }
        verify { intent.putExtra("com.klaviyo.Card Action", "Deep Link") }
        verify { intent.putExtra("com.klaviyo.Card Link", "klaviyotest://product/7") }
        // The description is display-only, like iOS.
        verify(exactly = 0) { intent.putExtra(match { it.contains("Description") }, any<String>()) }
    }

    @Test
    fun `Test appendCarouselCardExtras adds tracking data for an OpenUrl card`() {
        val link = mockk<Uri>()
        every { link.toString() } returns "https://example.com/boots"

        val intent = appendCardExtras(title = "Boots", action = CarouselCardAction.OpenUrl(link))

        verify { intent.putExtra("com.klaviyo.Card Action", "Open URL") }
        verify { intent.putExtra("com.klaviyo.Card Link", "https://example.com/boots") }
    }

    @Test
    fun `Test parser enforces maximum of 3 valid action buttons`() {
        val actionButtonsData = listOf(
            mapOf("id" to "button1", "label" to "Button 1", "action" to "open_app"),
            mapOf("id" to "button2", "label" to "Button 2", "action" to "open_app"),
            mapOf("id" to "button3", "label" to "Button 3", "action" to "open_app"),
            mapOf("id" to "button4", "label" to "Button 4", "action" to "open_app"),
            mapOf("id" to "button5", "label" to "Button 5", "action" to "open_app")
        )
        val actionButtonsJson = JSONArray(actionButtonsData).toString()

        val messageWithActions = stubMessage.toMutableMap().apply {
            put(ACTION_BUTTONS_KEY, actionButtonsJson)
        }

        val msg = mockk<RemoteMessage>()
        every { msg.data } returns messageWithActions

        val buttons = msg.actionButtons
        assert(buttons != null)
        assert(buttons?.size == 3)
        assert(buttons?.get(0)?.id == "button1")
        assert(buttons?.get(0)?.label == "Button 1")
        assert(buttons?.get(1)?.id == "button2")
        assert(buttons?.get(1)?.label == "Button 2")
        assert(buttons?.get(2)?.id == "button3")
        assert(buttons?.get(2)?.label == "Button 3")
    }

    @Test
    fun `Test parser continues past invalid buttons to reach 3 valid buttons`() {
        val actionButtonsData = listOf(
            mapOf("id" to "", "label" to "", "action" to "open_app"), // Invalid - no id/label
            mapOf("id" to "valid1", "label" to "Valid 1", "action" to "open_app"), // Valid
            mapOf("id" to "invalid1", "label" to "Invalid", "action" to "OPEN_APP"), // Invalid - wrong case
            mapOf(
                "id" to "valid2",
                "label" to "Valid 2",
                "action" to "deep_link",
                "url" to "test://2"
            ), // Valid
            mapOf("id" to "invalid2", "label" to "Invalid", "action" to "deep_link"), // Invalid - no url
            mapOf("id" to "valid3", "label" to "Valid 3", "action" to "open_app"), // Valid
            mapOf("id" to "valid4", "label" to "Valid 4", "action" to "open_app") // Should be ignored (>3 valid)
        )
        val actionButtonsJson = JSONArray(actionButtonsData).toString()

        val messageWithActions = stubMessage.toMutableMap().apply {
            put(ACTION_BUTTONS_KEY, actionButtonsJson)
        }

        val msg = mockk<RemoteMessage>()
        every { msg.data } returns messageWithActions

        val buttons = msg.actionButtons
        assert(buttons != null)
        assert(buttons?.size == 3)
        assert(buttons?.get(0)?.id == "valid1")
        assert(buttons?.get(0)?.label == "Valid 1")
        assert(buttons?.get(1)?.id == "valid2")
        assert(buttons?.get(1)?.label == "Valid 2")
        assert(buttons?.get(2)?.id == "valid3")
        assert(buttons?.get(2)?.label == "Valid 3")
    }

    @Test
    fun `webUrl returns Uri when web_url is an https URL`() {
        val mockUri = mockk<Uri>(relaxed = true)
        every { mockUri.scheme } returns "https"
        every { Uri.parse("https://example.com") } returns mockUri

        val msg = mockk<RemoteMessage>()
        every { msg.data } returns stubMessage.toMutableMap().apply {
            put(KlaviyoNotification.WEB_URL_KEY, "https://example.com")
        }

        val webUrl = msg.webUrl
        assert(webUrl != null)
        verify { Uri.parse("https://example.com") }
    }

    @Test
    fun `webUrl returns Uri when web_url is an http URL`() {
        val mockUri = mockk<Uri>(relaxed = true)
        every { mockUri.scheme } returns "http"
        every { Uri.parse("http://example.com") } returns mockUri

        val msg = mockk<RemoteMessage>()
        every { msg.data } returns stubMessage.toMutableMap().apply {
            put(KlaviyoNotification.WEB_URL_KEY, "http://example.com")
        }

        assert(msg.webUrl != null)
    }

    @Test
    fun `webUrl returns null when web_url is missing`() {
        val msg = mockk<RemoteMessage>()
        every { msg.data } returns stubMessage

        assert(msg.webUrl == null)
    }

    @Test
    fun `webUrl returns null when web_url is blank`() {
        val msg = mockk<RemoteMessage>()
        every { msg.data } returns stubMessage.toMutableMap().apply {
            put(KlaviyoNotification.WEB_URL_KEY, "")
        }

        assert(msg.webUrl == null)
    }

    @Test
    fun `webUrl returns null when web_url has a blocked scheme`() {
        val mockUri = mockk<Uri>(relaxed = true)
        every { mockUri.scheme } returns "javascript"
        every { Uri.parse("javascript:alert(1)") } returns mockUri

        val msg = mockk<RemoteMessage>()
        every { msg.data } returns stubMessage.toMutableMap().apply {
            put(KlaviyoNotification.WEB_URL_KEY, "javascript:alert(1)")
        }

        assert(msg.webUrl == null)
    }

    @Test
    fun `webUrl returns url when web_url has an allowlisted communication scheme`() {
        val schemes = listOf(
            "mailto" to "mailto:user@example.com",
            "tel" to "tel:+15555550100",
            "sms" to "sms:+15555550100",
            "smsto" to "smsto:+15555550100"
        )

        for ((scheme, url) in schemes) {
            val mockUri = mockk<Uri>(relaxed = true)
            every { mockUri.scheme } returns scheme
            every { Uri.parse(url) } returns mockUri

            val msg = mockk<RemoteMessage>()
            every { msg.data } returns stubMessage.toMutableMap().apply {
                put(KlaviyoNotification.WEB_URL_KEY, url)
            }

            assert(msg.webUrl == url) {
                "Expected webUrl to return '$url' for scheme $scheme"
            }
        }
    }

    @Test
    fun `webUrl returns parsed URL even when url field is also present`() {
        val mockUri = mockk<Uri>(relaxed = true)
        every { mockUri.scheme } returns "https"
        every { Uri.parse("https://example.com") } returns mockUri

        val msg = mockk<RemoteMessage>()
        every { msg.data } returns stubMessage.toMutableMap().apply {
            put(KlaviyoNotification.WEB_URL_KEY, "https://example.com")
            put(KlaviyoNotification.URL_KEY, "myapp://home")
        }

        assert(msg.webUrl != null)
    }

    @Test
    fun `actionButtons parses open_url variant with url`() {
        val mockUri = mockk<Uri>(relaxed = true)
        every { mockUri.scheme } returns "https"
        every { Uri.parse("https://example.com") } returns mockUri

        val actionButtonsData = listOf(
            mapOf(
                "id" to "open.url",
                "label" to "Open Website",
                "action" to "open_url",
                "url" to "https://example.com"
            )
        )
        val messageWithActions = stubMessage.toMutableMap().apply {
            put(ACTION_BUTTONS_KEY, JSONArray(actionButtonsData).toString())
        }

        val msg = mockk<RemoteMessage>()
        every { msg.data } returns messageWithActions

        val buttons = msg.actionButtons
        assert(buttons != null)
        assert(buttons?.size == 1)

        val button = buttons?.get(0)
        assert(button is ActionButton.OpenUrl)
        assert(button?.id == "open.url")
        assert(button?.label == "Open Website")
        assert((button as? ActionButton.OpenUrl)?.url == "https://example.com")
    }

    @Test
    fun `actionButtons skips open_url with blocked scheme`() {
        val mockUri = mockk<Uri>(relaxed = true)
        every { mockUri.scheme } returns "intent"
        every { Uri.parse("intent://evil") } returns mockUri

        val actionButtonsData = listOf(
            mapOf(
                "id" to "open.url",
                "label" to "Open Website",
                "action" to "open_url",
                "url" to "intent://evil"
            )
        )
        val messageWithActions = stubMessage.toMutableMap().apply {
            put(ACTION_BUTTONS_KEY, JSONArray(actionButtonsData).toString())
        }

        val msg = mockk<RemoteMessage>()
        every { msg.data } returns messageWithActions

        assert(msg.actionButtons == null)
    }

    @Test
    fun `actionButtons accepts open_url with allowlisted communication schemes`() {
        val schemes = listOf(
            "mailto" to "mailto:user@example.com",
            "tel" to "tel:+15555550100",
            "sms" to "sms:+15555550100",
            "smsto" to "smsto:+15555550100"
        )

        for ((scheme, url) in schemes) {
            val mockUri = mockk<Uri>(relaxed = true)
            every { mockUri.scheme } returns scheme
            every { Uri.parse(url) } returns mockUri

            val actionButtonsData = listOf(
                mapOf(
                    "id" to "comms.button",
                    "label" to "Contact",
                    "action" to "open_url",
                    "url" to url
                )
            )
            val messageWithActions = stubMessage.toMutableMap().apply {
                put(ACTION_BUTTONS_KEY, JSONArray(actionButtonsData).toString())
            }

            val msg = mockk<RemoteMessage>()
            every { msg.data } returns messageWithActions

            val buttons = msg.actionButtons
            assert(buttons != null) { "Expected button for scheme $scheme to be accepted" }
            assert(buttons?.size == 1) { "Expected 1 button for scheme $scheme" }
            assert(buttons?.get(0) is ActionButton.OpenUrl) {
                "Expected OpenUrl button for scheme $scheme"
            }
            assert((buttons?.get(0) as? ActionButton.OpenUrl)?.url == url) {
                "Expected url $url for scheme $scheme"
            }
        }
    }

    @Test
    fun `actionButtons skips open_url with missing url`() {
        val actionButtonsData = listOf(
            mapOf(
                "id" to "open.url",
                "label" to "Open Website",
                "action" to "open_url"
            )
        )
        val messageWithActions = stubMessage.toMutableMap().apply {
            put(ACTION_BUTTONS_KEY, JSONArray(actionButtonsData).toString())
        }

        val msg = mockk<RemoteMessage>()
        every { msg.data } returns messageWithActions

        assert(msg.actionButtons == null)
    }

    @Test
    fun `actionButtons skips open_url with blank url`() {
        val actionButtonsJson = JSONArray().put(
            JSONObject()
                .put("id", "open.url")
                .put("label", "Open Website")
                .put("action", "open_url")
                .put("url", JSONObject.NULL)
        ).toString()

        val messageWithActions = stubMessage.toMutableMap().apply {
            put(ACTION_BUTTONS_KEY, actionButtonsJson)
        }

        val msg = mockk<RemoteMessage>()
        every { msg.data } returns messageWithActions

        assert(msg.actionButtons == null)
    }

    /**
     * Build a carousel payload map with [cardCount] plain `open_app` cards, each with its own
     * image URL. Tests mutate individual cards through [cardJson] when they need an edge case.
     */
    private fun carouselPayload(cardCount: Int): MutableMap<String, String> =
        stubMessage.toMutableMap().apply {
            put(CAROUSEL_CARDS_KEY, JSONArray((1..cardCount).map { cardJson(it) }).toString())
        }

    /**
     * A single valid `open_app` card JSON object, positioned at [position] for readability only —
     * the parser never reads a `position` key.
     */
    private fun cardJson(position: Int, action: String = "open_app", url: String? = null) =
        mutableMapOf<String, Any?>(
            "image_url" to "https://cdn.example.com/card-$position.png",
            "title" to "Card $position title",
            "description" to "Card $position description",
            "action" to action
        ).apply { url?.let { put("url", it) } }

    /** Wrap [cards] into a payload map with a real card list. */
    private fun payloadOf(vararg cards: Map<String, Any?>): MutableMap<String, String> =
        stubMessage.toMutableMap().apply {
            put(CAROUSEL_CARDS_KEY, JSONArray(cards.toList()).toString())
        }

    private fun messageWith(vararg cards: Map<String, Any?>): RemoteMessage {
        val payload = payloadOf(*cards)
        return mockk<RemoteMessage>().apply { every { data } returns payload }
    }

    /**
     * Stub [Uri.parse] for any string, deriving the scheme from the string's prefix the way
     * `android.net.Uri` would. Carousel card actions call `toUri()` on their `url`, and the parser
     * reads only [Uri.getScheme].
     */
    private fun stubUriSchemes() {
        every { Uri.parse(any()) } answers {
            val raw = firstArg<String>()
            val scheme = raw.substringBefore(':', missingDelimiterValue = "")
            mockk<Uri>(relaxed = true).apply { every { getScheme() } returns scheme }
        }
    }

    @Test
    fun `carouselCards parses valid 2 and 5 card payloads`() {
        for (count in listOf(2, 5)) {
            val msg = messageWith(*Array(count) { cardJson(it + 1) })

            val cards = msg.carouselCards

            assert(cards != null) { "Expected $count cards to parse" }
            assert(cards?.size == count)
        }
    }

    @Test
    fun `carouselCards maps card fields and positions`() {
        val msg = messageWith(cardJson(1), cardJson(2))

        val first = msg.carouselCards?.first()

        assert(first != null)
        assert(first?.position == 1)
        assert(first?.imageUrl.toString() == "https://cdn.example.com/card-1.png")
        assert(first?.title == "Card 1 title")
        assert(first?.description == "Card 1 description")
        assert(first?.action == CarouselCardAction.OpenApp)
    }

    @Test
    fun `carouselCards returns null for 6 cards`() {
        val msg = messageWith(*Array(6) { cardJson(it + 1) })

        assert(msg.carouselCards == null)
    }

    @Test
    fun `carouselCards returns null for a single card`() {
        val msg = messageWith(cardJson(1))

        assert(msg.carouselCards == null)
    }

    @Test
    fun `carouselCards returns null when the key is absent`() {
        val msg = mockk<RemoteMessage>()
        every { msg.data } returns stubMessage

        assert(msg.carouselCards == null)
    }

    @Test
    fun `carouselCards returns null for malformed JSON`() {
        val payload = stubMessage.toMutableMap().apply {
            put(CAROUSEL_CARDS_KEY, "[{\"image_url\":")
        }
        val msg = mockk<RemoteMessage>()
        every { msg.data } returns payload

        assert(msg.carouselCards == null)
    }

    @Test
    fun `carouselCards keeps original positions after dropping an invalid card`() {
        val missingAction = cardJson(2).apply { remove("action") }
        val msg = messageWith(cardJson(1), missingAction, cardJson(3))

        val cards = msg.carouselCards

        assert(cards?.size == 2)
        assert(cards?.map { it.position } == listOf(1, 3))
    }

    @Test
    fun `carouselCards drops a card with no action`() {
        val missingAction = cardJson(2).apply { remove("action") }
        val msg = messageWith(cardJson(1), missingAction, cardJson(3))

        assert(msg.carouselCards?.none { it.position == 2 } == true)
    }

    @Test
    fun `carouselCards drops open_app carrying a url`() {
        val msg = messageWith(
            cardJson(1),
            cardJson(2, action = "open_app", url = "https://example.com")
        )

        assert(msg.carouselCards == null)
    }

    @Test
    fun `carouselCards drops deep_link without a url`() {
        val msg = messageWith(
            cardJson(1),
            cardJson(2, action = "deep_link")
        )

        assert(msg.carouselCards == null)
    }

    @Test
    fun `carouselCards drops open_url with a disallowed scheme`() {
        every { Uri.parse("javascript:alert(1)") } returns mockk<Uri>(relaxed = true).apply {
            every { scheme } returns "javascript"
        }
        val msg = messageWith(
            cardJson(1),
            cardJson(2, action = "open_url", url = "javascript:alert(1)")
        )

        assert(msg.carouselCards == null)
    }

    @Test
    fun `carouselCards accepts deep_link and allowlisted open_url cards`() {
        stubUriSchemes()
        val msg = messageWith(
            cardJson(1, action = "deep_link", url = "klaviyotest://product/7"),
            cardJson(2, action = "open_url", url = "https://example.com")
        )

        val cards = msg.carouselCards

        assert(cards?.size == 2)
        assert(cards?.get(0)?.action is CarouselCardAction.DeepLink)
        assert(cards?.get(1)?.action is CarouselCardAction.OpenUrl)
    }

    @Test
    fun `carouselCards ignores a position key in the payload`() {
        val outOfOrder = cardJson(9).apply { put("position", 42) }
        val msg = messageWith(cardJson(1), outOfOrder)

        val cards = msg.carouselCards

        assert(cards?.size == 2)
        // Positions come from array order, not the payload's (spoofable) `position` key.
        assert(cards?.map { it.position } == listOf(1, 2))
    }

    @Test
    fun `carouselCards drops a card whose image_url is not http or https`() {
        val fileImage = cardJson(2).apply { put("image_url", "file:///data/local/card.png") }
        val ftpImage = cardJson(3).apply { put("image_url", "ftp://cdn.example.com/card.png") }
        val httpImage = cardJson(4).apply { put("image_url", "http://cdn.example.com/card.png") }
        val msg = messageWith(cardJson(1), fileImage, ftpImage, httpImage)

        val cards = msg.carouselCards

        assert(cards?.map { it.position } == listOf(1, 4))
    }

    @Test
    fun `carouselCards falls back when an image_url has no host`() {
        // java.net.URL parses `https:///card.png`, so the host check is what drops it; with one
        // valid card left the push renders as a standard notification.
        val noHost = cardJson(2).apply { put("image_url", "https:///card.png") }

        assert(messageWith(cardJson(1), noHost).carouselCards == null)
    }

    @Test
    fun `carouselCards drops a card with no image_url`() {
        val noImage = cardJson(2).apply { remove("image_url") }
        val msg = messageWith(cardJson(1), noImage, cardJson(3))

        val cards = msg.carouselCards

        assert(cards?.size == 2)
        assert(cards?.map { it.position } == listOf(1, 3))
    }

    @Test
    fun `appendActionButtonExtras for OpenUrl includes link and display name`() {
        val intent = mockk<Intent>(relaxed = true)
        val button = ActionButton.OpenUrl(
            id = "open.url",
            label = "Open Website",
            url = "https://example.com"
        )

        every { intent.putExtra(any<String>(), any<String>()) } returns intent

        intent.appendActionButtonExtras(button)

        verify { intent.putExtra("com.klaviyo.Button ID", "open.url") }
        verify { intent.putExtra("com.klaviyo.Button Label", "Open Website") }
        verify { intent.putExtra("com.klaviyo.Button Action", "Open URL") }
        verify { intent.putExtra("com.klaviyo.Button Link", "https://example.com") }
    }

    private fun textMessage(vararg extra: Pair<String, String>): RemoteMessage {
        val payload = mapOf(TITLE_KEY to "Fallback title", BODY_KEY to "Fallback body") + extra
        return mockk<RemoteMessage>().apply { every { data } returns payload }
    }

    @Test
    fun `carouselTitle and carouselBody read the carousel keys`() {
        val msg = textMessage(
            CAROUSEL_TITLE_PARAMETER to "Carousel title",
            CAROUSEL_BODY_PARAMETER to "Carousel body"
        )

        assertEquals("Carousel title", msg.carouselTitle)
        assertEquals("Carousel body", msg.carouselBody)
    }

    @Test
    fun `carouselTitle and carouselBody fall back to title and body when absent`() {
        val msg = textMessage()

        assertEquals("Fallback title", msg.carouselTitle)
        assertEquals("Fallback body", msg.carouselBody)
    }

    @Test
    fun `a blank carousel key falls back independently of the other`() {
        val msg = textMessage(
            CAROUSEL_TITLE_PARAMETER to " ",
            CAROUSEL_BODY_PARAMETER to "Carousel body"
        )

        assertEquals("Fallback title", msg.carouselTitle)
        assertEquals("Carousel body", msg.carouselBody)
    }
}
