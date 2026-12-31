package org.evoionosp.abstrak.playback

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import timber.log.Timber

@OptIn(ExperimentalCoroutinesApi::class)
class PlaybackConnectionBindingsTest {
    private val logged = CapturingTree()

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        Timber.plant(logged)
    }

    @After
    fun tearDown() {
        Timber.uproot(logged)
        Dispatchers.resetMain()
    }

    @Test
    fun `playback work that fails is logged instead of crashing the app, and later work still runs`() =
        runTest {
            val scope = PlaybackConnectionBindings.provideConnectionScope()
            val fullDisk = IllegalStateException("database or disk is full")
            // unhandled, this would be the app's uncaught exception (and fail the test)
            scope.launch { throw fullDisk }
            val warning = logged.entries.single()
            assertEquals(Log.WARN, warning.priority)
            assertEquals(fullDisk, warning.throwable)
            var ranAfter = false
            scope.launch { ranAfter = true }
            assertTrue(ranAfter)
        }
}
