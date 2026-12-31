package org.evoionosp.abstrak.data.network
import android.content.Context
import app.cash.turbine.test
import dagger.Lazy
import io.mockk.every
import io.mockk.mockk
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.evoionosp.abstrak.data.connectivity.OfflineModeState
import org.evoionosp.abstrak.data.library.remote.api.AudiobookshelfLibraryApiService
import org.evoionosp.abstrak.data.library.remote.api.AudiobookshelfLibraryServiceFactory
import org.evoionosp.abstrak.data.test.DownloadTestSessions
import org.evoionosp.abstrak.data.test.FakeConnectionSettingsStore
import org.evoionosp.abstrak.data.test.FakeConnectivityObserver
import org.evoionosp.abstrak.data.test.downloadTestSession
import org.evoionosp.abstrak.data.test.openLocalNetworkGate
import org.evoionosp.abstrak.domain.connection.model.ConnectionSettings
import org.evoionosp.abstrak.domain.connection.model.ServerRequestHeader
import org.evoionosp.abstrak.domain.server.AskedByUser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Invocation

class ManagedOkHttpClientsTest {
    private val store = FakeConnectionSettingsStore()
    private val sessions = DownloadTestSessions()
    private var isOffline = false
    private val offlineMode = mockk<OfflineModeState> { every { awaitIsEnabled() } answers { isOffline } }
    private val reachability = ServerReachabilityTracker(FakeConnectivityObserver(), CoroutineScope(Dispatchers.Unconfined)) { 0L }

    private fun newHolder(limits: ServerCallLimits = ServerCallLimits()): ManagedOkHttpClients =
        ManagedOkHttpClients(
            context = mockk<Context>(),
            connectionSettingsStore = store,
            tokenAuthenticator = Lazy { mockk<TokenAuthenticator>() },
            sessionStore = sessions,
            offlineModeState = offlineMode,
            applicationScope = CoroutineScope(SupervisorJob()),
            ioDispatcher = Dispatchers.Unconfined,
            reachability = reachability,
            limits = limits,
            localNetworkGate = openLocalNetworkGate(),
        )

    @Test
    fun `a small request to the API is let go at its limit, a library's books get theirs, and a download none`() {
        val server = MockWebServer().apply { start() }
        try {
            val limits =
                ServerCallLimits(
                    small = CallLimit(connectMillis = 1_000L, readMillis = 1_000L, callMillis = 300L),
                    librarySync = CallLimit(connectMillis = 1_000L, readMillis = 3_000L, callMillis = 5_000L),
                    askedWhileUnreachable = CallLimit(connectMillis = 100L, readMillis = 100L, callMillis = 100L),
                )
            val holder = newHolder(limits)
            val service = AudiobookshelfLibraryServiceFactory(holder).create(server.url("/").toString())
            repeat(3) { server.enqueue(MockResponse().setHeadersDelay(600L, TimeUnit.MILLISECONDS).setBody("""{"results": []}""")) }
            assertThrows(InterruptedIOException::class.java) { runBlocking { service.meProgress("Bearer token") } }
            assertEquals(emptyList<Any>(), runBlocking { service.libraryItems("Bearer token", "lib-1") }.results)
            val download = holder.apiCallFactory.newCall(Request.Builder().url(server.url("/audio/1.mp3")).build())
            assertEquals(0L, download.timeout().timeoutNanos())
            download.execute().use { assertTrue(it.isSuccessful) }
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `the standard limits are 20 seconds for a small request and 5 minutes for a library's books`() {
        val holder = newHolder()
        val small = invocationRequest("meProgress", "Bearer token")
        val library = invocationRequest("libraryItems", "Bearer token", "lib-1", 0, 0, 1, 0)
        assertEquals(20_000L, holder.apiCallFactory.limitOf(small))
        assertEquals(300_000L, holder.apiCallFactory.limitOf(library))
        assertEquals(20_000L, holder.authCallFactory.limitOf(small))
        assertEquals(0L, holder.apiCallFactory.limitOf(Request.Builder().url("http://127.0.0.1:9/api/items/1/cover").build()))
    }

    @Test
    fun `while the server is out of reach, a request the user waits on gets 5 seconds, and background ones keep theirs`() {
        val holder = newHolder()
        val small = invocationRequest("meProgress", "Bearer token")
        val library = invocationRequest("libraryItems", "Bearer token", "lib-1", 0, 0, 1, 0)
        val cover = Request.Builder().url("http://127.0.0.1:9/api/items/1/cover").build()
        // the server answers: what the user asked for waits as long as anything
        assertEquals(20_000L, asked { holder.apiCallFactory.limitOf(small) })
        reachability.markUnreachable()
        assertEquals(5_000L, asked { holder.apiCallFactory.limitOf(small) })
        assertEquals(5_000L, asked { holder.apiCallFactory.limitOf(library) })
        assertEquals(5_000L, asked { holder.authCallFactory.limitOf(small) })
        assertEquals(0L, asked { holder.apiCallFactory.limitOf(cover) })
        assertEquals(20_000L, holder.apiCallFactory.limitOf(small))
        assertEquals(300_000L, holder.apiCallFactory.limitOf(library))
        assertEquals(20_000L, holder.authCallFactory.limitOf(small))
    }

    @Test
    fun `a request the user waits on while the server is out of reach tries once, briefly, and an answer ends it`() {
        val server = MockWebServer().apply { start() }
        try {
            val limits =
                ServerCallLimits(
                    small = CallLimit(connectMillis = 5_000L, readMillis = 5_000L, callMillis = 5_000L),
                    librarySync = CallLimit(connectMillis = 5_000L, readMillis = 5_000L, callMillis = 5_000L),
                    askedWhileUnreachable = CallLimit(connectMillis = 300L, readMillis = 300L, callMillis = 300L),
                )
            val service = AudiobookshelfLibraryServiceFactory(newHolder(limits)).create(server.url("/").toString())
            reachability.markUnreachable()
            server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
            val startedAt = System.nanoTime()
            assertThrows(InterruptedIOException::class.java) { asked { service.meProgress("Bearer token") } }
            assertTrue(System.nanoTime() - startedAt < TimeUnit.SECONDS.toNanos(3))
            assertTrue(reachability.isUnreachable())
            server.enqueue(MockResponse().setBody("""{"mediaProgress": []}"""))
            assertEquals(emptyList<Any>(), asked { service.meProgress("Bearer token") }.mediaProgress)
            assertFalse(reachability.isUnreachable())
        } finally {
            server.shutdown()
        }
    }

    /** Runs [block] as what the user asked for. */
    private fun <T> asked(block: suspend () -> T): T = runBlocking { AskedByUser.run(block) }

    /** As a request timing out does. */
    private fun ServerReachabilityTracker.markUnreachable() {
        val call = OkHttpClient().newCall(Request.Builder().url("http://127.0.0.1:9/").build())
        eventListenerFactory.create(call).callFailed(call, SocketTimeoutException("timeout"))
    }

    private fun Call.Factory.limitOf(request: Request): Long = newCall(request).timeout().timeoutNanos() / 1_000_000L

    /** A request as Retrofit makes it from the library service's [method], tagged with its invocation. */
    private fun invocationRequest(
        method: String,
        vararg arguments: Any,
    ): Request {
        val serviceMethod = AudiobookshelfLibraryApiService::class.java.methods.first { it.name == method }
        return Request
            .Builder()
            .url("http://127.0.0.1:9/api")
            .tag(Invocation::class.java, Invocation.of(serviceMethod, arguments.toList()))
            .build()
    }

    @Test
    fun `a cover that fails after its headers cannot trigger another cover retry`() =
        runBlocking {
            MockWebServer().use { server ->
                val holder = newHolder()
                val cover = Request.Builder().url(server.url("/api/items/1/cover")).build()
                reachability.markUnreachable()
                reachability.answers.test {
                    server.enqueue(MockResponse())
                    holder.apiCallFactory
                        .newCall(cover)
                        .execute()
                        .close()
                    awaitItem()
                    assertFalse(reachability.isUnreachable())

                    val partial =
                        MockResponse()
                            .setBody("an incomplete cover")
                            .setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY)
                    server.enqueue(partial)
                    holder.coverCallFactory.newCall(cover).execute().use { response ->
                        assertTrue(response.isSuccessful)
                        assertThrows(IOException::class.java) { response.body.bytes() }
                    }
                    expectNoEvents()
                }
            }
        }

    @Test
    fun `a cover that finishes its body after a timeout confirms recovery once`() =
        runBlocking {
            MockWebServer().use { server ->
                val holder = newHolder()
                val request = Request.Builder().url(server.url("/api/items/1/cover")).build()
                reachability.answers.test {
                    server.enqueue(MockResponse().setBody("cover"))
                    holder.coverCallFactory.newCall(request).execute().use { response ->
                        reachability.markUnreachable()
                        assertThrows(ServerOutOfReachException::class.java) { holder.coverCallFactory.newCall(request).execute() }
                        expectNoEvents()
                        assertEquals("cover", response.body.string())
                        awaitItem()
                        assertFalse(reachability.isUnreachable())
                    }
                    server.enqueue(MockResponse().setBody("another cover"))
                    holder.coverCallFactory.newCall(request).execute().use { response ->
                        assertEquals("another cover", response.body.string())
                    }
                    expectNoEvents()
                }
            }
        }

    @Test
    fun `covers and streams go out with the session's current token, and other requests only with their own`() {
        val server = MockWebServer().apply { start() }
        try {
            val holder = newHolder()
            val request = Request.Builder().url(server.url("/api/items/book-1/cover")).build()

            fun tokenSentBy(calls: Call.Factory): String? {
                server.enqueue(MockResponse())
                calls.newCall(request).execute().close()
                return server.takeRequest().getHeader("Authorization")
            }
            val signedIn = downloadTestSession.copy(baseUrl = server.url("/").toString())
            runBlocking { sessions.saveSession(signedIn) }
            assertEquals("Bearer tok", tokenSentBy(holder.coverCallFactory))
            runBlocking { sessions.saveSession(signedIn.copy(accessToken = "refreshed")) }
            assertEquals("Bearer refreshed", tokenSentBy(holder.streamCallFactory))
            assertNull(tokenSentBy(holder.apiCallFactory))
            assertNull(tokenSentBy(holder.authCallFactory))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `clients carry the headers interceptor`() {
        val holder = newHolder()
        assertTrue(holder.apiClient.interceptors.any { it is ConnectionHeadersInterceptor })
        assertTrue(holder.authClient.interceptors.any { it is ConnectionHeadersInterceptor })
    }

    @Test
    fun `clients fail every request while offline mode is on, before it leaves the device`() {
        val holder = newHolder()
        assertTrue(holder.apiClient.interceptors.first() is OfflineModeInterceptor)
        assertTrue(holder.authClient.interceptors.first() is OfflineModeInterceptor)
        isOffline = true
        val request = Request.Builder().url("http://127.0.0.1:9/api/libraries").build()
        assertThrows(OfflineModeException::class.java) { holder.apiClient.newCall(request).execute() }
        assertThrows(OfflineModeException::class.java) { holder.authClient.newCall(request).execute() }
    }

    @Test
    fun `security change rebuilds both clients`() {
        val holder = newHolder()
        val firstApi = holder.apiClient
        val firstAuth = holder.authClient
        emit(storeCurrent().copy(bypassSsl = true))
        assertNotSame(firstApi, holder.apiClient)
        assertNotSame(firstAuth, holder.authClient)
    }

    @Test
    fun `headers only change keeps existing clients`() {
        val holder = newHolder()
        val firstApi = holder.apiClient
        emit(storeCurrent().copy(customHeaders = listOf(ServerRequestHeader("X-K", "v"))))
        assertSame(firstApi, holder.apiClient)
    }

    @Test
    fun `the call factories follow a rebuild, so what holds them never goes stale`() {
        val holder = newHolder()
        val request = Request.Builder().url("http://127.0.0.1:9/api/libraries").build()
        val before = holder.apiClient
        emit(storeCurrent().copy(bypassSsl = true))
        assertNotSame(before, holder.apiClient)
        // offline mode, which every client checks first, fails the call without a request
        isOffline = true
        assertThrows(OfflineModeException::class.java) { holder.apiCallFactory.newCall(request).execute() }
        assertThrows(OfflineModeException::class.java) { holder.authCallFactory.newCall(request).execute() }
    }

    @Test
    fun `building services while the clients rebuild on another thread never deadlocks`() {
        val holder = newHolder()
        val factory =
            org.evoionosp.abstrak.data.library.remote.api
                .AudiobookshelfLibraryServiceFactory(holder)
        val rebuilds = Thread { repeat(200) { i -> emit(storeCurrent().copy(bypassSsl = i % 2 == 0)) } }
        val builds = Thread { repeat(200) { i -> factory.create("http://server-$i.example/") } }
        listOf(rebuilds, builds).forEach {
            it.isDaemon = true
            it.start()
        }
        listOf(rebuilds, builds).forEach { it.join(10_000) }
        assertTrue("both threads finished", listOf(rebuilds, builds).none { it.isAlive })
    }

    private fun storeCurrent(): ConnectionSettings = runBlocking { store.settings.first() }

    private fun emit(settings: ConnectionSettings) {
        store.emit(settings)
    }
}
