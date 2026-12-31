package org.evoionosp.abstrak.data.network
import io.mockk.mockk
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLHandshakeException
import kotlin.concurrent.thread
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.evoionosp.abstrak.data.test.FakeConnectivityObserver
import org.evoionosp.abstrak.data.test.MockWebServerRule
import org.evoionosp.abstrak.domain.audiobook.usecase.ResolveResumePositionUseCase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ServerReachabilityTrackerTest {
    @get:Rule
    val serverRule = MockWebServerRule()

    private val connectivity = FakeConnectivityObserver()
    private var now = 1_000L
    private val tracker = ServerReachabilityTracker(connectivity, CoroutineScope(Dispatchers.Unconfined)) { now }
    private val client =
        OkHttpClient
            .Builder()
            .eventListenerFactory(tracker.eventListenerFactory)
            .callTimeout(300L, TimeUnit.MILLISECONDS)
            .build()

    @Test
    fun `a request that times out makes the server unreachable, and the next Play doesn't wait for it`() {
        val resolveResume = ResolveResumePositionUseCase(mockk(), mockk(), tracker)
        assertEquals(ResolveResumePositionUseCase.SERVER_WAIT_MILLIS, resolveResume.serverWaitMillis())
        timeOut()
        assertTrue(tracker.isUnreachable())
        assertEquals(0L, resolveResume.serverWaitMillis())
    }

    @Test
    fun `the server stays unreachable for a minute, unless it answers first`() {
        timeOut()
        now += ServerReachabilityTracker.UNREACHABLE_FOR_MILLIS - 1
        assertTrue(tracker.isUnreachable())
        now += 1
        assertFalse(tracker.isUnreachable())
        timeOut()
        serverRule.server.enqueue(MockResponse().setResponseCode(500))
        call().execute().close()
        assertFalse(tracker.isUnreachable())
    }

    @Test
    fun `the network coming back makes the server reachable again`() {
        timeOut()
        connectivity.setConnected(false)
        assertTrue(tracker.isUnreachable())
        connectivity.setConnected(true)
        assertFalse(tracker.isUnreachable())
    }

    @Test
    fun `the server is said back in reach once it answers, or the network comes back, after being out of reach`() =
        runBlocking {
            val back = mutableListOf<Unit>()
            val following = launch(Dispatchers.Unconfined) { tracker.backInReach.collect { back += it } }
            serverRule.server.enqueue(MockResponse())
            call().execute().close()
            assertEquals("an answer while in reach changes nothing", 0, back.size)
            timeOut()
            serverRule.server.enqueue(MockResponse())
            call().execute().close()
            assertEquals(1, back.size)
            timeOut()
            connectivity.setConnected(false)
            connectivity.setConnected(true)
            assertEquals(2, back.size)
            following.cancel()
        }

    @Test
    fun `a minute out of reach that runs out with no answer is told once, and an answer after it is told still`() =
        runTest {
            val timed = timedTracker()
            val heard = listen(timed)
            val listener = timed.eventListenerFactory.create(bareCall())
            listener.callFailed(bareCall(), SocketTimeoutException("timeout"))
            advanceTimeBy(ServerReachabilityTracker.UNREACHABLE_FOR_MILLIS - 1)
            // another failure within the minute makes it a minute from then
            listener.callFailed(bareCall(), SocketTimeoutException("timeout"))
            advanceTimeBy(ServerReachabilityTracker.UNREACHABLE_FOR_MILLIS - 1)
            assertEquals(0, heard.lapses.size)
            advanceTimeBy(2L)
            assertEquals(1, heard.lapses.size)
            assertFalse(timed.isUnreachable())
            advanceTimeBy(5 * ServerReachabilityTracker.UNREACHABLE_FOR_MILLIS)
            assertEquals(1, heard.lapses.size)
            // the next answer, with the minute over and nothing asked meanwhile: an answer, though not back in reach
            listener.responseHeadersEnd(bareCall(), ok())
            assertEquals(1, heard.answers.size)
            assertEquals(0, heard.backInReach.size)
        }

    @Test
    fun `an answer within the minute out of reach ends it, with no lapse told`() =
        runTest {
            val timed = timedTracker()
            val heard = listen(timed)
            val listener = timed.eventListenerFactory.create(bareCall())
            listener.callFailed(bareCall(), SocketTimeoutException("timeout"))
            advanceTimeBy(10_000L)
            listener.responseHeadersEnd(bareCall(), ok())
            advanceTimeBy(5 * ServerReachabilityTracker.UNREACHABLE_FOR_MILLIS)
            assertEquals(listOf(Unit), heard.backInReach)
            assertEquals(listOf(Unit), heard.answers)
            assertEquals(0, heard.lapses.size)
        }

    private class Heard(
        val lapses: MutableList<Unit> = mutableListOf(),
        val answers: MutableList<Unit> = mutableListOf(),
        val backInReach: MutableList<Unit> = mutableListOf(),
    )

    /** A tracker on the test's clock, so its minute out of reach runs out as the test's time moves on. */
    private fun TestScope.timedTracker() =
        ServerReachabilityTracker(connectivity, CoroutineScope(UnconfinedTestDispatcher(testScheduler))) {
            1_000L +
                testScheduler.currentTime
        }

    private fun TestScope.listen(tracker: ServerReachabilityTracker): Heard {
        val heard = Heard()
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        backgroundScope.launch(dispatcher) { tracker.outOfReachLapsed.collect { heard.lapses += it } }
        backgroundScope.launch(dispatcher) { tracker.answers.collect { heard.answers += it } }
        backgroundScope.launch(dispatcher) { tracker.backInReach.collect { heard.backInReach += it } }
        return heard
    }

    private fun bareCall(): Call = OkHttpClient().newCall(Request.Builder().url("http://localhost/api/me").build())

    private fun ok(): Response =
        Response
            .Builder()
            .request(Request.Builder().url("http://localhost/api/me").build())
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .build()

    @Test
    fun `a connection refused makes the server unreachable`() {
        val gone = MockWebServer().apply { start() }
        val url = gone.url("/api/me")
        gone.shutdown()
        assertThrows(ConnectException::class.java) { client.newCall(Request.Builder().url(url).build()).execute() }
        assertTrue(tracker.isUnreachable())
    }

    @Test
    fun `a request its caller cancels, and one offline mode stops, say nothing of the server`() {
        serverRule.server.enqueue(MockResponse().setHeadersDelay(1L, TimeUnit.SECONDS))
        val cancelled = call()
        thread {
            Thread.sleep(100L)
            cancelled.cancel()
        }
        assertThrows(IOException::class.java) { cancelled.execute() }
        assertFalse(tracker.isUnreachable())
        val offline = client.newBuilder().addInterceptor(OfflineModeInterceptor { true }).build()
        assertThrows(OfflineModeException::class.java) {
            offline.newCall(Request.Builder().url(serverRule.server.url("/api/me")).build()).execute()
        }
        assertFalse(tracker.isUnreachable())
    }

    @Test
    fun `timeouts and connections that can't be made mean unreachable, and a secure connection failing doesn't`() {
        assertTrue(InterruptedIOException("timeout").meansUnreachable(isCanceled = true))
        assertTrue(SocketTimeoutException().meansUnreachable(isCanceled = false))
        assertTrue(UnknownHostException().meansUnreachable(isCanceled = false))
        assertFalse(IOException("Canceled").meansUnreachable(isCanceled = true))
        assertFalse(ConnectException().meansUnreachable(isCanceled = true))
        assertFalse(SSLHandshakeException("handshake").meansUnreachable(isCanceled = false))
    }

    private fun call() = client.newCall(Request.Builder().url(serverRule.server.url("/api/me")).build())

    private fun timeOut() {
        serverRule.server.enqueue(MockResponse().setHeadersDelay(1L, TimeUnit.SECONDS))
        assertThrows(InterruptedIOException::class.java) { call().execute() }
    }
}
