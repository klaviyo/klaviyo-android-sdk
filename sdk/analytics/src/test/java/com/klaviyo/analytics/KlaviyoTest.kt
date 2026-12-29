package com.klaviyo.analytics

import android.app.Application
import android.content.Intent
import android.net.Uri
import com.klaviyo.analytics.Klaviyo.isKlaviyoUniversalTrackingIntent
import com.klaviyo.analytics.Klaviyo.isKlaviyoUniversalTrackingUri
import com.klaviyo.analytics.linking.DeepLinkHandler
import com.klaviyo.analytics.linking.DeepLinking
import com.klaviyo.analytics.model.Event
import com.klaviyo.analytics.model.EventKey
import com.klaviyo.analytics.model.EventMetric
import com.klaviyo.analytics.model.Profile
import com.klaviyo.analytics.model.ProfileKey
import com.klaviyo.analytics.model.Subscription
import com.klaviyo.analytics.networking.ApiClient
import com.klaviyo.analytics.networking.requests.ResolveDestinationResult
import com.klaviyo.analytics.state.KlaviyoState
import com.klaviyo.analytics.state.ProfileEventObserver
import com.klaviyo.analytics.state.State
import com.klaviyo.analytics.state.StateChange
import com.klaviyo.analytics.state.StateChangeObserver
import com.klaviyo.analytics.state.StateChangeObservers
import com.klaviyo.analytics.state.StateSideEffects
import com.klaviyo.core.Constants
import com.klaviyo.core.DeviceProperties
import com.klaviyo.core.PushTokenFetcher
import com.klaviyo.core.Registry
import com.klaviyo.core.auth.AuthTokenManager
import com.klaviyo.core.auth.AuthTokenProvider as CoreAuthTokenProvider
import com.klaviyo.core.config.AutomaticPushTokenForwarding
import com.klaviyo.core.config.Config
import com.klaviyo.core.config.MissingAPIKey
import com.klaviyo.fixtures.BaseTest
import com.klaviyo.fixtures.mockDeviceProperties
import com.klaviyo.fixtures.unmockDeviceProperties
import io.mockk.Runs
import io.mockk.clearMocks
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.spyk
import io.mockk.unmockkAll
import io.mockk.verify
import io.mockk.verifyAll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
internal class KlaviyoTest : BaseTest() {

    companion object {
        private const val JWT_A = "header.payload-a.signature"
        private const val OTHER_EMAIL = "other@domain.com"
        private const val TRACKING_URL = "https://trk.klaviyo.com/u/slug"

        private const val DESTINATION_URL = "https://www.klaviyo.com/some/path?query=param"

        private val mockTrackUri = mockk<Uri>().also {
            every { it.scheme } returns "https"
            every { it.path } returns "/u/slug"
            every { it.toString() } returns TRACKING_URL
        }

        private val mockDestinationUri = mockk<Uri>().also {
            every { it.scheme } returns "https"
            every { it.path } returns "/some/path"
            every { it.toString() } returns DESTINATION_URL
        }

        private val validHttpUri = mockk<Uri>().apply {
            every { scheme } returns "http"
            every { path } returns "/u/test"
        }

        private val invalidSchemeUri = mockk<Uri>().apply {
            every { scheme } returns "ftp"
            every { path } returns "/u/slug"
        }

        private val invalidPathUri = mockk<Uri>().apply {
            every { scheme } returns "https"
            every { path } returns "/other/path"
        }

        private val nullPathUri = mockk<Uri>().apply {
            every { scheme } returns "https"
            every { path } returns null
        }

        private val mockTrackingUriIntent = mockk<Intent>().apply {
            every { data } returns mockTrackUri
        }

        private val mockDestinationUriIntent = mockk<Intent>().apply {
            every { data } returns mockDestinationUri
        }

        private val mockNullDataIntent = mockk<Intent>().apply {
            every { data } returns null
        }
    }

    private val mockAuthTokenManager = mockk<AuthTokenManager>().apply {
        every { invalidate() } returns 1L
        every { setIdentified(any()) } just Runs
        coEvery { clearTokenState(any()) } returns Unit
        every { registerProvider(any()) } just Runs
        every { unregisterProvider() } just Runs
    }

    private val capturedProfile = slot<Profile>()
    private val mockApiClient: ApiClient = mockk<ApiClient>().apply {
        every { startService() } returns Unit
        every { onApiRequest(any(), any()) } returns Unit
        every { offApiRequest(any()) } returns Unit
        every { enqueueProfile(capture(capturedProfile)) } returns mockk(relaxed = true)
        every { enqueueEvent(any(), any()) } returns mockk(relaxed = true)
        every { enqueuePushToken(any(), any()) } returns mockk(relaxed = true)
        every { enqueueSubscription(any(), capture(capturedProfile)) } returns mockk(relaxed = true)
    }

    private val mockBuilder = mockk<Config.Builder>().apply {
        every { apiKey(any()) } returns this
        every { applicationContext(any()) } returns this
        every { build() } returns mockConfig
    }

    private val mockApplication = mockk<Application>().apply {
        every { mockContext.applicationContext } returns this
        every { unregisterActivityLifecycleCallbacks(any()) } returns Unit
        every { unregisterComponentCallbacks(any()) } returns Unit
        every { registerActivityLifecycleCallbacks(any()) } returns Unit
        every { registerComponentCallbacks(any()) } returns Unit
    }

    @Before
    override fun setup() {
        super.setup()

        // Set the Main dispatcher to use the test dispatcher
        Dispatchers.setMain(dispatcher)

        every { Registry.configBuilder } returns mockBuilder
        Registry.register<ApiClient>(mockApiClient)
        Registry.register<AuthTokenManager>(mockAuthTokenManager)
        mockDeviceProperties()
        mockkConstructor(StateSideEffects::class)
        mockkStatic(Uri::class)
        mockkObject(DeepLinking)

        Klaviyo.initialize(
            apiKey = API_KEY,
            applicationContext = mockContext
        )
    }

    @After
    override fun cleanup() {
        // Reset the Main dispatcher
        Dispatchers.resetMain()

        unmockkAll()
        Registry.unregister<DeepLinkHandler>()
        Registry.unregister<Config>()
        Registry.unregister<State>()
        Registry.unregister<StateChangeObservers>()
        Registry.unregister<StateSideEffects>()
        Registry.unregister<ApiClient>()
        Registry.unregister<PushTokenFetcher>()
        Registry.unregister<AuthTokenManager>()
        super.cleanup()
        Registry.unregister<Config>()
        unmockDeviceProperties()
    }

    /**
     * Run queued work, then simulate [raw] as the cached token for the active profile, discarded by
     * [AuthTokenManager.invalidate]
     */
    private fun cacheToken(raw: String) {
        var cached: String? = raw
        dispatcher.scheduler.advanceUntilIdle()
        clearMocks(mockAuthTokenManager, answers = false)
        every { mockAuthTokenManager.invalidate() } answers {
            cached = null
            1L
        }
        every { mockAuthTokenManager.isCurrentToken(any()) } answers { firstArg<String>() == cached }
    }

    /**
     * Reset the profile, set [start], cache a token, run [act] and return whether the token is still current
     */
    private fun tokenRetained(start: Profile, act: () -> Unit): Boolean {
        Klaviyo.resetProfile()
        Klaviyo.setProfile(start)
        cacheToken(JWT_A)
        act()
        return mockAuthTokenManager.isCurrentToken(JWT_A)
    }

    @Test
    fun `Registered mock api`() {
        assertEquals(mockApiClient, Registry.get<ApiClient>())
        verify { mockApiClient.startService() }
    }

    @Test
    fun `Registered state and side effects`() {
        assertTrue(Registry.get<State>() is KlaviyoState)
        assertNotNull(Registry.getOrNull<StateSideEffects>())
    }

    @Test
    fun `Registering profile event listeners responds to event creation`() {
        val testEvent = Event(EventMetric.VIEWED_PRODUCT)
        var count = 0
        val profileEventObserver = object : ProfileEventObserver {
            override fun invoke(p1: Event) {
                count++
                // Verify the event has been enriched with uniqueId and _time
                assertEquals(p1.metric, testEvent.metric)
                assertNotNull(p1.uniqueId)
                assertNotNull(p1[EventKey.TIME])
            }
        }

        Klaviyo.createEvent(testEvent)

        verify { mockApiClient.enqueueEvent(testEvent, any()) }
        assertEquals(count, 0)
        // register observer
        Registry.get<State>().onProfileEvent(profileEventObserver)

        Klaviyo.createEvent(testEvent)
        verify { mockApiClient.enqueueEvent(testEvent, any()) }
        assertEquals(count, 1)

        // unregister observer
        Registry.get<State>().offProfileEvent(profileEventObserver)

        Klaviyo.createEvent(testEvent)
        verify { mockApiClient.enqueueEvent(testEvent, any()) }
        assertEquals(count, 1)
    }

    @Test
    fun `createSubscription enqueues a subscription for the current profile`() {
        Klaviyo.setEmail(EMAIL)
        val subscription = Subscription.allAvailableMarketing(listId = "listId")

        Klaviyo.createSubscription(subscription)

        verify { mockApiClient.enqueueSubscription(subscription, any()) }
        assertEquals(EMAIL, capturedProfile.captured.email)
    }

    @Test
    fun `createSubscription before initialization is safely ignored`() {
        // Simulate pre-initialization by removing the services initialize() registers
        Registry.unregister<State>()
        Registry.unregister<ApiClient>()

        val subscription = Subscription.allAvailableMarketing(listId = "listId")
        // Must not crash the host even though the SDK is not initialized
        Klaviyo.createSubscription(subscription)

        // Re-initialize: the pre-init call is dropped, not buffered/replayed (matches setProfile/setEmail)
        Registry.register<ApiClient>(mockApiClient)
        Klaviyo.initialize(apiKey = API_KEY, applicationContext = mockContext)

        verify(exactly = 0) { mockApiClient.enqueueSubscription(any(), any()) }
    }

    @Test
    fun `Initialize properly creates new config service and attaches lifecycle listeners`() {
        val expectedListener = Registry.lifecycleCallbacks
        val expectedConfigListener = Registry.componentCallbacks
        verifyAll {
            mockBuilder.apiKey(API_KEY)
            mockBuilder.applicationContext(mockContext)
            mockBuilder.build()
            mockApplication.unregisterActivityLifecycleCallbacks(match { it == expectedListener })
            mockApplication.registerActivityLifecycleCallbacks(match { it == expectedListener })
            mockApplication.unregisterComponentCallbacks(match { it == expectedConfigListener })
            mockApplication.registerComponentCallbacks(match { it == expectedConfigListener })
        }
    }

    @Test
    fun `Initialize with a blank API key logs one error and changes nothing`() {
        val config = Registry.get<Config>()
        val state = Registry.get<State>()
        val sideEffects = Registry.get<StateSideEffects>()
        every { mockBuilder.apiKey(any()) } answers {
            if (firstArg<String>().isBlank()) throw MissingAPIKey() else mockBuilder
        }
        clearMocks(mockBuilder, mockApplication, mockApiClient, answers = false)
        clearMocks(spyLog, answers = false)

        listOf("", " ", " \n\t").forEach {
            Klaviyo.initialize(
                apiKey = it,
                applicationContext = mockContext
            )
        }

        verify(exactly = 3) { spyLog.error(any(), any()) }
        verify(exactly = 0) { mockBuilder.applicationContext(any()) }
        verify(exactly = 0) { mockBuilder.build() }
        verify(exactly = 0) { mockApplication.registerActivityLifecycleCallbacks(any()) }
        verify(exactly = 0) { mockApiClient.startService() }
        assertSame(config, Registry.get<Config>())
        assertSame(state, Registry.get<State>())
        assertSame(sideEffects, Registry.get<StateSideEffects>())
        assertEquals(API_KEY, state.apiKey)
    }

    @Test
    fun `Initialize with a good API key after a blank one works`() {
        every { mockBuilder.apiKey(any()) } answers {
            if (firstArg<String>().isBlank()) throw MissingAPIKey() else mockBuilder
        }
        Klaviyo.initialize(apiKey = " ", applicationContext = mockContext)
        clearMocks(mockApiClient, answers = false)

        Klaviyo.initialize(apiKey = "other-$API_KEY", applicationContext = mockContext)

        verify(exactly = 1) { mockApiClient.startService() }
        assertEquals("other-$API_KEY", Registry.get<State>().apiKey)
    }

    private fun verifyProfileDebounced() {
        staticClock.execute(debounceTime.toLong())
        verify(exactly = 1) { mockApiClient.enqueueProfile(any()) }
    }

    @Test
    fun `Fluent profile updates are debounced`() {
        Klaviyo.setExternalId(EXTERNAL_ID)
            .setEmail(EMAIL)
            .setPhoneNumber(PHONE)

        verify(exactly = 0) { mockApiClient.enqueueProfile(any()) }
        verifyProfileDebounced()
    }

    @Test
    fun `Profile debounce preserves all properties`() {
        val stubMiddleNameKey = ProfileKey.CUSTOM("middle_name")
        val stubFirstName = "Kermit"
        val stubMiddleName = "The"
        val stubLastName = "Frog"
        Klaviyo.setExternalId(EXTERNAL_ID)
            .setEmail(EMAIL)
            .setPhoneNumber(PHONE)
            .setProfileAttribute(ProfileKey.FIRST_NAME, stubFirstName)
            .setProfileAttribute(ProfileKey.LAST_NAME, stubLastName)
            .setProfileAttribute(stubMiddleNameKey, stubMiddleName)

        verify(exactly = 0) { mockApiClient.enqueueProfile(any()) }
        verifyProfileDebounced()
        assert(capturedProfile.isCaptured)
        val profile = capturedProfile.captured
        assertEquals(EXTERNAL_ID, profile.externalId)
        assertEquals(EMAIL, profile.email)
        assertEquals(PHONE, profile.phoneNumber)
        assertEquals(stubFirstName, profile[ProfileKey.FIRST_NAME])
        assertEquals(stubLastName, profile[ProfileKey.LAST_NAME])
        assertEquals(stubMiddleName, profile[stubMiddleNameKey])
    }

    @Test
    fun `Whitespace is trimmed off of profile identifiers for fluent setters`() {
        Klaviyo.setExternalId("\t$EXTERNAL_ID \n")
            .setEmail("$EMAIL \t\n")
            .setPhoneNumber(" $PHONE \t\n")

        verifyProfileDebounced()
        val profile = capturedProfile.captured
        assertEquals(EXTERNAL_ID, profile.externalId)
        assertEquals(EMAIL, profile.email)
        assertEquals(PHONE, profile.phoneNumber)
    }

    @Test
    fun `Whitespace is trimmed off of profile identifiers for setProfile`() {
        Klaviyo.setProfile(
            Profile(
                externalId = "\t$EXTERNAL_ID \n",
                email = "$EMAIL \t\n",
                phoneNumber = " $PHONE \t\n"
            )
        )

        verifyProfileDebounced()
        val profile = capturedProfile.captured
        assertEquals(EXTERNAL_ID, profile.externalId)
        assertEquals(EMAIL, profile.email)
        assertEquals(PHONE, profile.phoneNumber)
    }

    @Test
    fun `Empty identifiers are ignored with warning`() {
        Klaviyo.setProfile(
            Profile(
                externalId = EXTERNAL_ID,
                email = EMAIL,
                phoneNumber = PHONE
            )
        )

        verifyProfileDebounced()
        val profile = capturedProfile.captured
        assertEquals(EXTERNAL_ID, profile.externalId)
        assertEquals(EMAIL, profile.email)
        assertEquals(PHONE, profile.phoneNumber)

        Klaviyo.setExternalId("")
        Klaviyo.setEmail("")
        Klaviyo.setPhoneNumber("")

        verifyProfileDebounced() // Should not have enqueued a new request
        verify(exactly = 3) { spyLog.warning(any(), null) }
        assertEquals(EXTERNAL_ID, Registry.get<State>().externalId)
        assertEquals(EMAIL, Registry.get<State>().email)
        assertEquals(PHONE, Registry.get<State>().phoneNumber)
    }

    @Test
    fun `Unchanged profile identifiers do not enqueue new API requests`() {
        Klaviyo.setProfile(
            Profile(
                externalId = EXTERNAL_ID,
                email = EMAIL,
                phoneNumber = PHONE
            )
        )

        verifyProfileDebounced()
        val profile = capturedProfile.captured
        assertEquals(EXTERNAL_ID, profile.externalId)
        assertEquals(EMAIL, profile.email)
        assertEquals(PHONE, profile.phoneNumber)

        Klaviyo.setExternalId(EXTERNAL_ID)
        Klaviyo.setEmail(EMAIL)
        Klaviyo.setPhoneNumber(PHONE)

        // We should not have enqueued a new request, so still should only have been called once
        verifyProfileDebounced()
    }

    @Test
    fun `setProfile is debounced`() {
        Klaviyo.setProfile(Profile().setEmail(EMAIL))

        verify(exactly = 0) { mockApiClient.enqueueProfile(any()) }
        verifyProfileDebounced()
    }

    @Test
    fun `setProfile merges into an anonymous profile`() {
        val anonId = Registry.get<State>().anonymousId

        Klaviyo.setProfile(Profile().setEmail(EMAIL))

        assertEquals(EMAIL, Registry.get<State>().email)
        assertEquals(anonId, Registry.get<State>().anonymousId)
    }

    @Test
    fun `setProfile resets current profile and passes new identifiers to UserInfo`() {
        Registry.get<State>().email = "other"
        val anonId = Registry.get<State>().anonymousId
        val newProfile = Profile().setExternalId(EXTERNAL_ID)

        Klaviyo.setProfile(newProfile)

        assertEquals(EXTERNAL_ID, Registry.get<State>().externalId)
        assertNull(Registry.get<State>().email)
        assertNotEquals(anonId, Registry.get<State>().anonymousId)
    }

    @Test
    fun `Sets user external ID into info`() {
        Klaviyo.setExternalId(EXTERNAL_ID)

        assertEquals(EXTERNAL_ID, Registry.get<State>().externalId)
        verifyProfileDebounced()
    }

    @Test
    fun `Sets user email into info`() {
        Klaviyo.setEmail(EMAIL)

        assertEquals(EMAIL, Registry.get<State>().email)
        verifyProfileDebounced()
    }

    @Test
    fun `Sets user phone into info`() {
        Klaviyo.setPhoneNumber(PHONE)

        assertEquals(PHONE, Registry.get<State>().phoneNumber)
        verifyProfileDebounced()
    }

    @Test
    fun `Sets an arbitrary user property`() {
        val stubName = "Gonzo"
        Klaviyo.setProfileAttribute(ProfileKey.FIRST_NAME, stubName)
        assertEquals(
            stubName,
            Registry.get<State>().getAsProfile(withAttributes = true)[ProfileKey.FIRST_NAME]
        )
    }

    @Test
    fun `Enqueues API call for an arbitrary user property`() {
        val stubName = "Gonzo"
        Klaviyo.setProfileAttribute(ProfileKey.FIRST_NAME, stubName)

        verifyProfileDebounced()
        assert(capturedProfile.isCaptured)
        assertEquals(stubName, capturedProfile.captured[ProfileKey.FIRST_NAME])
    }

    @Test
    fun `Sets a serializable user property`() {
        val bestNumber = 4
        Klaviyo.setProfileAttribute(ProfileKey.FIRST_NAME, bestNumber)

        verifyProfileDebounced()
        assert(capturedProfile.isCaptured)
        assertEquals(bestNumber, capturedProfile.captured[ProfileKey.FIRST_NAME])
    }

    @Test
    fun `Serialiazable not in identifiers still gets debounced`() {
        val bestString = ""
        val key = ProfileKey.CUSTOM("danKey")
        Klaviyo.setProfileAttribute(key, bestString)

        verifyProfileDebounced()
        assert(capturedProfile.isCaptured)
        assertEquals(bestString, capturedProfile.captured[key])
    }

    @Test
    fun `Resets user info`() {
        val anonId = Registry.get<State>().anonymousId
        Registry.get<State>().email = EMAIL
        Registry.get<State>().phoneNumber = PHONE
        Registry.get<State>().externalId = EXTERNAL_ID

        Klaviyo.resetProfile()

        assertNotEquals(anonId, Registry.get<State>().anonymousId)
        assertNull(Registry.get<State>().email)
        assertNull(Registry.get<State>().phoneNumber)
        assertNull(Registry.get<State>().externalId)

        // Resetting profile flushes the queue immediately
        verify(exactly = 1) { mockApiClient.enqueueProfile(any()) }
    }

    @Test
    fun `a throwing module observer does not prevent another from seeing the explicit reset`() {
        Klaviyo.setEmail(EMAIL)
        val throwingObserver: StateChangeObserver = { throw IllegalStateException("observer failed") }
        val changes = mutableListOf<StateChange>()
        val recordingObserver: StateChangeObserver = { changes += it }

        Registry.register<StateChangeObservers>(
            StateChangeObservers().apply {
                add(throwingObserver)
                add(recordingObserver)
            }
        )

        Klaviyo.resetProfile()

        val reset = changes.filterIsInstance<StateChange.ProfileReset>().single()
        assertTrue(reset.explicit)
        assertEquals(EMAIL, reset.oldValue.email)
        assertNull(Registry.get<State>().email)
        verify { spyLog.error(any(), any<IllegalStateException>()) }
    }

    @Test
    fun `Reset removes push token from store`() {
        Registry.get<State>().email = EMAIL
        spyDataStore.store("push_token", PUSH_TOKEN)

        Klaviyo.resetProfile()

        assertNull(null, Registry.get<State>().email)
    }

    @Test
    fun `resetProfile clears auth token state through state side effects`() = runTest(dispatcher) {
        clearInitialAuthCalls()
        Klaviyo.setEmail(EMAIL)
        cacheToken(JWT_A)

        Klaviyo.resetProfile()
        dispatcher.scheduler.advanceUntilIdle()

        coVerifyOrder {
            mockAuthTokenManager.invalidate()
            mockAuthTokenManager.clearTokenState(expectedGeneration = 1L)
        }
        verify(exactly = 1) { mockAuthTokenManager.invalidate() }
        coVerify(exactly = 1) { mockAuthTokenManager.clearTokenState(any()) }
        assertFalse(mockAuthTokenManager.isCurrentToken(JWT_A))
        verify(exactly = 0) { mockAuthTokenManager.unregisterProvider() }
    }

    @Test
    fun `setProfile with different identifiers clears auth token state`() = runTest(dispatcher) {
        Klaviyo.setProfile(Profile(email = EMAIL))
        clearInitialAuthCalls()

        Klaviyo.setProfile(Profile(externalId = EXTERNAL_ID))
        dispatcher.scheduler.advanceUntilIdle()

        verify(exactly = 1) { mockAuthTokenManager.invalidate() }
        coVerify(exactly = 1) { mockAuthTokenManager.clearTokenState(expectedGeneration = 1L) }
    }

    @Test
    fun `setProfile with the same identifiers does not clear auth token state`() = runTest(
        dispatcher
    ) {
        Klaviyo.setProfile(Profile(email = EMAIL))
        clearInitialAuthCalls()

        Klaviyo.setProfile(Profile(email = EMAIL))
        dispatcher.scheduler.advanceUntilIdle()

        verify(exactly = 0) { mockAuthTokenManager.invalidate() }
    }

    @Test
    fun `initialize with an anonymous profile keeps the token gate closed`() {
        verify(exactly = 1) { mockAuthTokenManager.setIdentified(false) }
        verify(exactly = 0) { mockAuthTokenManager.setIdentified(true) }
    }

    @Test
    fun `initialize with a persisted identified profile opens the token gate without a fence`() {
        Registry.unregister<State>()
        Registry.unregister<StateSideEffects>()
        spyDataStore.store(ProfileKey.EMAIL.name, EMAIL)
        clearMocks(mockAuthTokenManager, answers = false)

        Klaviyo.initialize(
            apiKey = API_KEY,
            applicationContext = mockContext
        )

        assertEquals(EMAIL, Klaviyo.getEmail())
        verify(exactly = 1) { mockAuthTokenManager.setIdentified(true) }
        verify(exactly = 0) { mockAuthTokenManager.invalidate() }
    }

    @Test
    fun `adding an external ID to an email profile retains the JWT`() {
        Klaviyo.setEmail(EMAIL)
        cacheToken(JWT_A)

        Klaviyo.setExternalId(EXTERNAL_ID)

        assertTrue(mockAuthTokenManager.isCurrentToken(JWT_A))
        verify(exactly = 0) { mockAuthTokenManager.invalidate() }
    }

    @Test
    fun `setProfile adding an identifier resets the profile but retains the JWT`() {
        Klaviyo.setProfile(Profile(email = EMAIL))
        val anonId = Registry.get<State>().anonymousId
        cacheToken(JWT_A)

        Klaviyo.setProfile(Profile(externalId = EXTERNAL_ID, email = EMAIL))

        assertEquals(EXTERNAL_ID, Klaviyo.getExternalId())
        assertNotEquals(anonId, Registry.get<State>().anonymousId)
        assertTrue(mockAuthTokenManager.isCurrentToken(JWT_A))
        verify(exactly = 0) { mockAuthTokenManager.invalidate() }
    }

    @Test
    fun `setProfile dropping the external ID resets the profile but retains the JWT`() {
        Klaviyo.setProfile(Profile(externalId = EXTERNAL_ID, email = EMAIL))
        val anonId = Registry.get<State>().anonymousId
        cacheToken(JWT_A)

        Klaviyo.setProfile(Profile(email = EMAIL))

        assertNull(Klaviyo.getExternalId())
        assertNotEquals(anonId, Registry.get<State>().anonymousId)
        assertTrue(mockAuthTokenManager.isCurrentToken(JWT_A))
        verify(exactly = 0) { mockAuthTokenManager.invalidate() }
    }

    @Test
    fun `changing the email cannot use or restore the previous JWT`() {
        listOf<(String) -> Unit>(
            { Klaviyo.setEmail(it) },
            { Klaviyo.setProfile(Profile(email = it)) }
        ).forEach { setEmail ->
            Klaviyo.resetProfile()
            setEmail(EMAIL)
            cacheToken(JWT_A)

            setEmail(OTHER_EMAIL)
            assertFalse(mockAuthTokenManager.isCurrentToken(JWT_A))

            setEmail(EMAIL)
            assertFalse(mockAuthTokenManager.isCurrentToken(JWT_A))
        }
    }

    @Test
    fun `identifying an anonymous profile clears token state so a new token is acquired`() =
        runTest(dispatcher) {
            cacheToken(JWT_A)

            Klaviyo.setEmail(EMAIL)
            dispatcher.scheduler.advanceUntilIdle()

            assertFalse(mockAuthTokenManager.isCurrentToken(JWT_A))
            coVerifyOrder {
                mockAuthTokenManager.invalidate()
                mockAuthTokenManager.clearTokenState(expectedGeneration = 1L)
            }
            verify(exactly = 0) { mockAuthTokenManager.unregisterProvider() }
        }

    @Test
    fun `bulk and individual setters classify identifier changes the same way`() {
        val scenarios = listOf(
            Triple(Profile(email = EMAIL), Profile(externalId = EXTERNAL_ID, email = EMAIL), true),
            Triple(
                Profile(externalId = EXTERNAL_ID),
                Profile(externalId = EXTERNAL_ID, phoneNumber = PHONE),
                true
            ),
            Triple(Profile(email = EMAIL), Profile(email = OTHER_EMAIL), false),
            Triple(
                Profile(externalId = EXTERNAL_ID, email = EMAIL),
                Profile(externalId = "other", email = EMAIL),
                false
            ),
            Triple(Profile(), Profile(email = EMAIL, phoneNumber = PHONE), false)
        )

        scenarios.forEach { (start, target, expectRetained) ->
            val bulk = tokenRetained(start) { Klaviyo.setProfile(target) }
            val individual = tokenRetained(start) {
                target.externalId?.let { Klaviyo.setExternalId(it) }
                target.email?.let { Klaviyo.setEmail(it) }
                target.phoneNumber?.let { Klaviyo.setPhoneNumber(it) }
            }

            assertEquals("bulk $start -> $target", expectRetained, bulk)
            assertEquals("individual $start -> $target", expectRetained, individual)
        }
    }

    @Test
    fun `state observers registered after initialize see a replaced profile's JWT already invalidated`() {
        Klaviyo.setEmail(EMAIL)
        cacheToken(JWT_A)
        val observedIsCurrent = mutableListOf<Boolean>()
        Registry.get<State>().onStateChange { change ->
            if (change is StateChange.ProfileIdentifier || change is StateChange.ProfileReset) {
                observedIsCurrent += mockAuthTokenManager.isCurrentToken(JWT_A)
            }
        }

        Klaviyo.setExternalId(EXTERNAL_ID)
        Klaviyo.setProfile(Profile(externalId = EXTERNAL_ID, email = OTHER_EMAIL))

        assertEquals(listOf(true, false), observedIsCurrent)
    }

    @Test
    fun `initialize with a different API key clears auth token state`() = runTest(dispatcher) {
        clearInitialAuthCalls()
        Klaviyo.initialize(apiKey = "different-$API_KEY", applicationContext = mockContext)
        dispatcher.scheduler.advanceUntilIdle()
        verify(exactly = 1) { mockAuthTokenManager.invalidate() }
        coVerify(exactly = 1) {
            mockAuthTokenManager.clearTokenState(expectedGeneration = 1L)
        }
    }

    @Test
    fun `initialize with the same API key does not clear auth token state`() = runTest(dispatcher) {
        clearInitialAuthCalls()
        Klaviyo.initialize(apiKey = API_KEY, applicationContext = mockContext)
        dispatcher.scheduler.advanceUntilIdle()
        verify(exactly = 0) { mockAuthTokenManager.invalidate() }
        coVerify(exactly = 0) { mockAuthTokenManager.clearTokenState(any()) }
    }

    /**
     * Setup's initialize sets the API key for the first time, which resets auth token state.
     * Runs that queued clear and forgets those recorded calls.
     */
    private fun clearInitialAuthCalls() {
        dispatcher.scheduler.advanceUntilIdle()
        clearMocks(mockAuthTokenManager, answers = false)
    }

    @Test
    fun `registerAuthTokenProvider registers an adapter with AuthTokenManager`() {
        val registered = slot<CoreAuthTokenProvider>()
        every { mockAuthTokenManager.registerProvider(capture(registered)) } just Runs
        val coreCallback = mockk<CoreAuthTokenProvider.Callback>(relaxed = true)

        Klaviyo.registerAuthTokenProvider { it.onSuccess("jwt") }
        registered.captured.fetchToken(coreCallback)

        verify(exactly = 1) { coreCallback.onSuccess("jwt") }
    }

    @Test
    fun `unregisterAuthTokenProvider delegates to AuthTokenManager`() {
        Klaviyo.unregisterAuthTokenProvider()
        verify(exactly = 1) { mockAuthTokenManager.unregisterProvider() }
    }

    @Test
    fun `Gets identifiers out of user info`() {
        assertNull(Klaviyo.getEmail())
        assertNull(Klaviyo.getPhoneNumber())
        assertNull(Klaviyo.getExternalId())

        Registry.get<State>().email = EMAIL
        Registry.get<State>().phoneNumber = PHONE
        Registry.get<State>().externalId = EXTERNAL_ID

        assertEquals(EMAIL, Klaviyo.getEmail())
        assertEquals(PHONE, Klaviyo.getPhoneNumber())
        assertEquals(EXTERNAL_ID, Klaviyo.getExternalId())
    }

    @Test
    fun `Stores push token and Enqueues a push token API call`() {
        Klaviyo.setPushToken(PUSH_TOKEN)
        assertEquals(PUSH_TOKEN, spyDataStore.fetch("push_token"))

        verify(exactly = 1) {
            mockApiClient.enqueuePushToken(PUSH_TOKEN, any())
        }
    }

    @Test
    fun `Push token request is ignored if state has not changed`() {
        Klaviyo.setPushToken(PUSH_TOKEN)
        assertEquals(PUSH_TOKEN, spyDataStore.fetch("push_token"))

        verify(exactly = 1) {
            mockApiClient.enqueuePushToken(PUSH_TOKEN, any())
        }

        Klaviyo.setPushToken(PUSH_TOKEN)

        verify(exactly = 1) {
            mockApiClient.enqueuePushToken(PUSH_TOKEN, any())
        }
    }

    @Test
    fun `Push token request is repeated if state has changed`() {
        every { DeviceProperties.backgroundDataEnabled } returns true
        Klaviyo.setPushToken(PUSH_TOKEN)
        assertEquals(PUSH_TOKEN, spyDataStore.fetch("push_token"))

        verify(exactly = 1) {
            mockApiClient.enqueuePushToken(PUSH_TOKEN, any())
        }

        every { DeviceProperties.backgroundDataEnabled } returns false
        Klaviyo.setPushToken(PUSH_TOKEN)

        verify(exactly = 2) {
            mockApiClient.enqueuePushToken(PUSH_TOKEN, any())
        }
    }

    @Test
    fun `Push token request is made if profile identifiers change and token is set`() {
        Klaviyo.setPushToken(PUSH_TOKEN)
        assertEquals(PUSH_TOKEN, spyDataStore.fetch("push_token"))

        verify(exactly = 1) {
            mockApiClient.enqueuePushToken(PUSH_TOKEN, any())
        }

        Klaviyo.setEmail(EMAIL)
            .setPhoneNumber(PHONE)
            .setExternalId(EXTERNAL_ID)

        staticClock.execute(debounceTime.toLong())
        verify(exactly = 2) { mockApiClient.enqueuePushToken(PUSH_TOKEN, any()) }
    }

    @Test
    fun `Push token request is made if profile changes and token is set`() {
        Klaviyo.setPushToken(PUSH_TOKEN)
        assertEquals(PUSH_TOKEN, spyDataStore.fetch("push_token"))

        verify(exactly = 1) {
            mockApiClient.enqueuePushToken(PUSH_TOKEN, any())
        }

        Klaviyo.setProfile(Profile().setEmail(EMAIL))

        staticClock.execute(debounceTime.toLong())
        verify(exactly = 2) { mockApiClient.enqueuePushToken(PUSH_TOKEN, any()) }
    }

    @Test
    fun `Push token request is made for profile attributes when token is set`() {
        Klaviyo.setPushToken(PUSH_TOKEN)
        assertEquals(PUSH_TOKEN, spyDataStore.fetch("push_token"))

        verify(exactly = 1) {
            mockApiClient.enqueuePushToken(PUSH_TOKEN, any())
        }

        Klaviyo.setProfileAttribute(ProfileKey.FIRST_NAME, "Larry")
        Klaviyo.setProfileAttribute(ProfileKey.LAST_NAME, "David")

        staticClock.execute(debounceTime.toLong())
        verify(exactly = 2) { mockApiClient.enqueuePushToken(PUSH_TOKEN, any()) }
    }

    @Test
    fun `Retrieve saved push token from data store`() {
        assertNull(Klaviyo.getPushToken())
        Klaviyo.setPushToken(PUSH_TOKEN)
        assertEquals(PUSH_TOKEN, Klaviyo.getPushToken())
    }

    @Test
    fun `Fetches push token from persistent store`() {
        spyDataStore.store("push_token", PUSH_TOKEN)
        assertEquals(Klaviyo.getPushToken(), PUSH_TOKEN)
    }

    private fun setAutomaticPushOpenTracking(enabled: Boolean) = every {
        mockConfig.getManifestBoolean(Constants.AUTOMATIC_PUSH_OPEN_TRACKING, false)
    } returns enabled

    // The proactive fetch requires an explicit opt-in; production resolves the three-valued flag via
    // Registry.config. BaseTest leaves hasManifestKey false, i.e. UNSET, unless a test says otherwise.
    private fun setAutomaticPushTokenForwarding(state: AutomaticPushTokenForwarding) {
        every {
            mockConfig.hasManifestKey(Constants.AUTOMATIC_PUSH_TOKEN_FORWARDING)
        } returns (state != AutomaticPushTokenForwarding.UNSET)
        every {
            mockConfig.getManifestBoolean(Constants.AUTOMATIC_PUSH_TOKEN_FORWARDING, false)
        } returns (state == AutomaticPushTokenForwarding.ENABLED)
    }

    private fun reinitialize() =
        Klaviyo.initialize(apiKey = API_KEY, applicationContext = mockContext)

    @Test
    fun `initialize triggers automatic push token fetch when token forwarding is on and fetcher is registered`() {
        val mockFetcher = registerMockPushTokenFetcher()
        setAutomaticPushTokenForwarding(AutomaticPushTokenForwarding.ENABLED)

        reinitialize()

        verify(exactly = 1) { mockFetcher.fetchAndSetPushToken(any()) }
    }

    @Test
    fun `initialize does not fetch push token when the token forwarding flag is absent`() {
        val mockFetcher = registerMockPushTokenFetcher()
        setAutomaticPushTokenForwarding(AutomaticPushTokenForwarding.UNSET)

        reinitialize()

        verify(inverse = true) { mockFetcher.fetchAndSetPushToken(any()) }
    }

    @Test
    fun `initialize fetches push token when token forwarding is on even if automatic push tracking is off`() {
        // Independence: token forwarding no longer depends on the open-tracking flag
        val mockFetcher = registerMockPushTokenFetcher()
        setAutomaticPushOpenTracking(false)
        setAutomaticPushTokenForwarding(AutomaticPushTokenForwarding.ENABLED)

        reinitialize()

        verify(exactly = 1) { mockFetcher.fetchAndSetPushToken(any()) }
    }

    @Test
    fun `initialize does not fetch push token when token forwarding is off`() {
        val mockFetcher = registerMockPushTokenFetcher()
        setAutomaticPushTokenForwarding(AutomaticPushTokenForwarding.DISABLED)

        reinitialize()

        verify(inverse = true) { mockFetcher.fetchAndSetPushToken(any()) }
    }

    @Test
    fun `explicit setPushToken still forwards when automatic token forwarding is off`() {
        // The flag gates only automatic forwarding; explicit developer calls always work
        setAutomaticPushTokenForwarding(AutomaticPushTokenForwarding.DISABLED)

        Klaviyo.setPushToken(PUSH_TOKEN)

        verify(exactly = 1) { mockApiClient.enqueuePushToken(PUSH_TOKEN, any()) }
    }

    @Test
    fun `initialize does not fetch push token when only automatic push tracking is on`() {
        // Independence: automatic push tracking alone must not trigger token forwarding
        val mockFetcher = registerMockPushTokenFetcher()
        setAutomaticPushOpenTracking(true)
        setAutomaticPushTokenForwarding(AutomaticPushTokenForwarding.DISABLED)

        reinitialize()

        verify(inverse = true) { mockFetcher.fetchAndSetPushToken(any()) }
    }

    @Test
    fun `initialize does not crash and logs a warning when the push token fetch throws`() {
        val mockFetcher = registerMockPushTokenFetcher()
        setAutomaticPushTokenForwarding(AutomaticPushTokenForwarding.ENABLED)
        every { mockFetcher.fetchAndSetPushToken(any()) } throws RuntimeException("fetch blew up")

        // runCatching around the fetch must contain the failure so initialize still completes
        reinitialize()

        verify(exactly = 1) { mockFetcher.fetchAndSetPushToken(any()) }
        verify { spyLog.warning(any(), any()) }
    }

    @Test
    fun `initialize does not crash when flag is on but no push token fetcher is registered`() {
        Registry.unregister<PushTokenFetcher>()
        setAutomaticPushTokenForwarding(AutomaticPushTokenForwarding.ENABLED)

        // push-fcm absent: lookup is null and automatic registration is a graceful no-op
        reinitialize()

        assertNull(Registry.getOrNull<PushTokenFetcher>())
    }

    @Test
    fun `Enqueue an event API call`() {
        val stubEvent = Event(EventMetric.VIEWED_PRODUCT).also { it[EventKey.VALUE] = 1 }
        Klaviyo.createEvent(stubEvent)

        verify(exactly = 1) {
            mockApiClient.enqueueEvent(stubEvent, any())
        }
    }

    @Test
    fun `Enqueue an event API call conveniently`() {
        Klaviyo.createEvent(EventMetric.VIEWED_PRODUCT)

        verify(exactly = 1) {
            mockApiClient.enqueueEvent(match { it.metric == EventMetric.VIEWED_PRODUCT }, any())
        }
    }

    @Test
    fun `Initializing State and side effects is idempotent`() {
        // Since the test setup already initializes Klaviyo:
        val initialState = Registry.get<State>()
        val spyState = spyk(initialState)
        val initialSideEffects = Registry.get<StateSideEffects>()
        Registry.register<State>(spyState)

        // Re-reinitialize multiple times:
        Klaviyo.initialize(
            apiKey = "keyTwo",
            applicationContext = mockContext
        )

        Klaviyo.initialize(
            apiKey = "newKey",
            applicationContext = mockContext
        )

        // State and SideEffects should not change in registry, nor register additional observers
        assertEquals(spyState, Registry.get<State>())
        assertEquals(initialSideEffects, Registry.get<StateSideEffects>())
        verify(exactly = 1) { mockApiClient.onApiRequest(false, any()) }
    }

    @Test
    fun `registering a deep link handler`() {
        assertNull(null, Registry.getOrNull<DeepLinkHandler>())
        Klaviyo.registerDeepLinkHandler() {}
        assertNotNull(Registry.get<DeepLinkHandler>())
    }

    @Test
    fun `unregistering a deep link handler`() {
        assertNull(null, Registry.getOrNull<DeepLinkHandler>())
        Klaviyo.registerDeepLinkHandler() {}
        assertNotNull(Registry.get<DeepLinkHandler>())
        Klaviyo.unregisterDeepLinkHandler()
        assertNull(Registry.getOrNull<DeepLinkHandler>())
    }

    @Test
    fun `handleUniversalTrackingLink handles a valid tracking url and returns true`() = runTest {
        var called = false
        Klaviyo.registerDeepLinkHandler { _ -> called = true }

        coEvery {
            mockApiClient.resolveDestinationUrl(
                TRACKING_URL,
                any()
            )
        } returns ResolveDestinationResult.Success(
            mockDestinationUri,
            TRACKING_URL
        )

        assertTrue(Klaviyo.handleUniversalTrackingLink(mockTrackingUriIntent))

        // Advance the test dispatcher to process the coroutine
        dispatcher.scheduler.advanceUntilIdle()

        // Should have called the registered deep link handler
        assertTrue(called)
    }

    @Test
    fun `handleUniversalTrackingLink handles ResolveDestinationResult Unavailable`() = runTest {
        var called = false
        Klaviyo.registerDeepLinkHandler { _ -> called = true }

        coEvery {
            mockApiClient.resolveDestinationUrl(
                TRACKING_URL,
                any()
            )
        } returns ResolveDestinationResult.Unavailable(
            TRACKING_URL
        )

        Klaviyo.handleUniversalTrackingLink(mockTrackingUriIntent)

        // Advance the test dispatcher to process the coroutine
        dispatcher.scheduler.advanceUntilIdle()

        // Should NOT have called the registered deep link handler
        assertFalse(called)
    }

    @Test
    fun `handleUniversalTrackingLink handles ResolveDestinationResult Failure`() = runTest {
        var called = false
        Klaviyo.registerDeepLinkHandler { _ -> called = true }

        every { Uri.parse(TRACKING_URL) } returns mockTrackUri
        coEvery {
            mockApiClient.resolveDestinationUrl(
                TRACKING_URL,
                any()
            )
        } returns ResolveDestinationResult.Failure(
            TRACKING_URL
        )

        Klaviyo.handleUniversalTrackingLink(TRACKING_URL)

        // Advance the test dispatcher to process the coroutine
        dispatcher.scheduler.advanceUntilIdle()

        verify { spyLog.error(match { it.contains("Failed to resolve destination URL") }, null) }

        // Should NOT have called the registered deep link handler
        assertFalse(called)
    }

    @Test
    fun `handleUniversalTrackingLink fails gracefully if uninitialized`() = runTest {
        var called = false
        Klaviyo.registerDeepLinkHandler { _ -> called = true }

        every { Uri.parse(TRACKING_URL) } returns mockTrackUri
        coEvery {
            mockApiClient.resolveDestinationUrl(
                any(),
                any()
            )
        } throws MissingAPIKey()

        // Function returns true for valid tracking URLs, even if resolution fails
        assertEquals(true, Klaviyo.handleUniversalTrackingLink(TRACKING_URL))

        // The exception should be caught in the coroutine scope, and not crash
        dispatcher.scheduler.advanceUntilIdle()

        // Should NOT have called the registered deep link handler
        assertFalse(called)
    }

    @Test
    fun `handleUniversalTrackingLink returns false for non-Klaviyo Intent`() {
        assertEquals(false, Klaviyo.handleUniversalTrackingLink(mockDestinationUriIntent))
    }

    @Test
    fun `handleUniversalTrackingLink returns false for non-Klaviyo Url`() {
        assertEquals(false, Klaviyo.handleUniversalTrackingLink(DESTINATION_URL))
    }

    @Test
    fun `handleUniversalTrackingLink returns false for missing and Intent with no Url`() {
        assertEquals(false, Klaviyo.handleUniversalTrackingLink(null))
        assertEquals(false, Klaviyo.handleUniversalTrackingLink(mockNullDataIntent))
    }

    @Test
    fun `handleUniversalTrackingLink returns false for invalid URLs`() {
        assertEquals(false, Klaviyo.handleUniversalTrackingLink("not a url"))
    }

    @Test
    fun `isKlaviyoUniversalLinkIntent extension property validation`() {
        assertTrue(mockTrackingUriIntent.isKlaviyoUniversalTrackingIntent)
        assertEquals(false, mockDestinationUriIntent.isKlaviyoUniversalTrackingIntent)
        assertEquals(false, mockNullDataIntent.isKlaviyoUniversalTrackingIntent)
    }

    @Test
    fun `isKlaviyoUniversalLink Uri extension property validation`() {
        assertTrue(mockTrackUri.isKlaviyoUniversalTrackingUri)
        assertTrue(validHttpUri.isKlaviyoUniversalTrackingUri)
        assertEquals(false, invalidSchemeUri.isKlaviyoUniversalTrackingUri)
        assertEquals(false, invalidPathUri.isKlaviyoUniversalTrackingUri)
        assertEquals(false, nullPathUri.isKlaviyoUniversalTrackingUri)
    }
}
