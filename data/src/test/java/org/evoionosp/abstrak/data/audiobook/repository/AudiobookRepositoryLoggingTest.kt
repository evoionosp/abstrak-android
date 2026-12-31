package org.evoionosp.abstrak.data.audiobook.repository
import android.util.Log
import com.google.gson.JsonSyntaxException
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.evoionosp.abstrak.data.library.local.db.AbstrakDatabase
import org.evoionosp.abstrak.data.library.remote.api.AudiobookshelfLibraryServiceFactory
import org.evoionosp.abstrak.data.test.CapturingTree
import org.evoionosp.abstrak.data.test.DEAD_URL
import org.evoionosp.abstrak.data.test.FakeConnectivityObserver
import org.evoionosp.abstrak.data.test.MockWebServerRule
import org.evoionosp.abstrak.data.test.TestDatabase
import org.evoionosp.abstrak.data.test.testManagedClients
import org.evoionosp.abstrak.domain.audiobook.model.PlaybackProgress
import org.evoionosp.abstrak.domain.library.model.CatalogError
import org.evoionosp.abstrak.domain.library.model.DomainResult
import org.evoionosp.abstrak.domain.server.ServerReachability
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
import timber.log.Timber

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AudiobookRepositoryLoggingTest {
    @get:Rule
    val serverRule = MockWebServerRule()
    private val testDispatcher = StandardTestDispatcher()
    private val connectivity = FakeConnectivityObserver()
    private val logged = CapturingTree()
    private lateinit var database: AbstrakDatabase
    private lateinit var repository: AudiobookRepositoryImpl
    private lateinit var progress: ProgressRepositoryImpl

    @Before
    fun setUp() {
        Timber.plant(logged)
        database = TestDatabase.create()
        repository =
            AudiobookRepositoryImpl(
                database = database,
                audiobookDao = database.audiobookDao(),
                audiobookDetailDao = database.audiobookDetailDao(),
                bookProgressDao = database.bookProgressDao(),
                syncStateDao = database.librarySyncStateDao(),
                serviceFactory = AudiobookshelfLibraryServiceFactory(testManagedClients()),
                connectivityObserver = connectivity,
                ioDispatcher = testDispatcher,
                sessionOwnership = SessionOwnership { true },
                clock = WallClock { 0L },
                serverReachability = ServerReachability { false },
            )
        progress =
            ProgressRepositoryImpl(
                database = database,
                bookProgressDao = database.bookProgressDao(),
                pendingProgressDao = database.pendingProgressDao(),
                serviceFactory = AudiobookshelfLibraryServiceFactory(testManagedClients()),
                connectivityObserver = connectivity,
                ioDispatcher = testDispatcher,
                sessionOwnership = SessionOwnership { true },
                clock = WallClock { 0L },
                serverReachability = ServerReachability { false },
            )
    }

    @After
    fun tearDown() {
        Timber.uproot(logged)
        database.close()
    }

    @Test
    fun `an answer the app can't read, silent before, is an error logged with its cause`() =
        runTest(testDispatcher) {
            serverRule.enqueueJson(200, "[]")
            assertEquals(DomainResult.Failure(CatalogError.UNKNOWN), refreshDetail())
            val entry = logged.entries.single { it.priority >= Log.WARN }
            assertEquals(Log.ERROR, entry.priority)
            assertTrue(entry.throwable is JsonSyntaxException)
            assertTrue("li_1" in entry.message)
        }

    @Test
    fun `a server error is a warning with its status code, and no server address`() =
        runTest(testDispatcher) {
            serverRule.enqueueJson(502, "{}")
            assertEquals(DomainResult.Failure(CatalogError.UNKNOWN), saveProgress(serverRule.baseUrl()))
            val entry = logged.entries.single { it.priority >= Log.WARN }
            assertEquals(Log.WARN, entry.priority)
            assertEquals("Saving the progress of li_1 failed with HTTP 502", entry.message)
            assertFalse(serverRule.server.hostName in entry.message)
        }

    @Test
    fun `a save the server settles with a 404 logs at debug only`() =
        runTest(testDispatcher) {
            serverRule.enqueueJson(404, "{}")
            assertEquals(DomainResult.Failure(CatalogError.NOT_FOUND), saveProgress(serverRule.baseUrl()))
            assertTrue(logged.entries.none { it.priority >= Log.WARN })
            assertTrue(logged.entries.any { it.priority == Log.DEBUG && "HTTP 404" in it.message })
        }

    @Test
    fun `offline, or with the server out of reach, a save logs nothing at warning level`() =
        runTest(testDispatcher) {
            connectivity.setConnected(false)
            assertEquals(DomainResult.Failure(CatalogError.CONNECTIVITY_UNAVAILABLE), saveProgress(serverRule.baseUrl()))
            connectivity.setConnected(true)
            serverRule.server.shutdown()
            assertEquals(DomainResult.Failure(CatalogError.NETWORK), saveProgress(DEAD_URL))
            assertTrue(logged.entries.none { it.priority >= Log.WARN })
            assertTrue(
                logged.entries.any {
                    it.priority == Log.DEBUG && it.throwable == null &&
                        it.message.matches(Regex("Saving the progress of li_1 failed: no connection \\(\\w+Exception.*\\)"))
                },
            )
        }

    @Test
    fun `a catalog sync leaves breadcrumbs of its start and its end, with its counts, and no titles`() =
        runTest(testDispatcher) {
            serverRule.enqueueJson(
                200,
                """{"results": [{"id": "item1", "libraryId": "lib1", "mediaType": "book",
                    "media": {"duration": 100.0, "metadata": {"title": "Good Omens", "authorName": "Terry Pratchett"}}},
                    {"id": null}]}""",
            )
            assertEquals(DomainResult.Success(Unit), refreshBooks(serverRule.baseUrl()))
            val breadcrumbs = logged.entries.filter { it.priority == Log.INFO }.map { it.message }
            assertEquals("Catalog sync of library lib1 started", breadcrumbs[0])
            assertTrue(breadcrumbs[1].matches(Regex("Catalog sync of library lib1 finished: 1 books of 2 items in \\d+ ms")))
            assertEquals(2, breadcrumbs.size)
            assertTrue(breadcrumbs.none { "Good Omens" in it || "Pratchett" in it })
        }

    @Test
    fun `a catalog sync that can't reach the server leaves a breadcrumb naming the exception's class`() =
        runTest(testDispatcher) {
            serverRule.server.shutdown()
            assertEquals(DomainResult.Failure(CatalogError.NETWORK), refreshBooks(DEAD_URL))
            val failed =
                logged.entries
                    .filter { it.priority == Log.INFO }
                    .map { it.message }
                    .last()
            assertTrue(failed, failed.matches(Regex("Catalog sync of library lib1 failed: NETWORK \\(\\w+Exception.*\\) after \\d+ ms")))
            assertTrue(logged.entries.none { it.priority >= Log.WARN })
        }

    private suspend fun refreshBooks(baseUrl: String) =
        repository.refreshAudiobooks(baseUrl = baseUrl, accessToken = "token", libraryId = "lib1")

    private suspend fun refreshDetail() =
        repository.refreshAudiobookDetail(
            baseUrl = serverRule.baseUrl(),
            accessToken = "token",
            libraryId = "lib1",
            audiobookId = "li_1",
        )

    private suspend fun saveProgress(baseUrl: String) =
        progress.saveProgress(
            baseUrl = baseUrl,
            accessToken = "token",
            audiobookId = "li_1",
            progress =
                PlaybackProgress(
                    currentTimeSeconds = 42.0,
                    durationSeconds = 600.0,
                    isFinished = false,
                    lastUpdateMillis = 1_000L,
                ),
        )
}
