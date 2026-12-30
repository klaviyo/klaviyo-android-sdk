package com.klaviyo.pushFcm

import android.app.Application
import com.klaviyo.analytics.Klaviyo
import com.klaviyo.analytics.networking.ApiClient
import com.klaviyo.analytics.state.SdkInitialization
import com.klaviyo.analytics.state.State
import com.klaviyo.core.Constants
import com.klaviyo.core.PushTokenFetcher
import com.klaviyo.core.Registry
import com.klaviyo.core.config.Config
import com.klaviyo.core.utils.AdvancedAPI
import com.klaviyo.fixtures.BaseTest
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(AdvancedAPI::class)
class KlaviyoPushTokenInitProviderTest : BaseTest() {

    @After
    override fun cleanup() {
        super.cleanup()
        Registry.unregister<ApiClient>()
        Registry.unregister<Config>()
        Registry.unregister<State>()
        Registry.unregister<PushTokenFetcher>()
        Registry.unregister<PushNotificationDispatcher>()
        Registry.unregister<PushTapDispatcher>()
    }

    @Test
    fun `onCreate registers the FCM-backed PushTokenFetcher`() {
        Registry.unregister<PushTokenFetcher>()
        assertNull(Registry.getOrNull<PushTokenFetcher>())

        val created = KlaviyoPushTokenInitProvider().onCreate()

        assertTrue(created)
        assertTrue(Registry.getOrNull<PushTokenFetcher>() is KlaviyoPushTokenFetcher)
    }

    @Test
    fun `onCreate registers the push notification dispatcher`() {
        Registry.unregister<PushNotificationDispatcher>()

        KlaviyoPushTokenInitProvider().onCreate()

        assertTrue(
            Registry.getOrNull<PushNotificationDispatcher>() is KlaviyoPushNotificationDispatcher
        )
    }

    @Test
    fun `onCreate registers the push tap dispatcher`() {
        Registry.unregister<PushTapDispatcher>()

        KlaviyoPushTokenInitProvider().onCreate()

        assertTrue(Registry.getOrNull<PushTapDispatcher>() is KlaviyoPushTapDispatcher)
    }

    @Test
    fun `the startup provider fetches the token once per successful initialization when opted in`() {
        KlaviyoPushTokenInitProvider().onCreate()
        KlaviyoPushTokenInitProvider().onCreate()
        val fetcher = registerMockPushTokenFetcher()
        every { mockConfig.hasManifestKey(Constants.AUTOMATIC_PUSH_TOKEN_FORWARDING) } returns true
        every { mockConfig.getManifestBoolean(Constants.AUTOMATIC_PUSH_TOKEN_FORWARDING, false) } returns true
        prepareInitialize()

        verify(exactly = 0) { fetcher.fetchAndSetPushToken(any()) }
        Klaviyo.initialize(API_KEY, mockContext)
        verify(exactly = 1) { fetcher.fetchAndSetPushToken(any()) }
        Klaviyo.initialize(API_KEY, mockContext)

        verify(exactly = 2) { fetcher.fetchAndSetPushToken(any()) }
    }

    @Test
    fun `automatic push open tracking alone does not enable token fetching at initialization`() {
        KlaviyoPushTokenInitProvider().onCreate()
        val fetcher = registerMockPushTokenFetcher()
        every { mockConfig.hasManifestKey(Constants.AUTOMATIC_PUSH_OPEN_TRACKING) } returns true
        every { mockConfig.getManifestBoolean(Constants.AUTOMATIC_PUSH_OPEN_TRACKING, false) } returns true
        prepareInitialize()

        Klaviyo.initialize(API_KEY, mockContext)

        verify(exactly = 0) { fetcher.fetchAndSetPushToken(any()) }
    }

    @Test
    fun `explicitly disabling token forwarding prevents the init-time fetch`() {
        KlaviyoPushTokenInitProvider().onCreate()
        val fetcher = registerMockPushTokenFetcher()
        every { mockConfig.hasManifestKey(Constants.AUTOMATIC_PUSH_TOKEN_FORWARDING) } returns true
        every { mockConfig.getManifestBoolean(Constants.AUTOMATIC_PUSH_TOKEN_FORWARDING, false) } returns false
        prepareInitialize()

        Klaviyo.initialize(API_KEY, mockContext)

        verify(exactly = 0) { fetcher.fetchAndSetPushToken(any()) }
    }

    @Test
    fun `init-time token fetch failure logs a warning and leaves the SDK initialized`() {
        KlaviyoPushTokenInitProvider().onCreate()
        val fetcher = registerMockPushTokenFetcher()
        val failure = IllegalStateException("fetch failed")
        every { fetcher.fetchAndSetPushToken(any()) } throws failure
        every { mockConfig.hasManifestKey(Constants.AUTOMATIC_PUSH_TOKEN_FORWARDING) } returns true
        every { mockConfig.getManifestBoolean(Constants.AUTOMATIC_PUSH_TOKEN_FORWARDING, false) } returns true
        prepareInitialize()

        Klaviyo.initialize(API_KEY, mockContext)

        verify(exactly = 1) { fetcher.fetchAndSetPushToken(any()) }
        verify { spyLog.warning(any(), failure) }
        assertTrue(SdkInitialization.shared.isInitialized)
    }

    @Test
    fun `initialization succeeds if automatic forwarding is enabled without a fetcher`() {
        KlaviyoPushTokenInitProvider().onCreate()
        Registry.unregister<PushTokenFetcher>()
        every { mockConfig.hasManifestKey(Constants.AUTOMATIC_PUSH_TOKEN_FORWARDING) } returns true
        every { mockConfig.getManifestBoolean(Constants.AUTOMATIC_PUSH_TOKEN_FORWARDING, false) } returns true
        prepareInitialize()

        Klaviyo.initialize(API_KEY, mockContext)

        assertTrue(SdkInitialization.shared.isInitialized)
        assertNull(Registry.getOrNull<PushTokenFetcher>())
    }

    private fun prepareInitialize() {
        val application = mockk<Application>(relaxed = true)
        every { mockContext.applicationContext } returns application
        val builder = mockk<Config.Builder>().apply {
            every { apiKey(any()) } returns this
            every { applicationContext(any()) } returns this
            every { build() } returns mockConfig
        }
        every { Registry.configBuilder } returns builder
        Registry.register<ApiClient>(mockk<ApiClient>(relaxed = true))
        Registry.register<State>(mockk<State>(relaxed = true))
    }
}
