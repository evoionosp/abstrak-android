package org.evoionosp.abstrak.cover
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.evoionosp.abstrak.domain.server.ServerReachability
import org.evoionosp.abstrak.domain.testing.FakeConnectivityObserver
import org.evoionosp.abstrak.domain.testing.FakeLocalNetworkAccess
import org.evoionosp.abstrak.presentation.ui.image.CoverReloads
import org.junit.Assert.assertEquals
import org.junit.Test

/** The covers that couldn't load load again once the server may be in reach, and only those. */
@OptIn(ExperimentalCoroutinesApi::class)
class CoverReloadCoordinatorTest {
    private val reloads = CoverReloads()
    private val answers = MutableSharedFlow<Unit>(extraBufferCapacity = 8)
    private val lapses = MutableSharedFlow<Unit>(extraBufferCapacity = 8)
    private var unreachable = false
    private val reachability =
        object : ServerReachability {
            override fun isUnreachable(): Boolean = unreachable

            override val answers: Flow<Unit> = this@CoverReloadCoordinatorTest.answers

            override val outOfReachLapsed: Flow<Unit> = lapses
        }
    private val connectivity = FakeConnectivityObserver(initiallyConnected = false)
    private val localNetwork = FakeLocalNetworkAccess(granted = false)
    private val app =
        object : LifecycleOwner {
            override val lifecycle = LifecycleRegistry.createUnsafe(this)
        }

    @Test
    fun `after the minute out of reach ran out with nothing asked, the next answer loads the covers that couldn't load`() =
        runTest {
            start(onScreen = false)
            reloads.onFailed(A)
            reloads.onFailed(B)
            reloads.onLoaded(B)
            // the server came back, and its minute out of reach ran out with no request to see it
            lapses.emit(Unit)
            runCurrent()
            assertEquals(0, reloads.round(A))
            // the next answer, a pull to refresh's, every request a 200
            answers.emit(Unit)
            runCurrent()
            assertEquals(1, reloads.round(A))
            assertEquals(0, reloads.round(B))
        }

    @Test
    fun `a burst of answers loads them once, and an answer after a later failure loads them again`() =
        runTest {
            start()
            reloads.onFailed(A)
            repeat(5) { answers.emit(Unit) }
            advanceTimeBy(10_000L)
            assertEquals(1, reloads.round(A))
            reloads.onFailed(A)
            answers.emit(Unit)
            runCurrent()
            assertEquals(2, reloads.round(A))
        }

    @Test
    fun `the minute out of reach running out retries them once while on screen, and once back on screen otherwise`() =
        runTest {
            start()
            reloads.onFailed(A)
            lapses.emit(Unit)
            runCurrent()
            assertEquals(1, reloads.round(A))
            advanceTimeBy(10_000L)
            // in the background: the retry waits for the app to be back on screen
            app.lifecycle.currentState = Lifecycle.State.CREATED
            reloads.onFailed(A)
            lapses.emit(Unit)
            runCurrent()
            assertEquals(1, reloads.round(A))
            app.lifecycle.currentState = Lifecycle.State.STARTED
            runCurrent()
            assertEquals(2, reloads.round(A))
            advanceTimeBy(10_000L)
            // once only; and not when the server is out of reach again by the time the app is back
            app.lifecycle.currentState = Lifecycle.State.CREATED
            app.lifecycle.currentState = Lifecycle.State.STARTED
            reloads.onFailed(A)
            app.lifecycle.currentState = Lifecycle.State.CREATED
            lapses.emit(Unit)
            unreachable = true
            app.lifecycle.currentState = Lifecycle.State.STARTED
            advanceTimeBy(10_000L)
            assertEquals(2, reloads.round(A))
        }

    @Test
    fun `the network coming back, or local network access granted, loads them again too`() =
        runTest {
            start()
            reloads.onFailed(A)
            connectivity.setConnected(true)
            runCurrent()
            assertEquals(1, reloads.round(A))
            advanceTimeBy(10_000L)
            reloads.onFailed(A)
            localNetwork.permission = true
            localNetwork.recheck()
            runCurrent()
            assertEquals(2, reloads.round(A))
            advanceTimeBy(10_000L)
            // nothing new: the network was there, access was granted
            reloads.onFailed(A)
            connectivity.setConnected(true)
            localNetwork.recheck()
            advanceTimeBy(10_000L)
            assertEquals(2, reloads.round(A))
        }

    private fun TestScope.start(onScreen: Boolean = true) {
        app.lifecycle.currentState = if (onScreen) Lifecycle.State.STARTED else Lifecycle.State.CREATED
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        CoverReloadCoordinator(reloads, reachability, connectivity, localNetwork, backgroundScope, dispatcher)
            .start(app.lifecycle)
        runCurrent()
    }

    private companion object {
        const val A = "https://example.com/api/items/book-1/cover"
        const val B = "https://example.com/api/items/book-2/cover"
    }
}
