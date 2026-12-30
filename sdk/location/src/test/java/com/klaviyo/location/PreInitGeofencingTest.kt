package com.klaviyo.location

import android.app.Application
import com.klaviyo.analytics.Klaviyo
import com.klaviyo.analytics.model.StateKey
import com.klaviyo.analytics.networking.ApiClient
import com.klaviyo.analytics.state.State
import com.klaviyo.core.Registry
import com.klaviyo.core.config.Config
import com.klaviyo.core.config.MissingAPIKey
import com.klaviyo.fixtures.BaseTest
import io.mockk.Runs
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test

internal class PreInitGeofencingTest : BaseTest() {
    private val locationManager = mockk<LocationManager>(relaxed = true)

    @Before
    override fun setup() {
        super.setup()
        val application = mockk<Application>(relaxed = true)
        every { mockContext.applicationContext } returns application
        val builder = mockk<Config.Builder>().apply {
            every { apiKey(any()) } answers {
                if (firstArg<String>().isEmpty()) throw MissingAPIKey()
                this@apply
            }
            every { applicationContext(mockContext) } returns this
            every { build() } returns mockConfig
        }
        every { Registry.configBuilder } returns builder
        Registry.register<ApiClient>(mockk<ApiClient>(relaxed = true))
        Registry.register<LocationManager>(locationManager)
        LocationInitProvider().onCreate()
    }

    @After
    override fun cleanup() {
        Registry.unregister<State>()
        Registry.unregister<ApiClient>()
        Registry.unregister<Config>()
        Registry.unregister<GeofencingProvider>()
        Registry.unregister<LocationManager>()
        Registry.unregister<PermissionMonitor>()
        super.cleanup()
    }

    @Test
    fun `early registration starts once after successful initialization with the same saved key`() {
        spyDataStore.store(StateKey.API_KEY.name, API_KEY)

        Klaviyo.registerGeofencing()
        Klaviyo.registerGeofencing()
        verify(exactly = 0) { locationManager.startGeofenceMonitoring() }
        assertFalse(Registry.isRegistered<PermissionMonitor>())

        Klaviyo.initialize(API_KEY, mockContext)
        verify(exactly = 1) { locationManager.startGeofenceMonitoring() }

        Klaviyo.initialize(API_KEY, mockContext)
        Klaviyo.registerGeofencing()
        verify(exactly = 1) { locationManager.startGeofenceMonitoring() }
    }

    @Test
    fun `worker unregister cancels pending registration before initialization hands off`() {
        Klaviyo.registerGeofencing()
        val unregisterOnUi = postFromWorker { Klaviyo.unregisterGeofencing() }
        Klaviyo.initialize(API_KEY, mockContext)
        unregisterOnUi()

        verify(exactly = 0) { locationManager.startGeofenceMonitoring() }
        verify(exactly = 0) { locationManager.stopGeofenceMonitoring() }
    }

    @Test
    fun `rejected initialization does not consume pending registration`() {
        Klaviyo.registerGeofencing()
        Klaviyo.initialize("", mockContext)
        verify(exactly = 0) { locationManager.startGeofenceMonitoring() }

        Klaviyo.initialize(API_KEY, mockContext)
        verify(exactly = 1) { locationManager.startGeofenceMonitoring() }
    }

    @Test
    fun `main thread unregister cancels earlier worker register before its handoff`() {
        val registerOnUi = postFromWorker { Klaviyo.registerGeofencing() }
        Klaviyo.unregisterGeofencing()
        Klaviyo.initialize(API_KEY, mockContext)
        registerOnUi()

        verify(exactly = 0) { locationManager.startGeofenceMonitoring() }
        verify(exactly = 0) { locationManager.stopGeofenceMonitoring() }
    }

    @Test
    fun `main thread register supersedes earlier worker unregister before its handoff`() {
        Klaviyo.initialize(API_KEY, mockContext)
        Klaviyo.registerGeofencing()

        val unregisterOnUi = postFromWorker { Klaviyo.unregisterGeofencing() }
        Klaviyo.registerGeofencing()
        unregisterOnUi()

        verify(exactly = 1) { locationManager.startGeofenceMonitoring() }
        verify(exactly = 0) { locationManager.stopGeofenceMonitoring() }
    }

    private fun postFromWorker(request: () -> Unit): () -> Unit {
        val work = slot<() -> Unit>()
        every { mockThreadHelper.runOnUiThread(capture(work)) } just Runs
        request()
        every { mockThreadHelper.runOnUiThread(any()) } answers { firstArg<() -> Unit>().invoke() }
        return work.captured
    }
}
