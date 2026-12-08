package org.evoionosp.abstrak.catalog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.evoionosp.abstrak.domain.catalog.usecase.ObserveAndSyncCatalogUseCase
import org.junit.Assert.assertEquals
import org.junit.Test

/** The catalog's sync hears of the app coming back to the foreground, whatever screen it comes back on. */
@OptIn(ExperimentalCoroutinesApi::class)
class CatalogSyncCoordinatorTest {
    private val app =
        object : LifecycleOwner {
            override val lifecycle = LifecycleRegistry.createUnsafe(this)
        }

    /** How long ago the process started: a moment ago, as when the listener opens the app. */
    private var processAgeMs = 1_000L

    @Test
    fun `the sync hears each time the app comes back to the foreground, not its first start`() =
        runTest {
            app.lifecycle.currentState = Lifecycle.State.CREATED
            val comebacks = comebacksHeard()
            // the app's start
            app.lifecycle.currentState = Lifecycle.State.RESUMED
            assertEquals(0, comebacks.size)
            // in the background, then back
            app.lifecycle.currentState = Lifecycle.State.CREATED
            app.lifecycle.currentState = Lifecycle.State.RESUMED
            assertEquals(1, comebacks.size)
            // a dialog over the app pauses it without leaving the foreground
            app.lifecycle.currentState = Lifecycle.State.STARTED
            app.lifecycle.currentState = Lifecycle.State.RESUMED
            assertEquals(1, comebacks.size)
            app.lifecycle.currentState = Lifecycle.State.CREATED
            app.lifecycle.currentState = Lifecycle.State.STARTED
            assertEquals(2, comebacks.size)
        }

    @Test
    fun `a process Android started in the background hears the app's first time in the foreground as a return`() =
        runTest {
            app.lifecycle.currentState = Lifecycle.State.CREATED
            val comebacks = comebacksHeard()
            // started to send queued progress, and the listener opens the app hours later
            processAgeMs = 3 * 60 * 60 * 1_000L
            app.lifecycle.currentState = Lifecycle.State.RESUMED
            assertEquals(1, comebacks.size)
            app.lifecycle.currentState = Lifecycle.State.CREATED
            app.lifecycle.currentState = Lifecycle.State.RESUMED
            assertEquals(2, comebacks.size)
        }

    @Test
    fun `a process Android started in the background and opened within moments counts it as the app's start`() =
        runTest {
            app.lifecycle.currentState = Lifecycle.State.CREATED
            val comebacks = comebacksHeard()
            // the start's own refresh, a few seconds old, covers it
            processAgeMs = 5_000L
            app.lifecycle.currentState = Lifecycle.State.RESUMED
            assertEquals(0, comebacks.size)
        }

    @Test
    fun `started with the app already on screen, the sync hears only later returns`() =
        runTest {
            app.lifecycle.currentState = Lifecycle.State.RESUMED
            val comebacks = comebacksHeard()
            assertEquals(0, comebacks.size)
            app.lifecycle.currentState = Lifecycle.State.CREATED
            app.lifecycle.currentState = Lifecycle.State.RESUMED
            assertEquals(1, comebacks.size)
        }

    /** Starts the coordinator on [app]'s lifecycle and gathers what the catalog's sync is told of the app coming back. */
    private fun TestScope.comebacksHeard(): List<Unit> {
        val backInForeground = slot<Flow<Unit>>()
        val sync = mockk<ObserveAndSyncCatalogUseCase>()
        every { sync(capture(backInForeground)) } returns emptyFlow()
        CatalogSyncCoordinator(backgroundScope, sync).start(app.lifecycle) { processAgeMs }
        runCurrent()
        val comebacks = mutableListOf<Unit>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { backInForeground.captured.collect { comebacks += it } }
        return comebacks
    }
}
