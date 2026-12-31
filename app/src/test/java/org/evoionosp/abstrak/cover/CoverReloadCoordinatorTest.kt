package org.evoionosp.abstrak.cover
import android.app.Application
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import java.io.IOException
import java.net.ProtocolException
import java.net.SocketTimeoutException
import java.time.Duration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import org.evoionosp.abstrak.data.network.ServerReachabilityTracker
import org.evoionosp.abstrak.domain.server.ServerReachability
import org.evoionosp.abstrak.domain.testing.FakeConnectivityObserver
import org.evoionosp.abstrak.domain.testing.FakeLocalNetworkAccess
import org.evoionosp.abstrak.presentation.ui.image.CoverReloads
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock

/** The covers that couldn't load load again once the server may be in reach, and only those. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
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

    @Test
    fun `a cover already in flight retries gated covers once it finishes successfully`() =
        runTest {
            val tracker = startTracker()
            val successful = call(B)
            val listener = tracker.coverEventListenerFactory.create(successful)
            timeOutCover(tracker)
            reloads.onFailed(A)
            assertTrue(tracker.isUnreachable())

            listener.responseHeadersEnd(successful, ok(successful))
            runCurrent()
            assertFalse(tracker.isUnreachable())
            assertEquals(0, reloads.round(A))
            listener.responseBodyEnd(successful, 5)
            listener.callEnd(successful)
            runCurrent()
            assertEquals(1, reloads.round(A))
            assertEquals(0, reloads.round(B))

            reloads.onFailed(A)
            val other = call(B)
            val otherListener = tracker.coverEventListenerFactory.create(other)
            otherListener.responseHeadersEnd(other, ok(other))
            otherListener.responseBodyEnd(other, 5)
            otherListener.callEnd(other)
            advanceCoverClockBy(ServerReachabilityTracker.UNREACHABLE_FOR_MILLIS + 1)
            assertEquals(1, reloads.round(A))
        }

    @Test
    fun `repeated truncated cover bodies never keep a retry round going`() =
        runTest {
            val tracker = startTracker()
            timeOutCover(tracker)
            reloads.onFailed(A)
            val first = call(B)
            tracker.coverEventListenerFactory.create(first).responseHeadersEnd(first, ok(first))
            val refresh = call("https://example.com/api/me")
            tracker.eventListenerFactory.create(refresh).responseHeadersEnd(refresh, ok(refresh))
            runCurrent()
            assertEquals(1, reloads.round(A))

            repeat(3) {
                val cover = call(A)
                val listener = tracker.coverEventListenerFactory.create(cover)
                listener.responseHeadersEnd(cover, ok(cover))
                runCurrent()
                listener.callFailed(cover, IOException("incomplete cover"))
                reloads.onFailed(A)
                advanceTimeBy(2_001L)
                assertEquals(1, reloads.round(A))
            }
            advanceCoverClockBy(ServerReachabilityTracker.UNREACHABLE_FOR_MILLIS)
            assertEquals(1, reloads.round(A))
        }

    @Test
    fun `a truncated cover leaves one retry due at the original outage deadline`() =
        runTest {
            val tracker = startTracker()
            val cover = call(B)
            val listener = tracker.coverEventListenerFactory.create(cover)
            timeOutCover(tracker)
            reloads.onFailed(A)

            advanceCoverClockBy(10_000L)
            listener.responseHeadersEnd(cover, ok(cover))
            assertFalse(tracker.isUnreachable())
            listener.callFailed(cover, ProtocolException("unexpected end of stream"))
            reloads.onFailed(B)
            val minute = ServerReachabilityTracker.UNREACHABLE_FOR_MILLIS
            advanceCoverClockBy(minute - 10_001L)
            assertEquals(0, reloads.round(A))
            advanceCoverClockBy(1L)
            assertEquals(1, reloads.round(A))
            assertEquals(1, reloads.round(B))

            val retry = call(B)
            val retryListener = tracker.coverEventListenerFactory.create(retry)
            retryListener.responseHeadersEnd(retry, ok(retry))
            retryListener.callFailed(retry, ProtocolException("unexpected end of stream"))
            reloads.onFailed(B)
            advanceCoverClockBy(minute * 2)
            assertEquals(1, reloads.round(A))
            assertEquals(1, reloads.round(B))
        }

    private fun TestScope.advanceCoverClockBy(millis: Long) {
        ShadowSystemClock.advanceBy(Duration.ofMillis(millis))
        advanceTimeBy(millis)
        runCurrent()
    }

    private fun TestScope.startTracker(): ServerReachabilityTracker {
        val tracker = ServerReachabilityTracker(connectivity, CoroutineScope(UnconfinedTestDispatcher(testScheduler)))
        start(reachability = tracker)
        return tracker
    }

    private fun timeOutCover(tracker: ServerReachabilityTracker) {
        val timedOut = call(A)
        tracker.coverEventListenerFactory.create(timedOut).callFailed(timedOut, SocketTimeoutException())
    }

    private fun call(url: String): Call = OkHttpClient().newCall(Request.Builder().url(url).build())

    private fun ok(call: Call): Response =
        Response
            .Builder()
            .request(call.request())
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .header("Content-Length", "5")
            .message("OK")
            .build()

    private fun TestScope.start(
        onScreen: Boolean = true,
        reachability: ServerReachability = this@CoverReloadCoordinatorTest.reachability,
    ) {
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
