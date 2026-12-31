package org.evoionosp.abstrak.data.network
import android.content.Context
import dagger.Lazy
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import org.evoionosp.abstrak.data.audiobook.repository.AudiobookRepositoryImpl
import org.evoionosp.abstrak.data.audiobook.repository.ProgressRepositoryImpl
import org.evoionosp.abstrak.data.auth.remote.api.LoginServiceFactory
import org.evoionosp.abstrak.data.auth.repository.AuthRepositoryImpl
import org.evoionosp.abstrak.data.connectivity.OfflineModeState
import org.evoionosp.abstrak.data.library.local.db.AbstrakDatabase
import org.evoionosp.abstrak.data.library.local.entity.LibraryEntity
import org.evoionosp.abstrak.data.library.remote.api.AudiobookshelfLibraryServiceFactory
import org.evoionosp.abstrak.data.library.repository.LibraryRepositoryImpl
import org.evoionosp.abstrak.data.test.DownloadTestSessions
import org.evoionosp.abstrak.data.test.FakeConnectionSettingsStore
import org.evoionosp.abstrak.data.test.FakeConnectivityObserver
import org.evoionosp.abstrak.data.test.MockWebServerRule
import org.evoionosp.abstrak.data.test.TestDatabase
import org.evoionosp.abstrak.data.test.openLocalNetworkGate
import org.evoionosp.abstrak.domain.auth.SessionRefreshCoordinator
import org.evoionosp.abstrak.domain.auth.TokenRefreshResult
import org.evoionosp.abstrak.domain.auth.model.LoginData
import org.evoionosp.abstrak.domain.auth.model.LoginResult
import org.evoionosp.abstrak.domain.auth.repository.AuthRepository
import org.evoionosp.abstrak.domain.catalog.CatalogRefreshTracker
import org.evoionosp.abstrak.domain.catalog.usecase.RefreshHomeCatalogResult
import org.evoionosp.abstrak.domain.catalog.usecase.RefreshHomeCatalogUseCase
import org.evoionosp.abstrak.domain.library.model.CatalogError
import org.evoionosp.abstrak.domain.library.model.DomainResult
import org.evoionosp.abstrak.domain.library.model.LibraryListRefresh
import org.evoionosp.abstrak.domain.library.usecase.SyncLibraryBooksUseCase
import org.evoionosp.abstrak.domain.server.AskedByUser
import org.evoionosp.abstrak.domain.session.LoginSession
import org.evoionosp.abstrak.domain.session.SessionOwnership
import org.evoionosp.abstrak.domain.session.SessionStore
import org.evoionosp.abstrak.domain.session.usecase.GetValidSessionUseCase
import org.evoionosp.abstrak.domain.time.WallClock
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A server that accepts connections and never answers, as a frozen one does, over the real clients and repositories:
 * covers that hang never hold the API back, and a pull to refresh ends at the short limit.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HungServerTest {
    @get:Rule
    val serverRule = MockWebServerRule()

    private val connectivity = FakeConnectivityObserver()
    private val reachability = ServerReachabilityTracker(connectivity, CoroutineScope(Dispatchers.Unconfined)) { 0L }

    /** What reached the server, and when, on the test's clock. */
    private val arrived = ConcurrentLinkedQueue<Pair<String, Long>>()
    private val startedAtNanos = System.nanoTime()

    /** Paths the server answers; every other request hangs. */
    private val answered = mutableMapOf<String, String>()
    private lateinit var database: AbstrakDatabase
    private lateinit var clients: ManagedOkHttpClients
    private val authenticator: TokenAuthenticator = mockk()
    private lateinit var libraries: LibraryRepositoryImpl
    private lateinit var audiobooks: AudiobookRepositoryImpl
    private lateinit var progress: ProgressRepositoryImpl

    @Before
    fun setUp() {
        serverRule.server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val path = request.path.orEmpty()
                    arrived += path to TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAtNanos)
                    val body = answered[path.substringBefore('?')] ?: return MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE)
                    return MockResponse().setBody(body).addHeader("Content-Type", "application/json")
                }
            }
        database = TestDatabase.create()
        clients =
            ManagedOkHttpClients(
                context = mockk<Context>(),
                connectionSettingsStore = FakeConnectionSettingsStore(),
                tokenAuthenticator = Lazy { authenticator },
                sessionStore = DownloadTestSessions(),
                offlineModeState = mockk<OfflineModeState> { every { awaitIsEnabled() } returns false },
                applicationScope = CoroutineScope(SupervisorJob()),
                ioDispatcher = Dispatchers.Unconfined,
                reachability = reachability,
                limits =
                    ServerCallLimits(
                        small = CallLimit(connectMillis = BACKGROUND, readMillis = BACKGROUND, callMillis = BACKGROUND),
                        librarySync = CallLimit(connectMillis = BACKGROUND, readMillis = BACKGROUND, callMillis = BACKGROUND),
                        askedWhileUnreachable = CallLimit(connectMillis = ASKED, readMillis = ASKED, callMillis = ASKED),
                        cover = CallLimit(connectMillis = COVER, readMillis = COVER, callMillis = COVER),
                        stream = CallLimit(connectMillis = ASKED, readMillis = ASKED, callMillis = 0L),
                    ),
                localNetworkGate = openLocalNetworkGate(),
            )
        val services = AudiobookshelfLibraryServiceFactory(clients)
        libraries =
            LibraryRepositoryImpl(
                database = database,
                libraryDao = database.libraryDao(),
                audiobookDao = database.audiobookDao(),
                syncStateDao = database.librarySyncStateDao(),
                serviceFactory = services,
                connectivityObserver = connectivity,
                ioDispatcher = Dispatchers.IO,
                sessionOwnership = SessionOwnership { true },
                serverReachability = reachability,
            )
        audiobooks =
            AudiobookRepositoryImpl(
                database = database,
                audiobookDao = database.audiobookDao(),
                audiobookDetailDao = database.audiobookDetailDao(),
                bookProgressDao = database.bookProgressDao(),
                syncStateDao = database.librarySyncStateDao(),
                serviceFactory = services,
                connectivityObserver = connectivity,
                ioDispatcher = Dispatchers.IO,
                sessionOwnership = SessionOwnership { true },
                clock = WallClock { 0L },
                serverReachability = reachability,
            )
        progress =
            ProgressRepositoryImpl(
                database = database,
                bookProgressDao = database.bookProgressDao(),
                pendingProgressDao = database.pendingProgressDao(),
                serviceFactory = services,
                connectivityObserver = connectivity,
                ioDispatcher = Dispatchers.IO,
                sessionOwnership = SessionOwnership { true },
                clock = WallClock { 0L },
                serverReachability = reachability,
            )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `covers that hang never hold the API's requests back`() {
        answered["/api/libraries"] = """{"libraries": [{"id": "lib1", "name": "Books", "displayOrder": 1, "mediaType": "book"}]}"""
        // the first request of a test pays for loading the clients and the database
        timed { libraries.refreshLibraries(serverRule.baseUrl(), "token") }
        hangCovers()
        val (result, tookMillis) = timed { libraries.refreshLibraries(serverRule.baseUrl(), "token") }
        assertEquals(DomainResult.Success(LibraryListRefresh.Ready), result)
        assertTrue("took $tookMillis ms", tookMillis < ASKED)
    }

    @Test
    fun `a cover that never comes is let go at its limit`() {
        val call = clients.coverCallFactory.newCall(Request.Builder().url(serverRule.server.url("/api/items/b1/cover")).build())
        val (failure, tookMillis) = timed { runCatching { call.execute() }.exceptionOrNull() }
        assertTrue("$failure", failure is InterruptedIOException)
        assertTrue("took $tookMillis ms", tookMillis in COVER - 100L until BACKGROUND)
    }

    @Test
    fun `a stream the server never sends is let go at its read limit, never waiting behind covers`() {
        hangCovers()
        val call = clients.streamCallFactory.newCall(Request.Builder().url(serverRule.server.url("/api/items/b1/file/1")).build())
        assertEquals("no limit on the whole call: a track takes as long as it takes", 0L, call.timeout().timeoutNanos())
        val failed = CompletableDeferred<IOException>()
        val startedAt = System.nanoTime()
        // as Media3 asks for it, on the client's dispatcher
        call.enqueue(
            object : Callback {
                override fun onFailure(
                    call: Call,
                    e: IOException,
                ) {
                    failed.complete(e)
                }

                override fun onResponse(
                    call: Call,
                    response: Response,
                ) = response.close()
            },
        )
        val failure = runBlocking { withTimeout(BACKGROUND) { failed.await() } }
        val tookMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt)
        assertTrue("$failure", failure is SocketTimeoutException)
        assertTrue("took $tookMillis ms", tookMillis in ASKED - 50L until COVER)
        assertTrue(reachability.isUnreachable())
    }

    @Test
    fun `while the server is out of reach, a cover fails at once without asking it`() {
        markUnreachable()
        val call = clients.coverCallFactory.newCall(Request.Builder().url(serverRule.server.url("/api/items/b1/cover")).build())
        val (failure, tookMillis) = timed { runCatching { call.execute() }.exceptionOrNull() }
        assertTrue("$failure", failure is ServerOutOfReachException)
        assertTrue("took $tookMillis ms", tookMillis < ASKED)
        assertEquals(0, serverRule.server.requestCount)
        // a refusal on the device says nothing of the server: it stays out of reach as long as it was
        assertTrue(reachability.isUnreachable())
    }

    @Test
    fun `a pull to refresh against a hung server ends at the short limit while covers hang, and never asks for the books`() {
        runBlocking { database.libraryDao().upsertLibraries(listOf(LibraryEntity("lib1", "Books", 1, isSelected = true))) }
        // asked for before anything found the server out of reach, as at a launch against a frozen server
        hangCovers()
        markUnreachable()
        val (result, tookMillis) = timed { refreshHome()(true) }
        assertEquals(RefreshHomeCatalogResult.Failure(CatalogError.NETWORK), result)
        assertTrue("took $tookMillis ms", tookMillis in ASKED - 50L until BACKGROUND)
        val list = arrivalOf("/api/libraries")
        val progress = arrivalOf("/api/me")
        // asked for together, not one after the other
        assertTrue("the list at $list ms, every book's progress at $progress ms", abs(list - progress) < ASKED / 2)
        assertTrue("$arrived", arrived.none { (path, _) -> path.startsWith("/api/libraries/lib1/items") })
    }

    @Test
    fun `a pull to refresh with an expired token stops at the short renewal limit when the server hangs`() {
        val session =
            LoginSession("token", "refresh", "user-1", "demo", serverRule.baseUrl(), accessTokenExpiresAtEpochSeconds = 1L)
        val store = mockk<SessionStore> { every { this@mockk.session } returns flowOf(session) }
        val auth = AuthRepositoryImpl(LoginServiceFactory(clients), connectivity, Dispatchers.IO)
        val validSession = GetValidSessionUseCase(store, SessionRefreshCoordinator(store, auth, reachability))
        markUnreachable()

        val (result, tookMillis) = timed { refreshHome(validSession)(true) }
        assertEquals(RefreshHomeCatalogResult.Failure(CatalogError.NETWORK), result)
        assertTrue("took $tookMillis ms", tookMillis in ASKED - 50L until BACKGROUND)
        assertEquals(listOf("/auth/refresh"), arrived.map { it.first })
    }

    @Test
    fun `a late 401 only waits the rest of the short call budget for a background renewal`() =
        runBlocking {
            val rotationStarted = CompletableDeferred<Unit>()
            val rotationAnswer = CompletableDeferred<LoginResult>()
            val auth = mockk<AuthRepository>()
            coEvery { auth.refreshSession(any(), any()) } coAnswers {
                rotationStarted.complete(Unit)
                rotationAnswer.await()
            }
            val session = LoginSession("old", "refresh", "user-1", "demo", serverRule.baseUrl())
            val store = mockk<SessionStore>()
            every { store.session } returns flowOf(session)
            coEvery { store.replaceSessionIfCurrent(any(), any()) } returns true
            val coordinator = SessionRefreshCoordinator(store, auth, reachability)
            val realAuthenticator = TokenAuthenticator(coordinator, CoroutineScope(coroutineContext + Dispatchers.Default))
            val authAt = AtomicLong()
            every { authenticator.authenticate(any(), any()) } answers {
                authAt.set(System.nanoTime())
                val response = secondArg<Response>()
                checkNotNull(response.request.tag(ShortServerTry::class.java))
                realAuthenticator.authenticate(firstArg(), response)
            }
            val warm = AudiobookshelfLibraryServiceFactory(clients).create(serverRule.baseUrl())
            answered["/api/libraries"] = """{"libraries": []}"""
            warm.libraries("Bearer old")
            serverRule.server.dispatcher =
                object : Dispatcher() {
                    override fun dispatch(request: RecordedRequest): MockResponse =
                        MockResponse().setResponseCode(401).setHeadersDelay(ASKED * 2 / 3, TimeUnit.MILLISECONDS)
                }
            val rotation = async { coordinator.refresh("old") }
            rotationStarted.await()
            markUnreachable()
            assertTrue(reachability.isUnreachable())
            val started = System.nanoTime()
            val release =
                async {
                    delay(ASKED * 3)
                    rotationAnswer.complete(LoginResult.Success(LoginData("new", "refresh-2", "user-1")))
                }
            try {
                val failure =
                    AskedByUser.run {
                        runCatching { warm.libraries("Bearer old") }.exceptionOrNull()
                    }
                val elapsed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started)
                val before401 = TimeUnit.NANOSECONDS.toMillis(authAt.get() - started)
                assertTrue("took $elapsed ms, 401 after $before401 ms: $failure", elapsed in ASKED - 100 until ASKED * 2)
                assertTrue(failure is IOException || failure is retrofit2.HttpException)
                assertTrue(before401 >= ASKED / 2)
                assertFalse(rotation.isCompleted)
            } finally {
                release.cancel()
                rotationAnswer.complete(LoginResult.Success(LoginData("new", "refresh-2", "user-1")))
            }
            assertTrue(rotation.await() is TokenRefreshResult.Refreshed)
        }

    /** More covers than OkHttp runs to a host at a time, every one of them hanging. */
    private fun hangCovers() {
        repeat(COVERS) { index ->
            clients.coverCallFactory
                .newCall(Request.Builder().url(serverRule.server.url("/api/items/book-$index/cover?width=400")).build())
                .enqueue(
                    object : Callback {
                        override fun onFailure(
                            call: Call,
                            e: IOException,
                        ) = Unit

                        override fun onResponse(
                            call: Call,
                            response: Response,
                        ) = response.close()
                    },
                )
        }
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (arrived.count { "/cover" in it.first } < MAX_REQUESTS_PER_HOST) {
            check(System.nanoTime() < deadline) { "the covers didn't reach the server" }
            Thread.sleep(10)
        }
    }

    private fun refreshHome(getValidSession: GetValidSessionUseCase = validSessionOnDevice()): RefreshHomeCatalogUseCase =
        RefreshHomeCatalogUseCase(
            getValidSessionUseCase = getValidSession,
            libraryRepository = libraries,
            syncLibraryBooksUseCase = SyncLibraryBooksUseCase(audiobooks, reachability, WallClock { 0L }),
            progressRepository = progress,
            refreshTracker = CatalogRefreshTracker(),
            serverReachability = reachability,
        )

    private fun validSessionOnDevice(): GetValidSessionUseCase {
        val session = LoginSession("token", "refresh", "user-1", "demo", serverRule.baseUrl(), signInId = "sign-in-1")
        val store = mockk<SessionStore> { every { this@mockk.session } returns flowOf(session) }
        return GetValidSessionUseCase(store, mockk<SessionRefreshCoordinator>())
    }

    private fun arrivalOf(path: String): Long = arrived.first { it.first.substringBefore('?') == path }.second

    private fun <T> timed(block: suspend () -> T): Pair<T, Long> {
        val startedAt = System.nanoTime()
        val result = runBlocking { block() }
        return result to TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt)
    }

    /** As a request timing out does. */
    private fun markUnreachable() {
        val call = OkHttpClient().newCall(Request.Builder().url("http://127.0.0.1:9/").build())
        reachability.eventListenerFactory.create(call).callFailed(call, SocketTimeoutException("timeout"))
    }

    private companion object {
        /** The short try's limit here, for 5 s, the background's, for 20 s, and a cover's, for 15 s. */
        const val ASKED = 600L
        const val BACKGROUND = 4_000L
        const val COVER = 2_000L

        /** OkHttp's own limit: requests to one host its dispatcher runs at a time. */
        const val MAX_REQUESTS_PER_HOST = 5
        const val COVERS = 6
    }
}
