package com.klaviyo.forms

import android.app.Application
import com.klaviyo.analytics.Klaviyo
import com.klaviyo.analytics.model.StateKey
import com.klaviyo.analytics.networking.ApiClient
import com.klaviyo.analytics.state.State
import com.klaviyo.core.Registry
import com.klaviyo.core.config.Config
import com.klaviyo.core.forms.FormsPreviewTokenSink
import com.klaviyo.fixtures.BaseTest
import com.klaviyo.forms.bridge.JsBridge
import com.klaviyo.forms.bridge.JsBridgeObserverCollection
import com.klaviyo.forms.bridge.NativeBridge
import com.klaviyo.forms.presentation.PresentationManager
import com.klaviyo.forms.preview.FormsPreviewTokenStore
import com.klaviyo.forms.webview.WebViewClient
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test

internal class FormsPreInitializationTest : BaseTest() {
    private val mockWebView = mockk<WebViewClient>(relaxed = true)

    @Before
    override fun setup() {
        super.setup()
        val application = mockk<Application>(relaxed = true)
        every { mockContext.applicationContext } returns application
        val builder = mockk<Config.Builder>()
        every { builder.apiKey(any()) } returns builder
        every { builder.applicationContext(any()) } returns builder
        every { builder.build() } returns mockConfig
        every { Registry.configBuilder } returns builder
        Registry.register<ApiClient>(mockk<ApiClient>(relaxed = true))
        Registry.register<WebViewClient>(mockWebView)
        Registry.register<PresentationManager>(mockk<PresentationManager>(relaxed = true))
        Registry.register<NativeBridge>(mockk<NativeBridge>(relaxed = true))
        Registry.register<JsBridge>(mockk<JsBridge>(relaxed = true))
        Registry.register<JsBridgeObserverCollection>(
            mockk<JsBridgeObserverCollection>(relaxed = true)
        )
        FormsInitProvider().onCreate()
    }

    @After
    override fun cleanup() {
        Registry.unregister<ApiClient>()
        Registry.unregister<Config>()
        Registry.unregister<FormsPreviewTokenSink>()
        Registry.unregister<FormsPreviewTokenStore>()
        Registry.unregister<FormsProvider>()
        Registry.unregister<InAppFormsConfig>()
        Registry.unregister<JsBridge>()
        Registry.unregister<JsBridgeObserverCollection>()
        Registry.unregister<NativeBridge>()
        Registry.unregister<PresentationManager>()
        Registry.unregister<State>()
        Registry.unregister<WebViewClient>()
        super.cleanup()
    }

    @Test
    fun `same-key initialization starts Forms once with the latest early config`() {
        spyDataStore.store(StateKey.API_KEY.name, API_KEY)
        Klaviyo.registerForInAppForms(InAppFormsConfig(20))
        val latest = InAppFormsConfig(60)
        Klaviyo.registerForInAppForms(latest)

        assertFalse(Registry.isRegistered<InAppFormsConfig>())
        verify(exactly = 0) { mockWebView.initializeWebView() }

        Klaviyo.initialize(API_KEY, mockContext)
        Klaviyo.initialize(API_KEY, mockContext)

        assertSame(latest, Registry.get<InAppFormsConfig>())
        verify(exactly = 1) { mockWebView.initializeWebView() }
    }

    @Test
    fun `unregister before initialization cancels the early Forms registration`() {
        Klaviyo.registerForLifecycleCallbacks(mockContext)
        Klaviyo.registerForInAppForms()
        Klaviyo.unregisterFromInAppForms()
        Klaviyo.initialize(API_KEY, mockContext)

        assertFalse(Registry.isRegistered<InAppFormsConfig>())
        verify(exactly = 0) {
            mockWebView.initializeWebView()
            mockWebView.destroyWebView()
        }

        Klaviyo.registerForInAppForms()

        verify(exactly = 1) { mockWebView.initializeWebView() }
    }
}
