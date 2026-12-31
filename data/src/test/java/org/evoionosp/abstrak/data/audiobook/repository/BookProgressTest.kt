package org.evoionosp.abstrak.data.audiobook.repository
import android.database.sqlite.SQLiteFullException
import app.cash.turbine.test
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.spyk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import okhttp3.ResponseBody.Companion.toResponseBody
import org.evoionosp.abstrak.data.audiobook.local.dao.BookProgressDao
import org.evoionosp.abstrak.data.audiobook.local.entity.AudiobookEntity
import org.evoionosp.abstrak.data.audiobook.local.entity.BookProgressEntity
import org.evoionosp.abstrak.data.audiobook.local.entity.PendingProgressEntity
import org.evoionosp.abstrak.data.audiobook.sync.PendingProgressStoreImpl
import org.evoionosp.abstrak.data.library.local.db.AbstrakDatabase
import org.evoionosp.abstrak.data.library.remote.api.AudiobookshelfLibraryApiService
import org.evoionosp.abstrak.data.library.remote.api.AudiobookshelfLibraryServiceFactory
import org.evoionosp.abstrak.data.library.remote.dto.MeProgressDto
import org.evoionosp.abstrak.data.library.remote.dto.MediaProgressDto
import org.evoionosp.abstrak.data.test.DEAD_URL
import org.evoionosp.abstrak.data.test.FakeConnectivityObserver
import org.evoionosp.abstrak.data.test.MockWebServerRule
import org.evoionosp.abstrak.data.test.TestDatabase
import org.evoionosp.abstrak.data.test.testManagedClients
import org.evoionosp.abstrak.domain.audiobook.model.PlaybackProgress
import org.evoionosp.abstrak.domain.audiobook.repository.LastBookStore
import org.evoionosp.abstrak.domain.audiobook.sync.ProgressSendGate
import org.evoionosp.abstrak.domain.audiobook.usecase.ProgressSyncResult
import org.evoionosp.abstrak.domain.audiobook.usecase.ResolveResumePositionUseCase
import org.evoionosp.abstrak.domain.audiobook.usecase.SyncPendingProgressUseCase
import org.evoionosp.abstrak.domain.library.model.CatalogError
import org.evoionosp.abstrak.domain.library.model.DomainResult
import org.evoionosp.abstrak.domain.server.ServerReachability
import org.evoionosp.abstrak.domain.session.AccountDataLock
import org.evoionosp.abstrak.domain.session.LoginSession
import org.evoionosp.abstrak.domain.session.SessionOwnership
import org.evoionosp.abstrak.domain.session.usecase.GetValidSessionUseCase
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
import retrofit2.HttpException
import retrofit2.Response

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
    private lateinit var repository: ProgressRepositoryImpl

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
    fun `an older un-finish step never replaces the queued place on the device`() =
        runTest(testDispatcher) {
            val place = place(120.0, lastUpdate = 2_000L)
            repository.recordProgress("dune", place)
            database.pendingProgressDao().upsert(PendingProgressEntity("dune", "lib1", 120.0, 7_200.0, false, 2_000L))
            serverRule.enqueueJson(200, me(record("dune", currentTime = 0.0, duration = 7_200.0, lastUpdate = 1_999L)))
            repository.refreshProgress(serverRule.baseUrl(), "token")
            assertEquals(place, repository.observeProgress("dune").first())
            // A missing currentTime maps to zero too.
            serverRule.enqueueJson(200, """{"duration": 7200.0, "isFinished": false, "lastUpdate": 1999}""")
            repository.fetchProgress(serverRule.baseUrl(), "token", "dune")
            assertEquals(place, repository.observeProgress("dune").first())
            database.openHelper.writableDatabase.execSQL("DELETE FROM pending_progress")
            serverRule.enqueueJson(200, me(record("dune", currentTime = 0.0, duration = 7_200.0, lastUpdate = 2_000L)))
            repository.refreshProgress(serverRule.baseUrl(), "token")
            assertEquals(0.0, repository.observeProgress("dune").first()!!.currentTimeSeconds, 0.0)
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
    fun `a committed book read removal keeps its marker if the caller is cancelled after commit`() =
        runTest(testDispatcher) { assertCommittedRemovalSurvivesCancellation(drop = false) }

    @Test
    fun `a committed dropped record keeps its marker if the caller is cancelled after commit`() =
        runTest(testDispatcher) { assertCommittedRemovalSurvivesCancellation(drop = true) }

    private suspend fun TestScope.assertCommittedRemovalSurvivesCancellation(drop: Boolean) {
        repository.recordProgress("dune", place(60.0, lastUpdate = 1_000L))
        val committing = spyk(database)
        var removing: Job? = null
        var cancelled = false
        every { committing.endTransaction() } answers {
            callOriginal()
            if (!cancelled && removing != null) {
                cancelled = true
                removing!!.cancel()
            }
        }
        val service = mockk<AudiobookshelfLibraryApiService>()
        val requested = CompletableDeferred<Unit>()
        val reply = CompletableDeferred<Unit>()
        coEvery { service.meProgress(any()) } coAnswers {
            requested.complete(Unit)
            reply.await()
            MeProgressDto(listOf(dto("dune", 60.0)))
        }
        coEvery { service.mediaProgress(any(), "dune") } throws notFound()
        val repository = repository(service = service, database = committing)
        val older = async { repository.refreshProgress(serverRule.baseUrl(), "token") }
        requested.await()
        removing =
            launch {
                if (drop) repository.dropProgress("dune") else repository.fetchProgress(serverRule.baseUrl(), "token", "dune")
            }
        removing.join()
        assertTrue(cancelled)
        assertNull(repository.observeProgress("dune").first())
        reply.complete(Unit)
        older.await()
        assertNull(repository.observeProgress("dune").first())
    }

    @Test
    fun `a book read whose transaction cannot commit does not supersede an older successful read`() =
        runTest(testDispatcher) {
            val failingCommit = spyk(database)
            every { failingCommit.setTransactionSuccessful() } throws SQLiteFullException("disk full")
            val service = mockk<AudiobookshelfLibraryApiService>()
            val requested = CompletableDeferred<Unit>()
            val reply = CompletableDeferred<Unit>()
            coEvery { service.meProgress(any()) } coAnswers {
                requested.complete(Unit)
                reply.await()
                MeProgressDto(listOf(dto("dune", 90.0)))
            }
            coEvery { service.mediaProgress(any(), "dune") } returns dto("dune", 120.0)
            val repository = repository(service = service, database = failingCommit)
            val older = async { repository.refreshProgress(serverRule.baseUrl(), "token") }
            requested.await()
            repository.fetchProgress(serverRule.baseUrl(), "token", "dune")
            assertNull(database.bookProgressDao().get("dune"))
            every { failingCommit.setTransactionSuccessful() } answers { callOriginal() }
            reply.complete(Unit)
            older.await()
            assertEquals(90.0, repository.observeProgress("dune").first()!!.currentTimeSeconds, 0.0)
        }

    @Test
    fun `an older bulk answer cannot restore a permanently rejected save's dropped record`() =
        runTest(testDispatcher) {
            repository.recordProgress("dune", place(60.0, lastUpdate = 1_000L))
            val service = mockk<AudiobookshelfLibraryApiService>()
            val requested = CompletableDeferred<Unit>()
            val reply = CompletableDeferred<Unit>()
            coEvery { service.meProgress(any()) } coAnswers {
                requested.complete(Unit)
                reply.await()
                MeProgressDto(listOf(dto("dune", 60.0)))
            }
            coEvery { service.updateMediaProgress(any(), "dune", any()) } returns Response.error(404, "{}".toResponseBody())
            val repository = repository(service = service)
            val older = async { repository.refreshProgress(serverRule.baseUrl(), "token") }
            requested.await()
            assertEquals(
                DomainResult.Failure(CatalogError.NOT_FOUND),
                repository.saveProgress(serverRule.baseUrl(), "token", "dune", place(120.0, lastUpdate = 2_000L)),
            )
            repository.dropProgress("dune")
            reply.complete(Unit)
            older.await()
            assertNull(repository.observeProgress("dune").first())
        }

    @Test
    fun `an un-finish echo captured before the place landed cannot replace it after the queue settles`() =
        runTest(testDispatcher) {
            val place = place(120.0, lastUpdate = 2_000L)
            repository.recordProgress("dune", place)
            database.pendingProgressDao().upsert(PendingProgressEntity("dune", "lib1", 120.0, 7_200.0, false, 2_000L))
            val service = mockk<AudiobookshelfLibraryApiService>()
            val requested = CompletableDeferred<Unit>()
            val reply = CompletableDeferred<Unit>()
            coEvery { service.meProgress(any()) } coAnswers {
                requested.complete(Unit)
                reply.await()
                MeProgressDto(listOf(dto("dune", 0.0, lastUpdate = 1_999L)))
            }
            coEvery { service.updateMediaProgress(any(), "dune", any()) } returns Response.success(Unit)
            val repository = repository(service = service)
            val older = async { repository.refreshProgress(serverRule.baseUrl(), "token") }
            requested.await()
            assertEquals(DomainResult.Success(Unit), repository.saveProgress(serverRule.baseUrl(), "token", "dune", place))
            database.openHelper.writableDatabase.execSQL("DELETE FROM pending_progress")
            reply.complete(Unit)
            older.await()
            assertEquals(place, repository.observeProgress("dune").first())
        }

    @Test
    fun `an older bulk answer cannot restore progress removed by a newer bulk read`() =
        runTest(testDispatcher) {
            repository.recordProgress("dune", place(60.0, lastUpdate = 1_000L))
            val service = mockk<AudiobookshelfLibraryApiService>()
            val requested = CompletableDeferred<Unit>()
            val reply = CompletableDeferred<Unit>()
            coEvery { service.meProgress("Bearer old-token") } coAnswers {
                requested.complete(Unit)
                reply.await()
                MeProgressDto(listOf(dto("dune", 60.0)))
            }
            coEvery { service.meProgress("Bearer token") } returns MeProgressDto(emptyList())
            val repository = repository(service = service)
            val older = async { repository.refreshProgress(serverRule.baseUrl(), "old-token") }
            requested.await()
            repository.refreshProgress(serverRule.baseUrl(), "token")
            reply.complete(Unit)
            older.await()
            assertNull(repository.observeProgress("dune").first())
        }

    @Test
    fun `an older bulk answer cannot restore progress removed by a newer book read`() =
        runTest(testDispatcher) {
            database.audiobookDao().upsertAudiobooks(listOf(book("dune", "lib1")))
            repository.recordProgress("dune", place(60.0, lastUpdate = 1_000L))
            val service = mockk<AudiobookshelfLibraryApiService>()
            val requested = CompletableDeferred<Unit>()
            val reply = CompletableDeferred<Unit>()
            coEvery { service.meProgress(any()) } coAnswers {
                requested.complete(Unit)
                reply.await()
                MeProgressDto(listOf(dto("dune", 60.0), dto("emma", 90.0)))
            }
            coEvery { service.mediaProgress(any(), "dune") } throws notFound()
            val repository = repository(service = service)
            val older = async { repository.refreshProgress(serverRule.baseUrl(), "token") }
            requested.await()
            assertEquals(DomainResult.Success(null), repository.fetchProgress(serverRule.baseUrl(), "token", "dune"))
            assertNull(repository.observeProgress("dune").first())
            reply.complete(Unit)
            assertEquals(DomainResult.Success(Unit), older.await())
            assertNull(repository.observeProgress("dune").first())
            assertTrue(repository.observeContinueListening("lib1").first().isEmpty())
            assertEquals(90.0, repository.observeProgress("emma").first()!!.currentTimeSeconds, 0.0)
            // A later read can bring back progress actually created after the removal.
            coEvery { service.meProgress(any()) } returns MeProgressDto(listOf(dto("dune", 120.0, lastUpdate = 2_000L)))
            repository.refreshProgress(serverRule.baseUrl(), "token")
            assertEquals(120.0, repository.observeProgress("dune").first()!!.currentTimeSeconds, 0.0)
        }

    @Test
    fun `an older book answer cannot restore progress removed by a newer bulk read`() =
        runTest(testDispatcher) {
            repository.recordProgress("dune", place(60.0, lastUpdate = 1_000L))
            val service = mockk<AudiobookshelfLibraryApiService>()
            val requested = CompletableDeferred<Unit>()
            val reply = CompletableDeferred<Unit>()
            coEvery { service.mediaProgress(any(), "dune") } coAnswers {
                requested.complete(Unit)
                reply.await()
                dto("dune", 60.0)
            }
            coEvery { service.meProgress(any()) } returns MeProgressDto(emptyList())
            val repository = repository(service = service)
            val older = async { repository.fetchProgress(serverRule.baseUrl(), "token", "dune") }
            requested.await()
            repository.refreshProgress(serverRule.baseUrl(), "token")
            assertNull(repository.observeProgress("dune").first())
            reply.complete(Unit)
            assertEquals(DomainResult.Failure(CatalogError.SUPERSEDED), older.await())
            assertNull(repository.observeProgress("dune").first())
        }

    @Test
    fun `an older book removal cannot drop progress from a newer bulk read`() =
        runTest(testDispatcher) {
            val service = mockk<AudiobookshelfLibraryApiService>()
            val requested = CompletableDeferred<Unit>()
            val reply = CompletableDeferred<Unit>()
            coEvery { service.mediaProgress(any(), "dune") } coAnswers {
                requested.complete(Unit)
                reply.await()
                throw notFound()
            }
            coEvery { service.meProgress(any()) } returns MeProgressDto(listOf(dto("dune", 120.0, lastUpdate = NOW + 1L)))
            val repository = repository(service = service)
            val older = async { repository.fetchProgress(serverRule.baseUrl(), "token", "dune") }
            requested.await()
            repository.refreshProgress(serverRule.baseUrl(), "token")
            reply.complete(Unit)
            older.await()
            assertEquals(120.0, repository.observeProgress("dune").first()!!.currentTimeSeconds, 0.0)
        }

    @Test
    fun `an older bulk removal cannot drop progress from a newer book read`() =
        runTest(testDispatcher) {
            val service = mockk<AudiobookshelfLibraryApiService>()
            val requested = CompletableDeferred<Unit>()
            val reply = CompletableDeferred<Unit>()
            coEvery { service.meProgress(any()) } coAnswers {
                requested.complete(Unit)
                reply.await()
                MeProgressDto(emptyList())
            }
            coEvery { service.mediaProgress(any(), "dune") } returns dto("dune", 120.0, lastUpdate = NOW + 1L)
            val repository = repository(service = service)
            val older = async { repository.refreshProgress(serverRule.baseUrl(), "token") }
            requested.await()
            repository.fetchProgress(serverRule.baseUrl(), "token", "dune")
            reply.complete(Unit)
            older.await()
            assertEquals(120.0, repository.observeProgress("dune").first()!!.currentTimeSeconds, 0.0)
        }

    @Test
    fun `a failed newer book read does not supersede a successful bulk read`() =
        runTest(testDispatcher) {
            val service = mockk<AudiobookshelfLibraryApiService>()
            val requested = CompletableDeferred<Unit>()
            val reply = CompletableDeferred<Unit>()
            coEvery { service.meProgress(any()) } coAnswers {
                requested.complete(Unit)
                reply.await()
                MeProgressDto(listOf(dto("dune", 120.0)))
            }
            coEvery { service.mediaProgress(any(), "dune") } throws java.io.IOException("no connection")
            val repository = repository(service = service)
            val older = async { repository.refreshProgress(serverRule.baseUrl(), "token") }
            requested.await()
            assertEquals(DomainResult.Failure(CatalogError.NETWORK), repository.fetchProgress(serverRule.baseUrl(), "token", "dune"))
            reply.complete(Unit)
            older.await()
            assertEquals(120.0, repository.observeProgress("dune").first()!!.currentTimeSeconds, 0.0)
        }

    @Test
    fun `a post-removal positive read does not admit a pre-removal reply`() =
        runTest(testDispatcher) {
            repository.recordProgress("dune", place(60.0, 1_000L))
            val service = mockk<AudiobookshelfLibraryApiService>()
            val requested = CompletableDeferred<Unit>()
            val reply = CompletableDeferred<Unit>()
            coEvery { service.mediaProgress("Bearer old-token", "dune") } coAnswers {
                requested.complete(Unit)
                reply.await()
                dto("dune", 600.0, lastUpdate = 3_000L)
            }
            coEvery { service.mediaProgress("Bearer token", "dune") } returns dto("dune", 300.0, lastUpdate = 2_000L)
            val repository = repository(service = service)
            val older = async { repository.fetchProgress(serverRule.baseUrl(), "old-token", "dune") }
            requested.await()
            repository.dropProgress("dune")
            repository.fetchProgress(serverRule.baseUrl(), "token", "dune")
            reply.complete(Unit)
            assertEquals(DomainResult.Failure(CatalogError.SUPERSEDED), older.await())
            assertEquals(place(300.0, 2_000L), repository.observeProgress("dune").first())
        }

    @Test
    fun `an earlier request can bring a newer present record after a later book read`() =
        runTest(testDispatcher) {
            val service = mockk<AudiobookshelfLibraryApiService>()
            val requested = CompletableDeferred<Unit>()
            val reply = CompletableDeferred<Unit>()
            coEvery { service.meProgress(any()) } coAnswers {
                requested.complete(Unit)
                reply.await()
                MeProgressDto(listOf(dto("dune", 600.0, lastUpdate = 3_000L)))
            }
            coEvery { service.mediaProgress(any(), "dune") } returns dto("dune", 300.0, lastUpdate = 2_000L)
            val repository = repository(service = service)
            val older = async { repository.refreshProgress(serverRule.baseUrl(), "token") }
            requested.await()
            repository.fetchProgress(serverRule.baseUrl(), "token", "dune")
            reply.complete(Unit)
            older.await()
            assertEquals(place(600.0, 3_000L), repository.observeProgress("dune").first())
        }

    @Test
    fun `a present record newer than this phone's save still applies after its PATCH answer`() =
        runTest(testDispatcher) {
            val service = mockk<AudiobookshelfLibraryApiService>()
            val requested = CompletableDeferred<Unit>()
            val reply = CompletableDeferred<Unit>()
            coEvery { service.meProgress(any()) } coAnswers {
                requested.complete(Unit)
                reply.await()
                MeProgressDto(listOf(dto("dune", 600.0, lastUpdate = 3_000L)))
            }
            coEvery { service.updateMediaProgress(any(), "dune", any()) } returns Response.success(Unit)
            val repository = repository(service = service)
            val older = async { repository.refreshProgress(serverRule.baseUrl(), "token") }
            requested.await()
            repository.recordProgress("dune", place(300.0, 2_000L))
            repository.saveProgress(serverRule.baseUrl(), "token", "dune", place(300.0, 2_000L))
            reply.complete(Unit)
            older.await()
            assertEquals(place(600.0, 3_000L), repository.observeProgress("dune").first())
        }

    @Test
    fun `a superseded read cannot settle the queue or move the last book`() =
        runTest(testDispatcher) { assertSupersededReadIgnored(syncing = true) }

    @Test
    fun `Play ignores a server place rejected by a removal marker`() =
        runTest(testDispatcher) { assertSupersededReadIgnored(syncing = false) }

    private suspend fun TestScope.assertSupersededReadIgnored(syncing: Boolean) {
        val place = place(300.0, 5L)
        repository.recordProgress("dune", place)
        val queue = PendingProgressStoreImpl(database.pendingProgressDao(), testDispatcher)
        if (syncing) queue.put("lib1", "dune", place)
        assertEquals(if (syncing) 1 else 0, database.pendingProgressDao().count())
        val service = mockk<AudiobookshelfLibraryApiService>()
        val requested = CompletableDeferred<Unit>()
        val reply = CompletableDeferred<Unit>()
        coEvery { service.mediaProgress(any(), "dune") } coAnswers {
            requested.complete(Unit)
            reply.await()
            dto("dune", 600.0, lastUpdate = 6L)
        }
        val repository = repository(service = service)
        val lastBook = mockk<LastBookStore>(relaxed = true)
        val session = LoginSession("token", "refresh", "user-1", "reader", serverRule.baseUrl())
        val sync =
            SyncPendingProgressUseCase(
                queue,
                repository,
                mockk<GetValidSessionUseCase> { coEvery { this@mockk.invoke() } returns session },
                SessionOwnership { signedIn },
                AccountDataLock(),
                lastBook,
                ProgressSendGate(ServerReachability { false }),
            )
        val resume = ResolveResumePositionUseCase(repository, queue, ServerReachability { false })
        val older = async { if (syncing) sync() else resume.fromServer(serverRule.baseUrl(), "token", "dune") }
        requested.await()
        repository.dropProgress("dune")
        reply.complete(Unit)
        val result = older.await()
        if (syncing) {
            assertEquals(ProgressSyncResult.RETRY, result)
            assertEquals(place, queue.get("dune")!!.progress)
        } else {
            assertNull(result)
        }
        coVerify(exactly = 0) { lastBook.recordPlace(any(), any()) }
        assertNull(repository.observeProgress("dune").first())
    }

    @Test
    fun `a GET older than a newer device record leaves the queue and last book for the next sync`() =
        runTest(testDispatcher) { assertNewerDeviceReplyRejected(syncing = true) }

    @Test
    fun `Play ignores a GET older than a newer device record`() =
        runTest(testDispatcher) { assertNewerDeviceReplyRejected(syncing = false) }

    private suspend fun TestScope.assertNewerDeviceReplyRejected(syncing: Boolean) {
        val queued = place(300.0, 5L)
        val newer = place(700.0, 7L)
        val queue = PendingProgressStoreImpl(database.pendingProgressDao(), testDispatcher)
        if (syncing) queue.put("lib1", "dune", queued)
        repository.recordProgress("dune", queued)
        val service = mockk<AudiobookshelfLibraryApiService>()
        val requested = CompletableDeferred<Unit>()
        val reply = CompletableDeferred<Unit>()
        coEvery { service.mediaProgress(any(), "dune") } coAnswers {
            requested.complete(Unit)
            reply.await()
            dto("dune", 600.0, lastUpdate = 6L)
        }
        coEvery { service.meProgress(any()) } returns MeProgressDto(listOf(dto("dune", 700.0, lastUpdate = 7L)))
        val repository = repository(service = service)
        val written = mutableListOf<PlaybackProgress>()
        val lastBook = mockk<LastBookStore>(relaxed = true)
        coEvery { lastBook.recordPlace("dune", any()) } coAnswers { written += secondArg<PlaybackProgress>() }
        val session = LoginSession("token", "refresh", "user-1", "reader", serverRule.baseUrl())
        val sync =
            SyncPendingProgressUseCase(
                queue,
                repository,
                mockk<GetValidSessionUseCase> { coEvery { this@mockk.invoke() } returns session },
                SessionOwnership { signedIn },
                AccountDataLock(),
                lastBook,
                ProgressSendGate(ServerReachability { false }),
            )
        val resume = ResolveResumePositionUseCase(repository, queue, ServerReachability { false })
        val reading = async { if (syncing) sync() else resume.fromServer(serverRule.baseUrl(), "token", "dune") }
        requested.await()
        repository.refreshProgress(serverRule.baseUrl(), "token")
        assertEquals(newer, repository.observeProgress("dune").first())
        reply.complete(Unit)
        val result = reading.await()
        assertEquals(emptyList<PlaybackProgress>(), written)
        if (syncing) {
            assertEquals(ProgressSyncResult.RETRY, result)
            assertEquals(queued, queue.get("dune")!!.progress)
            coEvery { service.mediaProgress(any(), "dune") } returns dto("dune", 700.0, lastUpdate = 7L)
            assertEquals(ProgressSyncResult.DONE, sync())
            assertNull(queue.get("dune"))
            assertEquals(listOf(newer), written)
        } else {
            assertNull(result)
        }
        assertEquals(newer, repository.observeProgress("dune").first())
    }

    @Test
    fun `the queued save itself keeps an older un-finish reply eligible for recovery`() =
        runTest(testDispatcher) {
            val queued = place(120.0, 5L)
            val queue = PendingProgressStoreImpl(database.pendingProgressDao(), testDispatcher)
            queue.put("lib1", "dune", queued)
            repository.recordProgress("dune", queued)
            val service = mockk<AudiobookshelfLibraryApiService>()
            coEvery { service.mediaProgress(any(), "dune") } returns dto("dune", 0.0, lastUpdate = 4L)
            coEvery { service.updateMediaProgress(any(), "dune", any()) } returns Response.success(Unit)
            val repository = repository(service = service)
            val session = LoginSession("token", "refresh", "user-1", "reader", serverRule.baseUrl())
            val sync =
                SyncPendingProgressUseCase(
                    queue,
                    repository,
                    mockk<GetValidSessionUseCase> { coEvery { this@mockk.invoke() } returns session },
                    SessionOwnership { signedIn },
                    AccountDataLock(),
                    mockk(relaxed = true),
                    ProgressSendGate(ServerReachability { false }),
                )
            assertEquals(ProgressSyncResult.DONE, sync())
            assertNull(queue.get("dune"))
            coVerify(exactly = 1) {
                service.updateMediaProgress(any(), "dune", match { it.currentTime == 120.0 && it.lastUpdate == 5L })
            }
            assertEquals(queued, repository.observeProgress("dune").first())
        }

    @Test
    fun `an empty cache book absence fences an older bulk reply`() =
        runTest(testDispatcher) { assertEmptyCacheAbsenceFencesReply(bulkOlder = true) }

    @Test
    fun `an empty cache bulk absence fences an older book reply`() =
        runTest(testDispatcher) { assertEmptyCacheAbsenceFencesReply(bulkOlder = false) }

    private suspend fun TestScope.assertEmptyCacheAbsenceFencesReply(bulkOlder: Boolean) {
        val service = mockk<AudiobookshelfLibraryApiService>()
        val requested = CompletableDeferred<Unit>()
        val reply = CompletableDeferred<Unit>()
        coEvery { service.meProgress(any()) } coAnswers {
            if (bulkOlder) {
                requested.complete(Unit)
                reply.await()
                MeProgressDto(listOf(dto("dune", 120.0)))
            } else {
                MeProgressDto(emptyList())
            }
        }
        coEvery { service.mediaProgress(any(), "dune") } coAnswers {
            if (bulkOlder) throw notFound()
            requested.complete(Unit)
            reply.await()
            dto("dune", 120.0)
        }
        val repository = repository(service = service)
        val older =
            async {
                if (bulkOlder) {
                    repository.refreshProgress(serverRule.baseUrl(), "token")
                } else {
                    repository.fetchProgress(serverRule.baseUrl(), "token", "dune")
                }
            }
        requested.await()
        if (bulkOlder) {
            repository.fetchProgress(serverRule.baseUrl(), "token", "dune")
        } else {
            repository.refreshProgress(serverRule.baseUrl(), "token")
        }
        assertNull(repository.observeProgress("dune").first())
        reply.complete(Unit)
        val result = older.await()
        if (!bulkOlder) assertEquals(DomainResult.Failure(CatalogError.SUPERSEDED), result)
        assertNull(repository.observeProgress("dune").first())
        coEvery { service.mediaProgress(any(), "dune") } returns dto("dune", 150.0, lastUpdate = 2_000L)
        assertEquals(
            DomainResult.Success(place(150.0, 2_000L)),
            repository.fetchProgress(serverRule.baseUrl(), "token", "dune"),
        )
    }

    @Test
    fun `an empty bulk absence fences books known only to an older bulk reply`() =
        runTest(testDispatcher) {
            val service = mockk<AudiobookshelfLibraryApiService>()
            val requested = CompletableDeferred<Unit>()
            val reply = CompletableDeferred<Unit>()
            coEvery { service.meProgress("Bearer old-token") } coAnswers {
                requested.complete(Unit)
                reply.await()
                MeProgressDto(listOf(dto("dune", 120.0)))
            }
            coEvery { service.meProgress("Bearer token") } returns MeProgressDto(emptyList())
            val repository = repository(service = service)
            val older = async { repository.refreshProgress(serverRule.baseUrl(), "old-token") }
            requested.await()
            repository.refreshProgress(serverRule.baseUrl(), "token")
            reply.complete(Unit)
            older.await()
            assertNull(repository.observeProgress("dune").first())
        }

    private fun dto(
        audiobookId: String,
        seconds: Double,
        lastUpdate: Long = 1_000L,
    ) = MediaProgressDto(libraryItemId = audiobookId, currentTime = seconds, duration = 7_200.0, lastUpdate = lastUpdate)

    private fun notFound() = HttpException(Response.error<Unit>(404, "{}".toResponseBody()))

    @Test
    fun `a record the device cannot keep returns an unapplied fetch`() =
        runTest(testDispatcher) {
            val failing = mockk<BookProgressDao>()
            every { failing.observePlaces() } returns emptyFlow()
            coEvery { failing.get(any()) } throws SQLiteFullException("disk full")
            serverRule.enqueueJson(200, """{"currentTime": 120.0, "lastUpdate": 2000}""")
            assertEquals(
                DomainResult.Failure(CatalogError.UNKNOWN),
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
            catalog().observeAudiobooks("lib1").test {
                assertEquals(listOf(60.0, null, null), awaitItem().map { it.progressSeconds })
                repository.recordProgress("ivanhoe", place(30.0, lastUpdate = 2_000L))
                assertEquals(listOf(60.0, null, 30.0), awaitItem().map { it.progressSeconds })
                cancelAndIgnoreRemainingEvents()
            }
            assertEquals(
                60.0,
                catalog()
                    .observeAllAudiobooks()
                    .first()
                    .first()
                    .progressSeconds,
            )
            assertEquals(60.0, catalog().observeAudiobook("lib1", "dune").first()!!.progressSeconds)
            assertNull(catalog().observeAudiobook("lib1", "emma").first()!!.progressSeconds)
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

    private fun repository(
        progressDao: BookProgressDao = this.database.bookProgressDao(),
        service: AudiobookshelfLibraryApiService? = null,
        database: AbstrakDatabase = this.database,
    ) = ProgressRepositoryImpl(
        database = database,
        bookProgressDao = progressDao,
        pendingProgressDao = database.pendingProgressDao(),
        serviceFactory =
            if (service == null) {
                AudiobookshelfLibraryServiceFactory(testManagedClients())
            } else {
                mockk { every { create(any()) } returns service }
            },
        connectivityObserver = connectivity,
        ioDispatcher = testDispatcher,
        sessionOwnership = SessionOwnership { signedIn },
        clock = WallClock { now },
        serverReachability = ServerReachability { false },
    )

    private fun catalog() =
        AudiobookRepositoryImpl(
            database = database,
            audiobookDao = database.audiobookDao(),
            audiobookDetailDao = database.audiobookDetailDao(),
            bookProgressDao = database.bookProgressDao(),
            syncStateDao = database.librarySyncStateDao(),
            serviceFactory = mockk(),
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
