package com.klaviyo.pushFcm

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import com.klaviyo.analytics.Klaviyo
import com.klaviyo.analytics.linking.DeepLinking
import com.klaviyo.analytics.model.StateKey
import com.klaviyo.analytics.state.State
import com.klaviyo.core.Constants
import com.klaviyo.core.Constants.PACKAGE_PREFIX
import com.klaviyo.core.Constants.TRACKING_PARAMETER
import com.klaviyo.core.MissingConfig
import com.klaviyo.core.PushTapDestination
import com.klaviyo.core.Registry
import com.klaviyo.core.config.Config
import com.klaviyo.core.utils.AdvancedAPI
import com.klaviyo.fixtures.BaseTest
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkObject
import io.mockk.unmockkStatic
import io.mockk.verify
import io.mockk.verifyOrder
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

class KlaviyoTrampolineActivityTest : BaseTest() {

    private val mockBrowserIntent = mockk<Intent>(relaxed = true)
    private val mockDeepLinkIntent = mockk<Intent>(relaxed = true)
    private val mockLaunchIntent = mockk<Intent>(relaxed = true)
    private val trampolineContextPackageManager = mockk<PackageManager>(relaxed = true)
    private val mockAppContext = mockk<Context>(relaxed = true)
    private val mockTrampolineContext = mockk<Context>(relaxed = true).apply {
        every { packageManager } returns trampolineContextPackageManager
        every { startActivity(any()) } returns Unit
        every { applicationContext } returns mockAppContext
    }

    @Before
    override fun setup() {
        super.setup()
        // mockkStatic must precede mockkObject so @JvmStatic methods like
        // Klaviyo.handlePush get intercepted, not dispatched to the real impl.
        mockkStatic(Klaviyo::class)
        mockkObject(Klaviyo)
        mockkObject(DeepLinking)
        mockkStatic(Uri::class)
        every { Uri.parse(any()) } returns mockk(relaxed = true)
        every { Klaviyo.handlePush(any()) } returns Klaviyo
        every { Klaviyo.initialize(any(), any()) } returns Klaviyo
        every { Klaviyo.registerForLifecycleCallbacks(any()) } returns Klaviyo
        every { DeepLinking.makeExternalIntent(any()) } returns mockBrowserIntent
        every { DeepLinking.makeDeepLinkIntent(any(), any(), any()) } returns mockDeepLinkIntent
        every { DeepLinking.makeLaunchIntent(any(), any()) } returns mockLaunchIntent
        // Make intents appear resolvable so startActivityIfResolved actually dispatches to
        // context.startActivity (vs logging an error). Override per-test for the unresolvable case.
        every { mockBrowserIntent.resolveActivity(any()) } returns mockk()
        every { mockDeepLinkIntent.resolveActivity(any()) } returns mockk()
        every { mockLaunchIntent.resolveActivity(any()) } returns mockk()
    }

    @OptIn(AdvancedAPI::class)
    @After
    override fun cleanup() {
        Registry.unregister<State>()
        Registry.unregister<Config>()
        Registry.unregister<PushTapDispatcher>()
        unmockkStatic(Uri::class)
        unmockkObject(DeepLinking)
        unmockkObject(Klaviyo)
        unmockkStatic(Klaviyo::class)
        super.cleanup()
    }

    /**
     * Build a mock Intent that looks like a Klaviyo notification tap intent.
     * Has `com.klaviyo._k` extra so `isKlaviyoNotificationIntent` returns true.
     */
    private fun klaviyoIntent(): Intent = mockk(relaxed = true) {
        every { getStringExtra(PACKAGE_PREFIX + TRACKING_PARAMETER) } returns "tracking-id"
        every { getStringExtra(Constants.BROWSER_URL_EXTRA) } returns null
        every { data } returns null
    }

    @Test
    fun `handleTrampolineIntent calls handlePush and launches browser intent`() {
        val intent = klaviyoIntent()
        every {
            intent.getStringExtra(Constants.BROWSER_URL_EXTRA)
        } returns "https://example.com"
        val parsedUri = mockk<Uri>(relaxed = true)
        every { Uri.parse("https://example.com") } returns parsedUri

        KlaviyoTrampolineActivity.handleTrampolineIntent(intent, mockTrampolineContext)

        verify { Klaviyo.handlePush(intent) }
        // Assert the exact URL from the extra round-trips through Uri.parse and into
        // makeExternalIntent — catches regressions where a string is mangled, swallowed,
        // or replaced silently with something else.
        verify { DeepLinking.makeExternalIntent(parsedUri) }
        verify { mockTrampolineContext.startActivity(mockBrowserIntent) }
    }

    @Test
    fun `handleTrampolineIntent opens the browser URL as left by handlePush`() {
        val intent = klaviyoIntent()
        var browserUrl = "https://example.com/p?klaviyo-forms-preview=fixture-token"
        every { intent.getStringExtra(Constants.BROWSER_URL_EXTRA) } answers { browserUrl }
        every { Klaviyo.handlePush(intent) } answers {
            browserUrl = "https://example.com/p"
            Klaviyo
        }
        val parsedUri = mockk<Uri>(relaxed = true)
        every { Uri.parse("https://example.com/p") } returns parsedUri

        KlaviyoTrampolineActivity.handleTrampolineIntent(intent, mockTrampolineContext)

        verify { DeepLinking.makeExternalIntent(parsedUri) }
    }

    @Test
    fun `handleTrampolineIntent with no deep link launches the host app`() {
        val intent = klaviyoIntent() // no browser extra, no deep link data

        KlaviyoTrampolineActivity.handleTrampolineIntent(intent, mockTrampolineContext)

        verify { Klaviyo.handlePush(intent) }
        verify(exactly = 0) { DeepLinking.makeExternalIntent(any()) }
        verify(exactly = 0) { DeepLinking.makeDeepLinkIntent(any(), any(), any()) }
        verify { DeepLinking.makeLaunchIntent(mockTrampolineContext, any()) }
        verify { mockTrampolineContext.startActivity(mockLaunchIntent) }
    }

    @Test
    fun `handleTrampolineIntent with no launch intent warns and starts nothing`() {
        val intent = klaviyoIntent() // no browser extra, no deep link data
        // Host app has no launcher activity → makeLaunchIntent yields null.
        every { DeepLinking.makeLaunchIntent(any(), any()) } returns null

        KlaviyoTrampolineActivity.handleTrampolineIntent(intent, mockTrampolineContext)

        verify { Klaviyo.handlePush(intent) }
        verify(exactly = 0) { mockTrampolineContext.startActivity(any()) }
        // Mirrors the non-trampoline diagnostic so a missing launcher is still debuggable.
        verify { spyLog.warning(any(), null) }
    }

    @Test
    fun `handleTrampolineIntent with a resolvable deep link dispatches ACTION_VIEW into host`() {
        val intent = klaviyoIntent()
        val deepLink = mockk<Uri>(relaxed = true)
        every { intent.data } returns deepLink
        KlaviyoTrampolineActivity.handleTrampolineIntent(intent, mockTrampolineContext)

        verify { Klaviyo.handlePush(intent) }
        verify { DeepLinking.makeDeepLinkIntent(deepLink, mockTrampolineContext, intent) }
        verify { mockTrampolineContext.startActivity(mockDeepLinkIntent) }
        verify(exactly = 0) { DeepLinking.makeLaunchIntent(any(), any()) }
    }

    @Test
    fun `handleTrampolineIntent dispatches ACTION_VIEW even when a handler is registered`() {
        val intent = klaviyoIntent()
        val deepLink = mockk<Uri>(relaxed = true)
        every { intent.data } returns deepLink
        every { DeepLinking.isHandlerRegistered } returns true

        KlaviyoTrampolineActivity.handleTrampolineIntent(intent, mockTrampolineContext)

        // The link reaches the host on this intent, so the handler is not invoked here.
        verify { Klaviyo.handlePush(intent) }
        verify(exactly = 0) { DeepLinking.handleDeepLink(any()) }
        verify { DeepLinking.makeDeepLinkIntent(deepLink, mockTrampolineContext, intent) }
        verify { mockTrampolineContext.startActivity(mockDeepLinkIntent) }
    }

    @Test
    fun `handleTrampolineIntent with unresolvable deep link falls back to launcher`() {
        val intent = klaviyoIntent()
        val deepLink = mockk<Uri>(relaxed = true)
        every { intent.data } returns deepLink
        // Deep link target cannot be resolved → fall back to the launcher.
        every { mockDeepLinkIntent.resolveActivity(any()) } returns null

        KlaviyoTrampolineActivity.handleTrampolineIntent(intent, mockTrampolineContext)

        verify { DeepLinking.makeDeepLinkIntent(deepLink, mockTrampolineContext, intent) }
        verify { DeepLinking.makeLaunchIntent(mockTrampolineContext, any()) }
        verify { mockTrampolineContext.startActivity(mockLaunchIntent) }
        verify(exactly = 0) { mockTrampolineContext.startActivity(mockDeepLinkIntent) }
        // Degraded-but-handled (fell back to launcher) → WARNING, not ERROR.
        verify { spyLog.warning(any(), null) }
    }

    @Test
    fun `handleTrampolineIntent leaves an unresolvable deep link off the launcher intent data`() {
        val intent = klaviyoIntent()
        val deepLink = mockk<Uri>(relaxed = true)
        every { intent.data } returns deepLink
        every { mockDeepLinkIntent.resolveActivity(any()) } returns null

        KlaviyoTrampolineActivity.handleTrampolineIntent(intent, mockTrampolineContext)

        // AOSP stops treating a MAIN/LAUNCHER intent as a main intent once it carries data, and
        // under CLEAR_TOP it would become the task's persisted base intent. The URL reaches the
        // host on the payload extras instead, which makeLaunchIntent copies.
        verify(exactly = 0) { mockLaunchIntent.data = any() }
        verify { DeepLinking.makeLaunchIntent(mockTrampolineContext, intent.extras) }
        verify { mockTrampolineContext.startActivity(mockLaunchIntent) }
    }

    /**
     * Stand-in for the extras the trampoline copies from the tap onto the host launch intent
     * (`DeepLinking.makeLaunchIntent` does `putExtras`). Real [Intent]s are unavailable in JVM unit
     * tests, so both ends read from the same string map and the trampoline's own `removeExtra`
     * mutates it.
     */
    private fun tapAndLaunchHost(tapExtras: Map<String, String>): Intent {
        val extras = tapExtras.toMutableMap()
        val tap = mockk<Intent>(relaxed = true) {
            every { data } returns null
            every { getStringExtra(any()) } answers { extras[firstArg()] }
        }
        val host = mockk<Intent>(relaxed = true) {
            every { data } returns null
            every { getStringExtra(any()) } answers { extras[firstArg()] }
            every { removeExtra(any()) } answers { extras.remove(firstArg<String>()); this@mockk }
        }
        every { DeepLinking.makeLaunchIntent(any(), any()) } returns host
        every { host.resolveActivity(any()) } returns mockk()

        KlaviyoTrampolineActivity.handleTrampolineIntent(tap, mockTrampolineContext)

        verify { mockTrampolineContext.startActivity(host) }
        return host
    }

    @Test
    fun `an open app card tap reaches the host with no deep link but its payload url intact`() {
        // Top-level url plus a linkless card: the host is launched plainly, and the accessor must
        // not hand it the notification-level url the user did not tap.
        val host = tapAndLaunchHost(
            mapOf(
                PACKAGE_PREFIX + TRACKING_PARAMETER to "tracking-id",
                PACKAGE_PREFIX + "url" to "klaviyotest://fallback",
                Constants.CAROUSEL_CARD_NO_LINK_EXTRA to "true"
            )
        )

        assertNull(Klaviyo.getKlaviyoDeepLink(host))
        // The payload property is still on the intent for $opened_push.
        assertEquals("klaviyotest://fallback", host.getStringExtra(PACKAGE_PREFIX + "url"))
    }

    @Test
    fun `a standard tap reaches the host with its notification-level deep link`() {
        val host = tapAndLaunchHost(
            mapOf(
                PACKAGE_PREFIX + TRACKING_PARAMETER to "tracking-id",
                PACKAGE_PREFIX + "url" to "klaviyotest://fallback"
            )
        )

        assertNotNull(Klaviyo.getKlaviyoDeepLink(host))
    }

    @Test
    fun `handleTrampolineIntent strips the suppression flag from the deep link intent`() {
        val intent = klaviyoIntent()
        every { intent.data } returns mockk<Uri>(relaxed = true)

        KlaviyoTrampolineActivity.handleTrampolineIntent(intent, mockTrampolineContext)

        // Both destinations copy this intent's extras. If the flag survived, the host's own
        // handlePush would silently stop invoking their registered handler.
        verify { mockDeepLinkIntent.removeExtra(Constants.SUPPRESS_DEEP_LINK_HANDLER_EXTRA) }
    }

    @Test
    fun `handleTrampolineIntent strips the suppression flag from the launcher intent`() {
        val intent = klaviyoIntent()

        KlaviyoTrampolineActivity.handleTrampolineIntent(intent, mockTrampolineContext)

        verify { mockLaunchIntent.removeExtra(Constants.SUPPRESS_DEEP_LINK_HANDLER_EXTRA) }
    }

    @Test
    fun `handleTrampolineIntent ignores non-Klaviyo intent`() {
        val intent = mockk<Intent>(relaxed = true)
        every { intent.getStringExtra(any()) } returns null

        KlaviyoTrampolineActivity.handleTrampolineIntent(intent, mockTrampolineContext)

        verify(exactly = 0) { Klaviyo.handlePush(any()) }
        verify(exactly = 0) { DeepLinking.makeExternalIntent(any()) }
        verify(exactly = 0) { mockTrampolineContext.startActivity(any()) }
        verify { spyLog.warning(any(), null) }
    }

    @Test
    fun `handleTrampolineIntent ignores null intent`() {
        KlaviyoTrampolineActivity.handleTrampolineIntent(null, mockTrampolineContext)

        verify(exactly = 0) { Klaviyo.handlePush(any()) }
        verify(exactly = 0) { DeepLinking.makeExternalIntent(any()) }
        verify(exactly = 0) { mockTrampolineContext.startActivity(any()) }
        verify { spyLog.warning(any(), null) }
    }

    @Test
    fun `handleTrampolineIntent dispatches non-web scheme URL via makeExternalIntent`() {
        val intent = klaviyoIntent()
        every {
            intent.getStringExtra(Constants.BROWSER_URL_EXTRA)
        } returns "mailto:user@example.com"
        val parsedUri = mockk<Uri>(relaxed = true)
        every { Uri.parse("mailto:user@example.com") } returns parsedUri

        KlaviyoTrampolineActivity.handleTrampolineIntent(intent, mockTrampolineContext)

        verify { Klaviyo.handlePush(intent) }
        verify { DeepLinking.makeExternalIntent(parsedUri) }
        verify { mockTrampolineContext.startActivity(mockBrowserIntent) }
    }

    @Test
    fun `handleTrampolineIntent initializes from the persisted API key before handling the push`() {
        val intent = klaviyoIntent()
        spyDataStore.store(StateKey.API_KEY.name, API_KEY)

        KlaviyoTrampolineActivity.handleTrampolineIntent(intent, mockTrampolineContext)

        verifyOrder {
            Klaviyo.registerForLifecycleCallbacks(mockAppContext)
            Klaviyo.initialize(API_KEY, mockAppContext)
            Klaviyo.handlePush(intent)
        }
    }

    @Test
    fun `handleTrampolineIntent without a persisted API key leaves the open queued`() {
        val intent = klaviyoIntent()

        KlaviyoTrampolineActivity.handleTrampolineIntent(intent, mockTrampolineContext)

        verify(exactly = 0) { Klaviyo.initialize(any(), any()) }
        verify { Klaviyo.handlePush(intent) }
        verify { mockTrampolineContext.startActivity(mockLaunchIntent) }
    }

    @Test
    fun `handleTrampolineIntent ignores a blank persisted API key`() {
        val intent = klaviyoIntent()
        spyDataStore.store(StateKey.API_KEY.name, " ")

        KlaviyoTrampolineActivity.handleTrampolineIntent(intent, mockTrampolineContext)

        verify(exactly = 0) { Klaviyo.initialize(any(), any()) }
        verify { Klaviyo.handlePush(intent) }
    }

    @Test
    fun `handleTrampolineIntent does not reinitialize when Klaviyo is already initialized`() {
        val intent = klaviyoIntent()
        spyDataStore.store(StateKey.API_KEY.name, API_KEY)
        Registry.register<State>(mockk<State>(relaxed = true))

        KlaviyoTrampolineActivity.handleTrampolineIntent(intent, mockTrampolineContext)

        verify(exactly = 0) { Klaviyo.registerForLifecycleCallbacks(any()) }
        verify(exactly = 0) { Klaviyo.initialize(any(), any()) }
        verify { Klaviyo.handlePush(intent) }
    }

    @Test
    fun `handleTrampolineIntent reuses an existing partial config`() {
        val intent = klaviyoIntent()
        spyDataStore.store(StateKey.API_KEY.name, API_KEY)
        Registry.register<Config>(mockConfig)

        KlaviyoTrampolineActivity.handleTrampolineIntent(intent, mockTrampolineContext)

        verify(exactly = 0) { Klaviyo.registerForLifecycleCallbacks(any()) }
        verify { Klaviyo.initialize(API_KEY, mockAppContext) }
    }

    @Test
    fun `handleTrampolineIntent does not initialize for a non-Klaviyo intent`() {
        val intent = mockk<Intent>(relaxed = true)
        every { intent.getStringExtra(any()) } returns null
        spyDataStore.store(StateKey.API_KEY.name, API_KEY)

        KlaviyoTrampolineActivity.handleTrampolineIntent(intent, mockTrampolineContext)

        verify(exactly = 0) { Klaviyo.registerForLifecycleCallbacks(any()) }
        verify(exactly = 0) { Klaviyo.initialize(any(), any()) }
    }

    @Test
    fun `handleTrampolineIntent still handles and dispatches the push when initialization fails`() {
        val intent = klaviyoIntent()
        every {
            intent.getStringExtra(Constants.BROWSER_URL_EXTRA)
        } returns "https://example.com"
        every { spyDataStore.fetch(StateKey.API_KEY.name) } throws MissingConfig()

        KlaviyoTrampolineActivity.handleTrampolineIntent(intent, mockTrampolineContext)

        verify(exactly = 0) { Klaviyo.initialize(any(), any()) }
        verify { Klaviyo.handlePush(intent) }
        verify { mockTrampolineContext.startActivity(mockBrowserIntent) }
        verify { spyLog.error(any(), any<Throwable>()) }
    }

    @OptIn(AdvancedAPI::class)
    private fun observePushTaps(): PushTapObserver =
        mockk<PushTapObserver>(relaxed = true).also { observer ->
            KlaviyoPushTapDispatcher().also {
                Registry.register<PushTapDispatcher>(it)
                it.onPushTap(observer)
            }
        }

    @OptIn(AdvancedAPI::class)
    @Test
    fun `handleTrampolineIntent dispatches an external tap before opening the browser`() {
        val observer = observePushTaps()
        val intent = klaviyoIntent()
        every { intent.getStringExtra(Constants.BROWSER_URL_EXTRA) } returns "https://example.com"

        KlaviyoTrampolineActivity.handleTrampolineIntent(intent, mockTrampolineContext)

        verifyOrder {
            Klaviyo.handlePush(intent)
            observer.onPushTap(intent, PushTapDestination.External("https://example.com"))
            mockTrampolineContext.startActivity(mockBrowserIntent)
        }
    }

    @OptIn(AdvancedAPI::class)
    @Test
    fun `handleTrampolineIntent dispatches a deep link tap before launching the host`() {
        val observer = observePushTaps()
        val deepLink = mockk<Uri>(relaxed = true)
        val intent = klaviyoIntent()
        every { intent.data } returns deepLink

        KlaviyoTrampolineActivity.handleTrampolineIntent(intent, mockTrampolineContext)

        verifyOrder {
            Klaviyo.handlePush(intent)
            observer.onPushTap(intent, PushTapDestination.DeepLink(deepLink))
            mockTrampolineContext.startActivity(mockDeepLinkIntent)
        }
    }

    @OptIn(AdvancedAPI::class)
    @Test
    fun `handleTrampolineIntent dispatches an open app tap before launching the host`() {
        val observer = observePushTaps()
        val intent = klaviyoIntent()

        KlaviyoTrampolineActivity.handleTrampolineIntent(intent, mockTrampolineContext)

        verifyOrder {
            Klaviyo.handlePush(intent)
            observer.onPushTap(intent, PushTapDestination.OpenApp)
            mockTrampolineContext.startActivity(mockLaunchIntent)
        }
    }

    @OptIn(AdvancedAPI::class)
    @Test
    fun `handleTrampolineIntent does not dispatch a non-Klaviyo intent`() {
        val observer = observePushTaps()
        val intent = mockk<Intent>(relaxed = true)
        every { intent.getStringExtra(any()) } returns null

        KlaviyoTrampolineActivity.handleTrampolineIntent(intent, mockTrampolineContext)

        verify(exactly = 0) { observer.onPushTap(any(), any()) }
    }

    @OptIn(AdvancedAPI::class)
    @Test
    fun `handleTrampolineIntent still dispatches the destination when an observer throws`() {
        val observer = observePushTaps()
        every { observer.onPushTap(any(), any()) } throws IllegalStateException("boom")
        val intent = klaviyoIntent()
        every { intent.getStringExtra(Constants.BROWSER_URL_EXTRA) } returns "https://example.com"

        KlaviyoTrampolineActivity.handleTrampolineIntent(intent, mockTrampolineContext)

        verify { mockTrampolineContext.startActivity(mockBrowserIntent) }
        verify { spyLog.error(any(), any<Throwable>()) }
    }

    @OptIn(AdvancedAPI::class)
    @Test
    fun `handleTrampolineIntent dispatches nothing without a push-fcm dispatcher`() {
        val observer = mockk<PushTapObserver>(relaxed = true)
        Registry.register<PushTapDispatcher>(
            object : PushTapDispatcher {
                override fun onPushTap(observer: PushTapObserver) = Unit
                override fun offPushTap(observer: PushTapObserver) = Unit
            }.also { it.onPushTap(observer) }
        )

        KlaviyoTrampolineActivity.handleTrampolineIntent(klaviyoIntent(), mockTrampolineContext)

        verify(exactly = 0) { observer.onPushTap(any(), any()) }
        verify { mockTrampolineContext.startActivity(mockLaunchIntent) }
    }
}
