package org.evoionosp.abstrak.data.network
import android.content.Context
import dagger.Lazy
import io.mockk.every
import io.mockk.mockk
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl
import okhttp3.Request
import org.evoionosp.abstrak.data.audiobook.repository.AudiobookRepositoryImpl
import org.evoionosp.abstrak.data.connectivity.OfflineModeState
import org.evoionosp.abstrak.data.library.local.db.AbstrakDatabase
import org.evoionosp.abstrak.data.library.remote.api.AudiobookshelfLibraryServiceFactory
import org.evoionosp.abstrak.data.library.repository.LibraryRepositoryImpl
import org.evoionosp.abstrak.data.server.remote.api.ServerCheckServiceFactory
import org.evoionosp.abstrak.data.server.repository.ServerRepositoryImpl
import org.evoionosp.abstrak.data.test.DownloadTestSessions
import org.evoionosp.abstrak.data.test.FakeConnectionSettingsStore
import org.evoionosp.abstrak.data.test.FakeConnectivityObserver
import org.evoionosp.abstrak.data.test.MockWebServerRule
import org.evoionosp.abstrak.data.test.TestDatabase
import org.evoionosp.abstrak.data.test.localNetworkGate
import org.evoionosp.abstrak.domain.library.model.CatalogError
import org.evoionosp.abstrak.domain.library.model.DomainResult
import org.evoionosp.abstrak.domain.library.model.LibraryListRefresh
import org.evoionosp.abstrak.domain.server.model.ServerCheckResult
import org.evoionosp.abstrak.domain.server.model.ServerError
import org.evoionosp.abstrak.domain.session.SessionOwnership
import org.evoionosp.abstrak.domain.time.WallClock
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A server on the local network while Android 17 holds back the app's requests to it, over the real clients and
 * repositories: every request fails at once with its own error, reaching nothing and leaving the server in reach, and
 * once access is granted the same clients reach it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LocalNetworkAccessTest {
    @get:Rule
    val serverRule = MockWebServerRule()

    private var granted = false
    private var serverAddress = "192.168.1.10"
    private val gate = localNetworkGate(granted = { granted }, serverAddress = { serverAddress })
    private val reachability = ServerReachabilityTracker(FakeConnectivityObserver(), CoroutineScope(Dispatchers.Unconfined)) { 0L }
    private lateinit var database: AbstrakDatabase
    private lateinit var clients: ManagedOkHttpClients
    private lateinit var libraries: LibraryRepositoryImpl
    private lateinit var audiobooks: AudiobookRepositoryImpl

    /** The test server by a host name, which the gate here resolves to [serverAddress]: by default, the phone's Wi-Fi subnet. */
    private val serverByName: HttpUrl
        get() =
            serverRule.server
                .url("/")
                .newBuilder()
                .host("localhost")
                .build()

    @Before
    fun setUp() {
        database = TestDatabase.create()
        clients =
            ManagedOkHttpClients(
                context = mockk<Context>(),
                connectionSettingsStore = FakeConnectionSettingsStore(),
                tokenAuthenticator = Lazy { mockk<TokenAuthenticator>() },
                sessionStore = DownloadTestSessions(),
                offlineModeState = mockk<OfflineModeState> { every { awaitIsEnabled() } returns false },
                applicationScope = CoroutineScope(SupervisorJob()),
                ioDispatcher = Dispatchers.Unconfined,
                reachability = reachability,
                limits = ServerCallLimits(),
                localNetworkGate = gate,
            )
        val services = AudiobookshelfLibraryServiceFactory(clients)
        libraries =
            LibraryRepositoryImpl(
                database = database,
                libraryDao = database.libraryDao(),
                audiobookDao = database.audiobookDao(),
                syncStateDao = database.librarySyncStateDao(),
                serviceFactory = services,
                connectivityObserver = FakeConnectivityObserver(),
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
                connectivityObserver = FakeConnectivityObserver(),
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
    fun `without access, a request fails at once with its own error, reaching nothing, and the server stays in reach`() {
        val (result, tookMillis) = timed { libraries.refreshLibraries(serverByName.toString(), "token") }
        assertEquals(DomainResult.Failure(CatalogError.LOCAL_NETWORK_ACCESS), result)
        assertTrue("took $tookMillis ms", tookMillis < FAST_MILLIS)
        assertEquals(0, serverRule.server.requestCount)
        assertFalse(reachability.isUnreachable())
        assertTrue(gate.refusing.value)
    }

    @Test
    fun `a book's details, a download or a stream, and the server check are turned away the same way`() {
        val details = timed { audiobooks.refreshAudiobookDetail(serverByName.toString(), "token", "lib1", "book-1") }.first
        assertEquals(DomainResult.Failure(CatalogError.LOCAL_NETWORK_ACCESS), details)
        val stream = clients.apiCallFactory.newCall(Request.Builder().url(serverByName.resolve("/api/items/book-1/file/1")!!).build())
        assertThrows(LocalNetworkAccessException::class.java) { stream.execute() }
        val check =
            ServerRepositoryImpl(ServerCheckServiceFactory(clients), FakeConnectivityObserver(), Dispatchers.Unconfined)
        assertEquals(ServerCheckResult.Failure(ServerError.LOCAL_NETWORK_ACCESS), runBlocking { check.ping(serverByName.toString()) })
        assertEquals(0, serverRule.server.requestCount)
        assertFalse(reachability.isUnreachable())
    }

    @Test
    fun `once access is granted, the same clients reach the server`() {
        assertEquals(
            DomainResult.Failure(CatalogError.LOCAL_NETWORK_ACCESS),
            timed { libraries.refreshLibraries(serverByName.toString(), "token") }.first,
        )
        granted = true
        serverRule.enqueueJson(200, LIBRARIES)
        assertEquals(
            DomainResult.Success(LibraryListRefresh.Ready),
            timed { libraries.refreshLibraries(serverByName.toString(), "token") }.first,
        )
        assertEquals(1, serverRule.server.requestCount)
        assertFalse(gate.refusing.value)
        assertTrue(gate.granted.value)
    }

    @Test
    fun `a server that isn't on the local network is reached without access`() {
        serverAddress = "203.0.113.7"
        serverRule.enqueueJson(200, LIBRARIES)
        assertEquals(
            DomainResult.Success(LibraryListRefresh.Ready),
            timed { libraries.refreshLibraries(serverByName.toString(), "token") }.first,
        )
        assertEquals(1, serverRule.server.requestCount)
        assertFalse(gate.refusing.value)
    }

    private fun <T> timed(block: suspend () -> T): Pair<T, Long> {
        val startedAt = System.nanoTime()
        val result = runBlocking { block() }
        return result to TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt)
    }

    private companion object {
        /** Far below the 10 s a connection may take: no connection is tried. */
        const val FAST_MILLIS = 1_000L
        const val LIBRARIES = """{"libraries": [{"id": "lib1", "name": "Audiobooks", "displayOrder": 1, "mediaType": "book"}]}"""
    }
}
