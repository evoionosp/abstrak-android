package org.evoionosp.abstrak.domain.audiobook.usecase
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.evoionosp.abstrak.domain.audiobook.model.PlaybackProgress
import org.evoionosp.abstrak.domain.audiobook.playback.PlaybackPositionCalculator
import org.evoionosp.abstrak.domain.audiobook.repository.AudiobookRepository
import org.evoionosp.abstrak.domain.audiobook.sync.PulledProgressEvents
import org.evoionosp.abstrak.domain.auth.SessionRefreshCoordinator
import org.evoionosp.abstrak.domain.auth.model.LoginData
import org.evoionosp.abstrak.domain.auth.model.LoginResult
import org.evoionosp.abstrak.domain.library.model.CatalogError
import org.evoionosp.abstrak.domain.library.model.DomainResult
import org.evoionosp.abstrak.domain.session.AccountDataLock
import org.evoionosp.abstrak.domain.session.LoginSession
import org.evoionosp.abstrak.domain.session.usecase.GetValidSessionUseCase
import org.evoionosp.abstrak.domain.testing.AudiobookshelfProgressServer
import org.evoionosp.abstrak.domain.testing.FakeAudiobookRepository
import org.evoionosp.abstrak.domain.testing.FakeAuthRepository
import org.evoionosp.abstrak.domain.testing.FakePendingProgressStore
import org.evoionosp.abstrak.domain.testing.FakeProgressSyncScheduler
import org.evoionosp.abstrak.domain.testing.FakeSessionStore
import org.evoionosp.abstrak.domain.testing.RecordedListeningProgress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SavePlaybackProgressUseCaseTest {
    private val repository = FakeAudiobookRepository()
    private val store = FakePendingProgressStore()
    private val scheduler = FakeProgressSyncScheduler()
    private val sessionStore by lazy { FakeSessionStore(testSession()) }
    private val lock = AccountDataLock()

    @Test
    fun `marks progress finished near the end of the book`() =
        runTest {
            val result = save(absoluteSeconds = 297.0, totalSeconds = 300.0)
            assertEquals(ProgressSaveResult.SAVED, result)
            assertEquals(1, repository.savedProgress.size)
            assertTrue(repository.savedProgress.single().isFinished)
            assertEquals(297.0, repository.savedProgress.single().currentTimeSeconds, 0.001)
            assertEquals(300.0, repository.savedProgress.single().durationSeconds!!, 0.001)
        }

    @Test
    fun `leaves progress unfinished mid-book`() =
        runTest {
            save(absoluteSeconds = 120.0, totalSeconds = 300.0)
            assertFalse(repository.savedProgress.single().isFinished)
        }

    @Test
    fun `leaves progress unfinished when the total duration is unknown`() =
        runTest {
            save(absoluteSeconds = 297.0, totalSeconds = null)
            assertFalse(repository.savedProgress.single().isFinished)
        }

    @Test
    fun `a save read before the newest one is dropped, so a late playback save can't undo a reset`() =
        runTest {
            val saves = useCase()
            saves(BASE_URL, TOKEN, "lib-1", "book-1", 0.0, 300.0, 2_000L, readOrder = 2)
            val late = saves(BASE_URL, TOKEN, "lib-1", "book-1", 120.0, 300.0, 1_000L, readOrder = 1)
            assertEquals(listOf(0.0), repository.savedProgress.map { it.currentTimeSeconds })
            // nothing of it was kept, and it says so: a change can't report saved
            assertEquals(ProgressSaveResult.NOT_SAVED, late)
        }

    @Test
    fun `after the clock is set back, a save read later is still the newest`() =
        runTest {
            val saves = useCase()
            saves(BASE_URL, TOKEN, "lib-1", "book-1", 120.0, 300.0, updatedAtMillis = 600_000L, readOrder = 1)
            // the clock ran ten minutes fast and was corrected: the Reset made now is dated earlier
            val reset = saves(BASE_URL, TOKEN, "lib-1", "book-1", 0.0, 300.0, updatedAtMillis = 1_000L, readOrder = 2)
            assertEquals(ProgressSaveResult.SAVED, reset)
            assertEquals(listOf(120.0, 0.0), repository.savedProgress.map { it.currentTimeSeconds })
            assertEquals(1_000L, repository.savedProgress.last().lastUpdateMillis)
            assertFalse("book-1" in repository.shelf)
        }

    @Test
    fun `after the clock is set back, a save replaces the book's queued progress and goes out`() =
        runTest {
            // listened to offline while the clock ran ten minutes fast
            store.put("lib-1", "book-1", at(120.0, lastUpdateMillis = 600_000L))
            val reset = useCase()(BASE_URL, TOKEN, "lib-1", "book-1", 0.0, TOTAL, updatedAtMillis = 1_000L, readOrder = 1)
            assertEquals(ProgressSaveResult.SAVED, reset)
            assertEquals(listOf(0.0), repository.savedProgress.map { it.currentTimeSeconds })
            assertTrue(store.queued.isEmpty())
        }

    @Test
    fun `a save waiting on the server holds the next one back until it's done`() =
        runTest(UnconfinedTestDispatcher()) {
            val gate = CompletableDeferred<Unit>()
            val slow =
                object : AudiobookRepository by repository {
                    override suspend fun saveProgress(
                        baseUrl: String,
                        accessToken: String,
                        audiobookId: String,
                        progress: PlaybackProgress,
                    ): DomainResult<Unit> {
                        if (progress.currentTimeSeconds > 0.0) gate.await()
                        return repository.saveProgress(baseUrl, accessToken, audiobookId, progress)
                    }
                }
            val saves = useCase(slow)
            val playback = async { saves(BASE_URL, TOKEN, "lib-1", "book-1", 120.0, 300.0, 1_000L, readOrder = 1) }
            val reset = async { saves(BASE_URL, TOKEN, "lib-1", "book-1", 0.0, 300.0, 2_000L, readOrder = 2) }
            gate.complete(Unit)
            playback.await()
            reset.await()
            assertEquals(listOf(120.0, 0.0), repository.savedProgress.map { it.currentTimeSeconds })
        }

    @Test
    fun `a save cancelled while it's being sent stays queued, to go out later`() =
        runTest(UnconfinedTestDispatcher()) {
            val slow =
                object : AudiobookRepository by repository {
                    override suspend fun saveProgress(
                        baseUrl: String,
                        accessToken: String,
                        audiobookId: String,
                        progress: PlaybackProgress,
                    ): DomainResult<Unit> = awaitCancellation()
                }
            val saving = launch { useCase(slow)(BASE_URL, TOKEN, "lib-1", "book-1", 120.0, 300.0, 1_000L, readOrder = 1) }
            saving.cancel()
            assertEquals(120.0, store.get("book-1")!!.progress.currentTimeSeconds, 0.0)
        }

    @Test
    fun `a delivered save leaves nothing queued`() =
        runTest {
            save(absoluteSeconds = 120.0, totalSeconds = 300.0)
            assertEquals(null, store.get("book-1"))
        }

    @Test
    fun `each book keeps its own newest save`() =
        runTest {
            val saves = useCase()
            saves(BASE_URL, TOKEN, "lib-1", "book-1", 10.0, 300.0, 2_000L, readOrder = 2)
            saves(BASE_URL, TOKEN, "lib-1", "book-2", 20.0, 300.0, 1_000L, readOrder = 1)
            assertEquals(listOf("book-1", "book-2"), repository.savedProgressBooks)
        }

    @Test
    fun `a save the server fails says it waits in the queue`() =
        runTest {
            repository.saveProgressResult = DomainResult.Failure(CatalogError.NETWORK)
            val result = save(absoluteSeconds = 10.0, totalSeconds = 300.0)
            assertEquals(ProgressSaveResult.QUEUED, result)
        }

    @Test
    fun `records the position for Continue Listening`() =
        runTest {
            save(absoluteSeconds = 120.0, totalSeconds = 300.0)
            assertEquals(
                listOf(RecordedListeningProgress("lib-1", "book-1", 120.0, isFinished = false)),
                repository.recordedProgress,
            )
        }

    @Test
    fun `records a finished book as finished`() =
        runTest {
            save(absoluteSeconds = 297.0, totalSeconds = 300.0)
            assertTrue(repository.recordedProgress.single().isFinished)
        }

    @Test
    fun `records the position even when the server save is skipped offline`() =
        runTest {
            repository.saveProgressResult = DomainResult.Failure(CatalogError.CONNECTIVITY_UNAVAILABLE)
            save(absoluteSeconds = 60.0, totalSeconds = 300.0)
            assertEquals(60.0, repository.recordedProgress.single().positionSeconds, 0.001)
        }

    @Test
    fun `sends a save dated when its position was read`() =
        runTest {
            save(absoluteSeconds = 100.0, totalSeconds = TOTAL)
            val saved = repository.savedProgress.single()
            assertEquals(100.0, saved.currentTimeSeconds, 0.001)
            assertEquals(SAVED_AT, saved.lastUpdateMillis)
        }

    @Test
    fun `sends progress made online straight to the server, going back included`() =
        runTest {
            repository.fetchProgressResult = DomainResult.Success(at(600.0))
            val result = save(absoluteSeconds = 100.0, totalSeconds = TOTAL)
            assertEquals(ProgressSaveResult.SAVED, result)
            assertEquals(100.0, repository.savedProgress.single().currentTimeSeconds, 0.001)
            assertTrue(repository.fetchedProgressBooks.isEmpty())
            assertTrue(store.queued.isEmpty())
        }

    @Test
    fun `queues progress made offline and asks for a background sync`() =
        runTest {
            repository.saveProgressResult = DomainResult.Failure(CatalogError.CONNECTIVITY_UNAVAILABLE)
            save(absoluteSeconds = 60.0, totalSeconds = TOTAL)
            val queued = store.queued.single()
            assertEquals(60.0, queued.progress.currentTimeSeconds, 0.001)
            assertEquals(SAVED_AT, queued.progress.lastUpdateMillis)
            assertEquals("lib-1", queued.libraryId)
            assertEquals(1, scheduler.scheduleCount)
        }

    @Test
    fun `queues progress the server could not take`() =
        runTest {
            for (error in listOf(CatalogError.NETWORK, CatalogError.UNKNOWN)) {
                repository.saveProgressResult = DomainResult.Failure(error)
                save(absoluteSeconds = 60.0, totalSeconds = TOTAL, audiobookId = "book-$error")
            }
            assertEquals(listOf("book-NETWORK", "book-UNKNOWN"), store.queued.map { it.audiobookId })
        }

    @Test
    fun `putting a finished book back at a place in it sends twice, so the server keeps the place`() =
        runTest {
            val server = AudiobookshelfProgressServer(currentTimeSeconds = TOTAL, isFinished = true)
            val save = useCase(audiobookRepository = server.over(repository))
            save(BASE_URL, TOKEN, "lib-1", "book-1", 150.0, TOTAL, SAVED_AT, readOrder = 1, unfinishFirst = true)
            assertEquals(2, repository.savedProgress.size)
            assertEquals(150.0, server.currentTimeSeconds, 0.0)
            assertFalse(server.isFinished)
            assertEquals(SAVED_AT, server.lastUpdateMillis)
            assertTrue(store.queued.isEmpty())
        }

    @Test
    fun `without the two steps the server would drop the place`() =
        runTest {
            val server = AudiobookshelfProgressServer(currentTimeSeconds = TOTAL, isFinished = true)
            useCase(
                audiobookRepository = server.over(repository),
            )(BASE_URL, TOKEN, "lib-1", "book-1", 150.0, TOTAL, SAVED_AT, readOrder = 1)
            assertEquals(0.0, server.currentTimeSeconds, 0.0)
        }

    @Test
    fun `a sync that finds a save already on its way leaves it to that save, so it can't land after a newer one`() =
        runTest {
            val server = AudiobookshelfProgressServer(hasRecord = false)
            val onItsWay = CompletableDeferred<Unit>()
            val answer = CompletableDeferred<Unit>()
            val newerSent = CompletableDeferred<Unit>()
            val network =
                object : AudiobookRepository by server.over(repository) {
                    override suspend fun saveProgress(
                        baseUrl: String,
                        accessToken: String,
                        audiobookId: String,
                        progress: PlaybackProgress,
                    ): DomainResult<Unit> {
                        when {
                            !onItsWay.isCompleted -> {
                                onItsWay.complete(Unit)
                                answer.await()
                            }

                            // a second send of it while the first is still out (the sync's) is slow,
                            // landing after the newer save
                            !answer.isCompleted -> {
                                newerSent.await()
                            }
                        }
                        return server.over(repository).saveProgress(baseUrl, accessToken, audiobookId, progress)
                    }
                }
            val sync = syncUseCase(network)
            val save = useCase(network, sync)
            // nothing queued before it, so it goes straight out, its row queued while it's on its way
            val first = launch { save(BASE_URL, TOKEN, "lib-1", "book-1", 100.0, TOTAL, 1_000L, readOrder = 1) }
            onItsWay.await()
            // the background sync runs meanwhile, and finds that row
            val syncing = launch { sync() }
            advanceUntilIdle()
            answer.complete(Unit)
            first.join()
            save(BASE_URL, TOKEN, "lib-1", "book-1", 200.0, TOTAL, 2_000L, readOrder = 2)
            newerSent.complete(Unit)
            syncing.join()
            assertEquals(listOf(100.0, 200.0), server.history)
            assertEquals(200.0, server.currentTimeSeconds, 0.0)
            assertTrue(store.queued.isEmpty())
        }

    @Test
    fun `a save the server turns down for good leaves the queue and the shelf`() =
        runTest {
            repository.saveProgressResult = DomainResult.Failure(CatalogError.NOT_FOUND)
            assertEquals(ProgressSaveResult.NOT_SAVED, save(absoluteSeconds = 60.0, totalSeconds = TOTAL))
            assertTrue(store.queued.isEmpty())
            assertTrue(repository.shelf.isEmpty())
            assertEquals(listOf("book-1"), repository.droppedFromShelf)
            assertEquals(0, scheduler.scheduleCount)
        }

    @Test
    fun `a save answered with a 401 stays queued for when the session comes back`() =
        runTest {
            repository.saveProgressResult = DomainResult.Failure(CatalogError.AUTH)
            assertEquals(ProgressSaveResult.QUEUED, save(absoluteSeconds = 60.0, totalSeconds = TOTAL))
            assertEquals(
                60.0,
                store.queued
                    .single()
                    .progress.currentTimeSeconds,
                0.0,
            )
            assertEquals(60.0, repository.shelf.getValue("book-1"), 0.0)
            assertEquals(1, scheduler.scheduleCount)
        }

    @Test
    fun `a save whose session ended while it waited writes and sends nothing`() =
        runTest {
            sessionStore.clearSession()
            assertEquals(ProgressSaveResult.NOT_SAVED, save(absoluteSeconds = 60.0, totalSeconds = TOTAL))
            assertTrue(store.queued.isEmpty())
            assertTrue(repository.recordedProgress.isEmpty())
            assertTrue(repository.savedProgress.isEmpty())
        }

    @Test
    fun `a save made for a sign-in since replaced writes nothing into the next account's data`() =
        runTest {
            sessionStore.clearSession()
            sessionStore.saveSession(testSession().copy(accessToken = "theirs", userId = "user-9"))
            assertEquals(ProgressSaveResult.NOT_SAVED, save(absoluteSeconds = 60.0, totalSeconds = TOTAL))
            assertTrue(store.queued.isEmpty())
            assertTrue(repository.shelf.isEmpty())
        }

    @Test
    fun `a book with queued progress takes the server's more recent progress instead of sending its own`() =
        runTest {
            store.put("lib-1", "book-1", at(300.0))
            repository.fetchProgressResult = DomainResult.Success(at(600.0, lastUpdateMillis = SAVED_AT + 1))
            val result = save(absoluteSeconds = 320.0, totalSeconds = TOTAL)
            assertEquals(ProgressSaveResult.SAVED, result)
            assertTrue(repository.savedProgress.isEmpty())
            assertTrue(store.queued.isEmpty())
            assertEquals(listOf(320.0, 600.0), repository.recordedProgress.map { it.positionSeconds })
        }

    @Test
    fun `a book with queued progress sends its own when it is more recent`() =
        runTest {
            store.put("lib-1", "book-1", at(300.0))
            repository.fetchProgressResult = DomainResult.Success(at(250.0, lastUpdateMillis = SAVED_AT - 1))
            val result = save(absoluteSeconds = 320.0, totalSeconds = TOTAL)
            assertEquals(ProgressSaveResult.SAVED, result)
            assertEquals(at(320.0, lastUpdateMillis = SAVED_AT), repository.savedProgress.single())
            assertTrue(store.queued.isEmpty())
        }

    @Test
    fun `a book with queued progress stays queued while the server can't be reached`() =
        runTest {
            store.put("lib-1", "book-1", at(300.0))
            repository.fetchProgressResult = DomainResult.Failure(CatalogError.CONNECTIVITY_UNAVAILABLE)
            val result = save(absoluteSeconds = 320.0, totalSeconds = TOTAL)
            assertEquals(ProgressSaveResult.QUEUED, result)
            assertEquals(
                320.0,
                store.queued
                    .single()
                    .progress.currentTimeSeconds,
                0.001,
            )
            assertEquals(1, scheduler.scheduleCount)
        }

    /** Reads made so far, each save one after the last. */
    private var reads = 0L

    private suspend fun save(
        absoluteSeconds: Double,
        totalSeconds: Double?,
        audiobookId: String = "book-1",
    ): ProgressSaveResult = useCase()(BASE_URL, TOKEN, "lib-1", audiobookId, absoluteSeconds, totalSeconds, SAVED_AT, ++reads)

    private val coordinator by lazy {
        SessionRefreshCoordinator(sessionStore, FakeAuthRepository(LoginResult.Success(LoginData("new-access", "refresh-2", "user-1"))))
    }

    private fun syncUseCase(audiobookRepository: AudiobookRepository = repository) =
        SyncPendingProgressUseCase(
            pendingProgressStore = store,
            audiobookRepository = audiobookRepository,
            getValidSessionUseCase = GetValidSessionUseCase(sessionStore, coordinator),
            pulledProgressEvents = PulledProgressEvents(),
            sessionOwnership = coordinator,
            accountDataLock = lock,
        )

    private fun useCase(
        audiobookRepository: AudiobookRepository = repository,
        sync: SyncPendingProgressUseCase = syncUseCase(),
    ): SavePlaybackProgressUseCase =
        SavePlaybackProgressUseCase(
            audiobookRepository = audiobookRepository,
            pendingProgressStore = store,
            syncPendingProgress = sync,
            progressSyncScheduler = scheduler,
            calculator = PlaybackPositionCalculator(),
            sessionOwnership = coordinator,
            accountDataLock = lock,
        )

    private fun testSession() =
        LoginSession(
            accessToken = TOKEN,
            refreshToken = "refresh-1",
            userId = "user-1",
            username = "demo",
            baseUrl = BASE_URL,
        )

    private fun at(
        seconds: Double,
        lastUpdateMillis: Long = 0L,
    ) = PlaybackProgress(seconds, durationSeconds = TOTAL, isFinished = false, lastUpdateMillis = lastUpdateMillis)

    private companion object {
        const val BASE_URL = "https://example.com"
        const val TOKEN = "token"
        const val TOTAL = 7_200.0
        const val SAVED_AT = 1_000L
    }
}
