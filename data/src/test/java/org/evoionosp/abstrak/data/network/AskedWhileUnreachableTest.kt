package org.evoionosp.abstrak.data.network
import android.content.Context
import dagger.Lazy
import io.mockk.every
import io.mockk.mockk
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.SocketPolicy
import org.evoionosp.abstrak.data.audiobook.repository.AudiobookRepositoryImpl
import org.evoionosp.abstrak.data.connectivity.OfflineModeState
import org.evoionosp.abstrak.data.library.local.db.AbstrakDatabase
import org.evoionosp.abstrak.data.library.remote.api.AudiobookshelfLibraryServiceFactory
import org.evoionosp.abstrak.data.library.repository.LibraryRepositoryImpl
import org.evoionosp.abstrak.data.test.DownloadTestSessions
import org.evoionosp.abstrak.data.test.FakeConnectionSettingsStore
import org.evoionosp.abstrak.data.test.FakeConnectivityObserver
import org.evoionosp.abstrak.data.test.MockWebServerRule
import org.evoionosp.abstrak.data.test.TestDatabase
import org.evoionosp.abstrak.data.test.openLocalNetworkGate
import org.evoionosp.abstrak.domain.library.model.CatalogError
import org.evoionosp.abstrak.domain.library.model.DomainResult
import org.evoionosp.abstrak.domain.library.model.LibraryListRefresh
import org.evoionosp.abstrak.domain.server.AskedByUser
import org.evoionosp.abstrak.domain.session.SessionOwnership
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
 * What the user waits on while the server is out of reach, over the real clients and repositories: a pull to refresh's
 * library list and the details Play needs try once, at the short limit, and background work keeps its own.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AskedWhileUnreachableTest {
    @get:Rule
    val serverRule = MockWebServerRule()

    private val connectivity = FakeConnectivityObserver()
    private val reachability = ServerReachabilityTracker(connectivity, CoroutineScope(Dispatchers.Unconfined)) { 0L }
    private lateinit var database: AbstrakDatabase
    private lateinit var libraries: LibraryRepositoryImpl
    private lateinit var audiobooks: AudiobookRepositoryImpl

    @Before
    fun setUp() {
        database = TestDatabase.create()
        val clients =
            ManagedOkHttpClients(
                context = mockk<Context>(),
                connectionSettingsStore = FakeConnectionSettingsStore(),
                tokenAuthenticator = Lazy { mockk<TokenAuthenticator>() },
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
        markUnreachable()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `a pull to refresh against a server that never answers ends at the short limit, the server still out of reach`() {
        serverRule.server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        val (result, tookMillis) = timed { AskedByUser.run { libraries.refreshLibraries(serverRule.baseUrl(), "token") } }
        assertEquals(DomainResult.Failure(CatalogError.NETWORK), result)
        assertTrue("took $tookMillis ms", tookMillis < BACKGROUND)
        assertTrue(reachability.isUnreachable())
    }

    @Test
    fun `a pull to refresh against a server that answers succeeds, and the server is in reach again`() {
        serverRule.enqueueJson(200, """{"libraries": [{"id": "lib1", "name": "Audiobooks", "displayOrder": 1, "mediaType": "book"}]}""")
        val (result, _) = timed { AskedByUser.run { libraries.refreshLibraries(serverRule.baseUrl(), "token") } }
        assertEquals(DomainResult.Success(LibraryListRefresh.Ready), result)
        assertFalse(reachability.isUnreachable())
    }

    @Test
    fun `Play's details from a server that never answers fail at the short limit`() {
        serverRule.server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        val (result, tookMillis) =
            timed { AskedByUser.run { audiobooks.refreshAudiobookDetail(serverRule.baseUrl(), "token", "lib1", "book-1") } }
        assertEquals(DomainResult.Failure(CatalogError.NETWORK), result)
        assertTrue("took $tookMillis ms", tookMillis < BACKGROUND)
    }

    @Test
    fun `background work keeps its own limit while the server is out of reach`() {
        serverRule.server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        val (result, tookMillis) = timed { libraries.refreshLibraries(serverRule.baseUrl(), "token") }
        assertEquals(DomainResult.Failure(CatalogError.NETWORK), result)
        assertTrue("took $tookMillis ms", tookMillis >= BACKGROUND - 100L)
    }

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
        /** The short try's limit here, for 5 s, and the background's, for 20 s. */
        const val ASKED = 300L
        const val BACKGROUND = 1_500L
    }
}
