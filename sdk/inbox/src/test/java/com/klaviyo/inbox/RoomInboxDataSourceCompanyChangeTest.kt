package com.klaviyo.inbox

import com.klaviyo.analytics.state.StateChange
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
internal class RoomInboxDataSourceCompanyChangeTest {

    // The context provider is never called, which also proves a company change doesn't open the store
    private val source = RoomInboxDataSource({ error("store must not open") })

    private fun TestScope.emissionsDuring(block: () -> Unit): Int {
        var emissions = 0
        val job = launch(UnconfinedTestDispatcher(testScheduler)) { source.changes.collect { emissions++ } }
        block()
        job.cancel()
        return emissions
    }

    @Test
    fun `a company ID change emits once`() = runTest {
        assertEquals(1, emissionsDuring { source.onStateChange(StateChange.ApiKey("old-key")) })
    }

    @Test
    fun `the first company ID emits`() = runTest {
        assertEquals(1, emissionsDuring { source.onStateChange(StateChange.ApiKey(null)) })
    }

    @Test
    fun `other state changes do not emit`() = runTest {
        val emissions = emissionsDuring {
            source.onStateChange(StateChange.ProfileAttributes(null))
        }
        assertEquals(0, emissions)
    }
}
