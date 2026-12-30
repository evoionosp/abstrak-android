package org.evoionosp.abstrak.data.audiobook.repository
import android.database.sqlite.SQLiteFullException
import app.cash.turbine.test
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.evoionosp.abstrak.data.audiobook.local.dao.BookProgressDao
import org.evoionosp.abstrak.data.audiobook.local.entity.AudiobookEntity
import org.evoionosp.abstrak.data.audiobook.local.entity.BookProgressEntity
import org.evoionosp.abstrak.data.audiobook.local.entity.PendingProgressEntity
import org.evoionosp.abstrak.data.library.local.db.AbstrakDatabase
import org.evoionosp.abstrak.data.library.remote.api.AudiobookshelfLibraryServiceFactory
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The device's record of where the user is in each book: what fills it, how it merges, and who reads it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BookProgressTest {
    @get:Rule
    val serverRule = MockWebServerRule()
    private val testDispatcher = StandardTestDispatcher()
    private val connectivity = FakeConnectivityObserver()
    private var signedIn = true
    private var now = NOW
    private lateinit var database: AbstrakDatabase
    private lateinit var repository: AudiobookRepositoryImpl

    @Before
    fun setUp() {
        database = TestDatabase.create()
        repository = repository()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `the server's records of every book fill the device's, books only`() =
        runTest(testDispatcher) {
            serverRule.enqueueJson(
                200,
                me(
                    record("dune", currentTime = 1_234.5, duration = 7_200.0, lastUpdate = 3_000L),
                    record(
                        "emma",
                        currentTime = 600.0,
                        duration = 600.0,
                        progress = 1.0,
                        isFinished = true,
                        lastUpdate = 2_000L,
                        finishedAt = 1_900L,
                    ),
                    """{"libraryItemId": "show", "episodeId": "ep-1", "mediaItemType": "podcastEpisode", "currentTime": 30.0, "lastUpdate": 1}""",
                ),
            )
            assertEquals(DomainResult.Success(Unit), repository.refreshProgress(serverRule.baseUrl(), "token"))
            assertEquals("/api/me", serverRule.takeRequest().path)
            assertEquals(
                listOf(
                    BookProgressEntity("dune", 1_234.5, 7_200.0, 1_234.5 / 7_200.0, false, null, 3_000L),
                    BookProgressEntity("emma", 600.0, 600.0, 1.0, true, 1_900L, 2_000L),
                ),
                database.bookProgressDao().getAll().sortedBy { it.audiobookId },
            )
            assertEquals(
                PlaybackProgress(600.0, 600.0, isFinished = true, lastUpdateMillis = 2_000L, finishedAtMillis = 1_900L),
                repository.observeProgress("emma").first(),
            )
        }

    @Test
    fun `a newer server record replaces the device's older one, and not the reverse`() =
        runTest(testDispatcher) {
            repository.recordProgress("dune", place(60.0, lastUpdate = 1_000L))
            repository.recordProgress("emma", place(300.0, lastUpdate = 5_000L))
            serverRule.enqueueJson(
                200,
                me(
                    record("dune", currentTime = 120.0, duration = 7_200.0, lastUpdate = 2_000L),
                    record("emma", currentTime = 200.0, duration = 7_200.0, lastUpdate = 4_000L),
                ),
            )
            repository.refreshProgress(serverRule.baseUrl(), "token")
            assertEquals(120.0, repository.observeProgress("dune").first()!!.currentTimeSeconds, 0.0)
            assertEquals(place(300.0, lastUpdate = 5_000L), repository.observeProgress("emma").first())
        }

    @Test
    fun `a server record as old as the device's is the server's`() =
        runTest(testDispatcher) {
            repository.recordProgress("dune", place(60.0, lastUpdate = 2_000L))
            serverRule.enqueueJson(200, me(record("dune", currentTime = 90.0, duration = 7_200.0, lastUpdate = 2_000L)))
            repository.refreshProgress(serverRule.baseUrl(), "token")
            assertEquals(90.0, repository.observeProgress("dune").first()!!.currentTimeSeconds, 0.0)
        }

    @Test
    fun `an answer that comes after a sign-out writes nothing`() =
        runTest(testDispatcher) {
            repository.recordProgress("dune", place(60.0, lastUpdate = 1_000L))
            signedIn = false
            serverRule.enqueueJson(
                200,
                me(record("dune", currentTime = 120.0, lastUpdate = 2_000L), record("emma", currentTime = 30.0, lastUpdate = 2_000L)),
            )
            repository.refreshProgress(serverRule.baseUrl(), "token")
            serverRule.enqueueJson(200, """{"currentTime": 500.0, "lastUpdate": 9000}""")
            repository.fetchProgress(serverRule.baseUrl(), "token", "dune")
            serverRule.enqueueJson(404, "{}")
            repository.fetchProgress(serverRule.baseUrl(), "token", "dune")
            assertEquals(listOf(place(60.0, lastUpdate = 1_000L).toRow("dune")), database.bookProgressDao().getAll())
        }

    @Test
    fun `a book the server has no record of loses the device's, unless a save of it is queued or newer`() =
        runTest(testDispatcher) {
            repository.recordProgress("discarded", place(60.0, lastUpdate = 1_000L))
            repository.recordProgress("queued", place(70.0, lastUpdate = 1_000L))
            database.pendingProgressDao().upsert(PendingProgressEntity("queued", "lib1", 70.0, null, false, 1_000L))
            // saved while the request was out
            repository.recordProgress("saved meanwhile", place(80.0, lastUpdate = NOW + 1L))
            serverRule.enqueueJson(200, me(record("dune", currentTime = 120.0, lastUpdate = 2_000L)))
            repository.refreshProgress(serverRule.baseUrl(), "token")
            assertEquals(
                listOf("dune", "queued", "saved meanwhile"),
                database
                    .bookProgressDao()
                    .getAll()
                    .map { it.audiobookId }
                    .sorted(),
            )
        }

    @Test
    fun `a save the server took after the read went out keeps the book's record, and one it took before doesn't`() =
        runTest(testDispatcher) {
            repository.recordProgress("taken before", place(70.0, lastUpdate = 1_000L))
            repository.recordProgress("taken after", place(60.0, lastUpdate = 1_000L))
            serverRule.enqueueJson(200, "{}")
            serverRule.enqueueJson(200, "{}")
            now = NOW - 1_000L
            repository.saveProgress(serverRule.baseUrl(), "token", "taken before", place(70.0, lastUpdate = 1_000L))
            now = NOW + 1_000L
            repository.saveProgress(serverRule.baseUrl(), "token", "taken after", place(60.0, lastUpdate = 1_000L))
            now = NOW
            serverRule.enqueueJson(200, me())
            repository.refreshProgress(serverRule.baseUrl(), "token")
            assertEquals(listOf("taken after"), database.bookProgressDao().getAll().map { it.audiobookId })
        }

    @Test
    fun `reads of the server's records asked for together make one request each`() =
        runTest(testDispatcher) {
            serverRule.enqueueJson(200, me(record("book-1", 120.0, lastUpdate = 5_000L)))
            serverRule.enqueueJson(200, record("book-1", 120.0, lastUpdate = 5_000L))
            val everyBook = List(3) { async { repository.refreshProgress(serverRule.baseUrl(), "token") } }
            everyBook.forEach { assertEquals(DomainResult.Success(Unit), it.await()) }
            val oneBook = List(2) { async { repository.fetchProgress(serverRule.baseUrl(), "token", "book-1") } }
            oneBook.forEach { assertEquals(120.0, (it.await() as DomainResult.Success).data?.currentTimeSeconds) }
            assertEquals(2, serverRule.server.requestCount)
        }

    @Test
    fun `a fetched record is kept when it's newer, and none on the server drops the device's unless queued`() =
        runTest(testDispatcher) {
            repository.recordProgress("dune", place(60.0, lastUpdate = 1_000L))
            serverRule.enqueueJson(200, """{"currentTime": 120.0, "duration": 7200.0, "lastUpdate": 2000}""")
            repository.fetchProgress(serverRule.baseUrl(), "token", "dune")
            assertEquals(120.0, repository.observeProgress("dune").first()!!.currentTimeSeconds, 0.0)
            serverRule.enqueueJson(200, """{"currentTime": 30.0, "duration": 7200.0, "lastUpdate": 1500}""")
            repository.fetchProgress(serverRule.baseUrl(), "token", "dune")
            assertEquals(120.0, repository.observeProgress("dune").first()!!.currentTimeSeconds, 0.0)
            database.pendingProgressDao().upsert(PendingProgressEntity("dune", "lib1", 120.0, null, false, 2_000L))
            serverRule.enqueueJson(404, "{}")
            repository.fetchProgress(serverRule.baseUrl(), "token", "dune")
            assertEquals(120.0, repository.observeProgress("dune").first()!!.currentTimeSeconds, 0.0)
            database.openHelper.writableDatabase.execSQL("DELETE FROM pending_progress")
            serverRule.enqueueJson(404, "{}")
            assertEquals(DomainResult.Success(null), repository.fetchProgress(serverRule.baseUrl(), "token", "dune"))
            assertNull(repository.observeProgress("dune").first())
        }

    @Test
    fun `a record the device can't keep still answers the fetch`() =
        runTest(testDispatcher) {
            val failing = mockk<BookProgressDao>()
            every { failing.observePlaces() } returns emptyFlow()
            coEvery { failing.get(any()) } throws SQLiteFullException("disk full")
            serverRule.enqueueJson(200, """{"currentTime": 120.0, "lastUpdate": 2000}""")
            assertEquals(
                DomainResult.Success(PlaybackProgress(120.0, null, false, lastUpdateMillis = 2_000L)),
                repository(progressDao = failing).fetchProgress(serverRule.baseUrl(), "token", "dune"),
            )
        }

    @Test
    fun `a save made on the device replaces its record, whatever its date`() =
        runTest(testDispatcher) {
            repository.recordProgress("dune", place(600.0, lastUpdate = 5_000L))
            repository.recordProgress(
                "dune",
                PlaybackProgress(7_200.0, 7_200.0, isFinished = true, lastUpdateMillis = 4_000L, finishedAtMillis = 4_000L),
            )
            assertEquals(
                BookProgressEntity("dune", 7_200.0, 7_200.0, 1.0, true, 4_000L, 4_000L),
                database.bookProgressDao().get("dune"),
            )
        }

    @Test
    fun `a save the device can't record is let go`() =
        runTest(testDispatcher) {
            val failing = mockk<BookProgressDao>()
            every { failing.observePlaces() } returns emptyFlow()
            coEvery { failing.get(any()) } returns null
            coEvery { failing.upsert(any()) } throws SQLiteFullException("disk full")
            repository(progressDao = failing).recordProgress("dune", place(60.0, lastUpdate = 1_000L))
            coVerify { failing.upsert(any()) }
        }

    @Test
    fun `dropping a book's record leaves the others`() =
        runTest(testDispatcher) {
            repository.recordProgress("dune", place(60.0, lastUpdate = 1_000L))
            repository.recordProgress("emma", place(90.0, lastUpdate = 1_000L))
            repository.dropProgress("dune")
            assertEquals(listOf("emma"), database.bookProgressDao().getAll().map { it.audiobookId })
        }

    @Test
    fun `every library's Continue Listening shows at once and offline, the latest listened to first`() =
        runTest(testDispatcher) {
            database.audiobookDao().upsertAudiobooks(
                listOf(
                    book("dune", "lib1"),
                    book("emma", "lib2"),
                    book("ivanhoe", "lib2"),
                    book("finished", "lib2"),
                    book("unstarted", "lib2"),
                    book("ebook", "lib2").copy(hasAudio = false),
                ),
            )
            repository.recordProgress("dune", place(60.0, lastUpdate = 4_000L))
            repository.recordProgress("emma", place(90.0, lastUpdate = 1_000L))
            repository.recordProgress("ivanhoe", place(30.0, lastUpdate = 3_000L))
            repository.recordProgress("finished", PlaybackProgress(600.0, 600.0, isFinished = true, lastUpdateMillis = 5_000L))
            repository.recordProgress("unstarted", place(0.0, lastUpdate = 5_000L))
            repository.recordProgress("ebook", place(10.0, lastUpdate = 5_000L))
            connectivity.setConnected(false)
            repository.observeContinueListening("lib2").test {
                val shelf = awaitItem()
                assertEquals(listOf("ivanhoe", "emma"), shelf.map { it.id })
                assertEquals(listOf(30.0, 90.0), shelf.map { it.progressSeconds })
                repository.recordProgress("emma", place(95.0, lastUpdate = 6_000L))
                assertEquals(listOf("emma", "ivanhoe"), awaitItem().map { it.id })
                cancelAndIgnoreRemainingEvents()
            }
            assertEquals(listOf("dune"), repository.observeContinueListening("lib1").first().map { it.id })
        }

    @Test
    fun `a book taken off Continue Listening on the server doesn't show there, until the server puts it back`() =
        runTest(testDispatcher) {
            database.audiobookDao().upsertAudiobooks(listOf(book("dune", "lib1")))
            serverRule.enqueueJson(200, me(record("dune", 120.0, lastUpdate = 5_000L, hidden = true)))
            repository.refreshProgress(serverRule.baseUrl(), "token")
            assertEquals(emptyList<String>(), repository.observeContinueListening("lib1").first().map { it.id })
            // Book Details still shows where the user is
            assertEquals(120.0, repository.observeProgress("dune").first()?.currentTimeSeconds)
            serverRule.enqueueJson(200, me(record("dune", 150.0, lastUpdate = 6_000L, hidden = false)))
            repository.refreshProgress(serverRule.baseUrl(), "token")
            assertEquals(listOf("dune"), repository.observeContinueListening("lib1").first().map { it.id })
        }

    @Test
    fun `a save that moves a book taken off Continue Listening puts it back, as the server will, and one in place doesn't`() =
        runTest(testDispatcher) {
            database.audiobookDao().upsertAudiobooks(listOf(book("dune", "lib1")))
            serverRule.enqueueJson(200, me(record("dune", 120.0, lastUpdate = 5_000L, hidden = true)))
            repository.refreshProgress(serverRule.baseUrl(), "token")
            repository.recordProgress("dune", place(120.0, lastUpdate = 6_000L))
            assertEquals(emptyList<String>(), repository.observeContinueListening("lib1").first().map { it.id })
            repository.recordProgress("dune", place(150.0, lastUpdate = 7_000L))
            assertEquals(listOf("dune"), repository.observeContinueListening("lib1").first().map { it.id })
        }

    @Test
    fun `the catalog's books carry where each one in progress is`() =
        runTest(testDispatcher) {
            database.audiobookDao().upsertAudiobooks(listOf(book("dune", "lib1"), book("emma", "lib1"), book("ivanhoe", "lib1")))
            repository.recordProgress("dune", place(60.0, lastUpdate = 1_000L))
            repository.recordProgress("emma", PlaybackProgress(600.0, 600.0, isFinished = true, lastUpdateMillis = 1_000L))
            repository.observeAudiobooks("lib1").test {
                assertEquals(listOf(60.0, null, null), awaitItem().map { it.progressSeconds })
                repository.recordProgress("ivanhoe", place(30.0, lastUpdate = 2_000L))
                assertEquals(listOf(60.0, null, 30.0), awaitItem().map { it.progressSeconds })
                cancelAndIgnoreRemainingEvents()
            }
            assertEquals(
                60.0,
                repository
                    .observeAllAudiobooks()
                    .first()
                    .first()
                    .progressSeconds,
            )
            assertEquals(60.0, repository.observeAudiobook("lib1", "dune").first()!!.progressSeconds)
            assertNull(repository.observeAudiobook("lib1", "emma").first()!!.progressSeconds)
        }

    @Test
    fun `reading every book's progress maps its failures`() =
        runTest(testDispatcher) {
            connectivity.setConnected(false)
            assertEquals(
                DomainResult.Failure(CatalogError.CONNECTIVITY_UNAVAILABLE),
                repository.refreshProgress(serverRule.baseUrl(), "token"),
            )
            connectivity.setConnected(true)
            serverRule.enqueueJson(401, "{}")
            assertEquals(DomainResult.Failure(CatalogError.AUTH), repository.refreshProgress(serverRule.baseUrl(), "stale"))
            serverRule.enqueueJson(403, "{}")
            assertEquals(DomainResult.Failure(CatalogError.AUTH), repository.refreshProgress(serverRule.baseUrl(), "token"))
            serverRule.enqueueJson(500, "{}")
            assertEquals(DomainResult.Failure(CatalogError.UNKNOWN), repository.refreshProgress(serverRule.baseUrl(), "token"))
            serverRule.enqueueJson(200, "[]")
            assertEquals(DomainResult.Failure(CatalogError.UNKNOWN), repository.refreshProgress(serverRule.baseUrl(), "token"))
            assertEquals(DomainResult.Failure(CatalogError.UNKNOWN), repository.refreshProgress("", "token"))
            val deadUrl = DEAD_URL
            serverRule.server.shutdown()
            assertEquals(DomainResult.Failure(CatalogError.NETWORK), repository.refreshProgress(deadUrl, "token"))
            assertTrue(database.bookProgressDao().getAll().isEmpty())
        }

    private fun repository(progressDao: BookProgressDao = database.bookProgressDao()) =
        AudiobookRepositoryImpl(
            database = database,
            audiobookDao = database.audiobookDao(),
            audiobookDetailDao = database.audiobookDetailDao(),
            bookProgressDao = progressDao,
            pendingProgressDao = database.pendingProgressDao(),
            syncStateDao = database.librarySyncStateDao(),
            serviceFactory = AudiobookshelfLibraryServiceFactory(testManagedClients()),
            connectivityObserver = connectivity,
            ioDispatcher = testDispatcher,
            sessionOwnership = SessionOwnership { signedIn },
            clock = WallClock { now },
            serverReachability = ServerReachability { false },
        )

    private fun place(
        seconds: Double,
        lastUpdate: Long,
    ) = PlaybackProgress(seconds, 7_200.0, isFinished = false, lastUpdateMillis = lastUpdate)

    private fun PlaybackProgress.toRow(audiobookId: String) =
        BookProgressEntity(
            audiobookId,
            currentTimeSeconds,
            durationSeconds,
            currentTimeSeconds / durationSeconds!!,
            false,
            null,
            lastUpdateMillis,
        )

    private fun book(
        id: String,
        libraryId: String,
    ) = AudiobookEntity(
        id = id,
        libraryId = libraryId,
        title = id,
        author = "Author",
        coverUrl = "https://host/cover/$id",
        series = null,
        durationInSeconds = 7_200L,
    )

    private fun me(vararg records: String) = """{"id": "user-1", "mediaProgress": [${records.joinToString()}], "bookmarks": []}"""

    private fun record(
        audiobookId: String,
        currentTime: Double,
        duration: Double? = null,
        progress: Double? = null,
        isFinished: Boolean = false,
        lastUpdate: Long,
        finishedAt: Long? = null,
        hidden: Boolean? = null,
    ): String {
        val known =
            listOfNotNull(
                duration?.let { "\"duration\": $it" },
                progress?.let { "\"progress\": $it" },
                finishedAt?.let { "\"finishedAt\": $it" },
                hidden?.let { "\"hideFromContinueListening\": $it" },
            ).joinToString("") { ", $it" }
        return """{"libraryItemId": "$audiobookId", "episodeId": null, "mediaItemType": "book", "currentTime": $currentTime,
            "isFinished": $isFinished, "lastUpdate": $lastUpdate$known}"""
    }

    private companion object {
        /** When each read of the server's records went out. */
        const val NOW = 10_000L
    }
}
