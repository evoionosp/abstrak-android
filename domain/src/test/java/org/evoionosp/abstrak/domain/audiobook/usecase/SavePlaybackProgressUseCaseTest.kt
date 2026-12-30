package org.evoionosp.abstrak.domain.audiobook.usecase
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.evoionosp.abstrak.domain.audiobook.model.LastBook
import org.evoionosp.abstrak.domain.audiobook.model.PlaybackProgress
import org.evoionosp.abstrak.domain.audiobook.playback.PlaybackPositionCalculator
import org.evoionosp.abstrak.domain.audiobook.playback.ProgressMerge
import org.evoionosp.abstrak.domain.audiobook.repository.AudiobookRepository
import org.evoionosp.abstrak.domain.audiobook.sync.ProgressSendGate
import org.evoionosp.abstrak.domain.audiobook.sync.SignOutFlush
import org.evoionosp.abstrak.domain.auth.SessionRefreshCoordinator
import org.evoionosp.abstrak.domain.auth.model.LoginData
import org.evoionosp.abstrak.domain.auth.model.LoginResult
import org.evoionosp.abstrak.domain.library.model.CatalogError
import org.evoionosp.abstrak.domain.library.model.DomainResult
import org.evoionosp.abstrak.domain.server.ServerReachability
import org.evoionosp.abstrak.domain.session.AccountDataLock
import org.evoionosp.abstrak.domain.session.LoginSession
import org.evoionosp.abstrak.domain.session.usecase.GetValidSessionUseCase
import org.evoionosp.abstrak.domain.testing.AudiobookshelfProgressServer
import org.evoionosp.abstrak.domain.testing.FakeAudiobookRepository
import org.evoionosp.abstrak.domain.testing.FakeAuthRepository
import org.evoionosp.abstrak.domain.testing.FakeLastBookStore
import org.evoionosp.abstrak.domain.testing.FakePendingProgressStore
import org.evoionosp.abstrak.domain.testing.FakeProgressSyncScheduler
import org.evoionosp.abstrak.domain.testing.FakeServerReachability
import org.evoionosp.abstrak.domain.testing.FakeSessionStore
import org.evoionosp.abstrak.domain.testing.RecordedProgress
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
    private val lastBook = FakeLastBookStore()
    private val reachability = FakeServerReachability()
    private val gate = ProgressSendGate(reachability)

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
            assertEquals(ProgressSaveResult.NOT_SAVED, late)
        }

    @Test
    fun `after the clock is set back, a save read later is still the newest`() =
        runTest {
            val saves = useCase()
            saves(BASE_URL, TOKEN, "lib-1", "book-1", 120.0, 300.0, updatedAtMillis = 600_000L, readOrder = 1)
            val reset = saves(BASE_URL, TOKEN, "lib-1", "book-1", 0.0, 300.0, updatedAtMillis = 1_000L, readOrder = 2)
            assertEquals(ProgressSaveResult.SAVED, reset)
            assertEquals(listOf(120.0, 0.0), repository.savedProgress.map { it.currentTimeSeconds })
            assertEquals(1_000L, repository.savedProgress.last().lastUpdateMillis)
            assertFalse(repository.isOnShelf("book-1"))
        }

    @Test
    fun `after the clock is set back, a save replaces the book's queued progress and goes out`() =
        runTest {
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
    fun `records the position on the device, dated when it was read`() =
        runTest {
            save(absoluteSeconds = 120.0, totalSeconds = 300.0)
            assertEquals(listOf(RecordedProgress("book-1", 120.0, isFinished = false)), repository.recordedProgress)
            assertEquals(
                PlaybackProgress(120.0, 300.0, isFinished = false, lastUpdateMillis = SAVED_AT),
                repository.deviceProgress.value["book-1"],
            )
        }

    @Test
    fun `a save is queued before it's recorded on the device, so a read of the server's records can't drop it`() =
        runTest {
            var queuedWhenRecorded: Double? = null
            repository.beforeRecord = { queuedWhenRecorded = store.get("book-1")?.progress?.currentTimeSeconds }
            save(absoluteSeconds = 120.0, totalSeconds = 300.0)
            assertEquals(120.0, queuedWhenRecorded)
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
    fun `a fresh un-finish interrupted after its first send keeps the place for a later sync`() =
        runTest(UnconfinedTestDispatcher()) {
            val server = AudiobookshelfProgressServer(currentTimeSeconds = TOTAL, isFinished = true)
            val secondSend = CompletableDeferred<Unit>()
            val network =
                object : AudiobookRepository by server.over(repository) {
                    override suspend fun saveProgress(
                        baseUrl: String,
                        accessToken: String,
                        audiobookId: String,
                        progress: PlaybackProgress,
                    ): DomainResult<Unit> {
                        if (server.history.isNotEmpty()) {
                            secondSend.complete(Unit)
                            awaitCancellation()
                        }
                        return server.over(repository).saveProgress(baseUrl, accessToken, audiobookId, progress)
                    }
                }
            val saving =
                launch { useCase(network)(BASE_URL, TOKEN, "lib-1", "book-1", 150.0, TOTAL, SAVED_AT, readOrder = 1, unfinishFirst = true) }
            secondSend.await()
            saving.cancel()
            saving.join()
            assertEquals(at(150.0, SAVED_AT), store.queued.single().progress)
            assertEquals(0.0, server.currentTimeSeconds, 0.0)
            assertEquals(ProgressSyncResult.DONE, syncUseCase(server.over(repository))())
            assertEquals(listOf(0.0, 150.0), server.history)
            assertTrue(store.queued.isEmpty())
        }

    @Test
    fun `a fresh un-finish whose second send fails keeps the place for a later sync`() =
        runTest {
            val server = AudiobookshelfProgressServer(currentTimeSeconds = TOTAL, isFinished = true)
            val network =
                object : AudiobookRepository by server.over(repository) {
                    override suspend fun saveProgress(
                        baseUrl: String,
                        accessToken: String,
                        audiobookId: String,
                        progress: PlaybackProgress,
                    ): DomainResult<Unit> {
                        if (server.history.isNotEmpty()) return DomainResult.Failure(CatalogError.NETWORK)
                        return server.over(repository).saveProgress(baseUrl, accessToken, audiobookId, progress)
                    }
                }
            assertEquals(
                ProgressSaveResult.QUEUED,
                useCase(network)(BASE_URL, TOKEN, "lib-1", "book-1", 150.0, TOTAL, SAVED_AT, readOrder = 1, unfinishFirst = true),
            )
            assertEquals(1, scheduler.scheduleCount)
            val resume = ResolveResumePositionUseCase(server.over(repository), store, reachability)
            val onDevice =
                resume.onDevice(
                    org.evoionosp.abstrak.domain.testing
                        .testAudiobook(),
                )
            val onServer = resume.fromServer(BASE_URL, TOKEN, "book-1")
            assertEquals(150.0, ProgressMerge.newest(onDevice, onServer)!!.currentTimeSeconds, 0.0)
            assertEquals(SAVED_AT - 1L, server.lastUpdateMillis)
            assertEquals(ProgressSyncResult.DONE, syncUseCase(server.over(repository))())
            assertEquals(listOf(0.0, 150.0), server.history)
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

                            // a second send of it while the first is still out (the sync's) lands after the newer save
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
    fun `a save the server turns down for good leaves the queue and the device's records`() =
        runTest {
            repository.saveProgressResult = DomainResult.Failure(CatalogError.NOT_FOUND)
            assertEquals(ProgressSaveResult.NOT_SAVED, save(absoluteSeconds = 60.0, totalSeconds = TOTAL))
            assertTrue(store.queued.isEmpty())
            assertTrue(repository.deviceProgress.value.isEmpty())
            assertEquals(listOf("book-1"), repository.droppedProgress)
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
            assertEquals(
                60.0,
                repository.deviceProgress.value
                    .getValue("book-1")
                    .currentTimeSeconds,
                0.0,
            )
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
            assertTrue(repository.deviceProgress.value.isEmpty())
        }

    @Test
    fun `a successful save answered across a same-account sign-in leaves the queue alone`() =
        runTest { assertLateSaveDoesNotSettle(DomainResult.Success(Unit)) }

    @Test
    fun `a rejected save answered across a same-account sign-in leaves the queue and record alone`() =
        runTest { assertLateSaveDoesNotSettle(DomainResult.Failure(CatalogError.NOT_FOUND)) }

    private suspend fun TestScope.assertLateSaveDoesNotSettle(answer: DomainResult<Unit>) {
        val requested = CompletableDeferred<Unit>()
        val reply = CompletableDeferred<Unit>()
        val network =
            object : AudiobookRepository by repository {
                override suspend fun saveProgress(
                    baseUrl: String,
                    accessToken: String,
                    audiobookId: String,
                    progress: PlaybackProgress,
                ): DomainResult<Unit> {
                    requested.complete(Unit)
                    reply.await()
                    return answer
                }
            }
        val saving = async { useCase(network)(BASE_URL, TOKEN, "lib-1", "book-1", 120.0, TOTAL, SAVED_AT, readOrder = 1) }
        requested.await()
        val locked = CompletableDeferred<Unit>()
        val replace = CompletableDeferred<Unit>()
        val signingIn =
            launch {
                lock.withLock {
                    locked.complete(Unit)
                    replace.await()
                    sessionStore.saveSession(testSession().copy(accessToken = "next-token", signInId = "next-sign-in"))
                }
            }
        locked.await()
        reply.complete(Unit)
        advanceUntilIdle()
        replace.complete(Unit)
        signingIn.join()
        assertEquals(ProgressSaveResult.QUEUED, saving.await())
        assertEquals(at(120.0, SAVED_AT), store.queued.single().progress)
        assertEquals(at(120.0, SAVED_AT), repository.deviceProgress.value["book-1"])
        assertTrue(repository.droppedProgress.isEmpty())
        assertEquals(1, scheduler.scheduleCount)
    }

    @Test
    fun `a fresh un-finish stops before its second send when another sign-in takes over`() =
        runTest {
            var sends = 0
            val network =
                object : AudiobookRepository by repository {
                    override suspend fun saveProgress(
                        baseUrl: String,
                        accessToken: String,
                        audiobookId: String,
                        progress: PlaybackProgress,
                    ): DomainResult<Unit> {
                        sends++
                        sessionStore.saveSession(testSession().copy(accessToken = "next-token", signInId = "next-sign-in"))
                        return DomainResult.Success(Unit)
                    }
                }
            assertEquals(
                ProgressSaveResult.QUEUED,
                useCase(network)(BASE_URL, TOKEN, "lib-1", "book-1", 120.0, TOTAL, SAVED_AT, readOrder = 1, unfinishFirst = true),
            )
            assertEquals(1, sends)
            assertEquals(at(120.0, SAVED_AT), store.queued.single().progress)
        }

    @Test
    fun `a save of the last book records its place there, a finish included`() =
        runTest {
            lastBook.lastBook = LastBook("account", "lib-1", "book-1", at(10.0))
            save(absoluteSeconds = 60.0, totalSeconds = TOTAL)
            assertEquals(at(60.0, lastUpdateMillis = SAVED_AT), lastBook.lastBook!!.place)
            save(absoluteSeconds = TOTAL - 1.0, totalSeconds = TOTAL)
            assertTrue(lastBook.lastBook!!.place.isFinished)
        }

    @Test
    fun `a save of another book leaves the last book as it was`() =
        runTest {
            val last = LastBook("account", "lib-1", "book-2", at(10.0))
            lastBook.lastBook = last
            save(absoluteSeconds = 60.0, totalSeconds = TOTAL)
            assertEquals(last, lastBook.lastBook)
        }

    @Test
    fun `a save whose session ended leaves the last book as it was`() =
        runTest {
            val last = LastBook("account", "lib-1", "book-1", at(10.0))
            lastBook.lastBook = last
            sessionStore.clearSession()
            save(absoluteSeconds = 60.0, totalSeconds = TOTAL)
            assertEquals(last, lastBook.lastBook)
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
            assertEquals(listOf(320.0), repository.recordedProgress.map { it.positionSeconds })
            assertEquals(
                600.0,
                repository.deviceProgress.value
                    .getValue("book-1")
                    .currentTimeSeconds,
                0.0,
            )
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

    @Test
    fun `while the server is out of reach, saves stay queued but for one try a minute, and go again once it's over`() =
        runTest {
            reachability.unreachable = true
            repository.saveProgressResult = DomainResult.Failure(CatalogError.NETWORK)
            repository.fetchProgressResult = DomainResult.Failure(CatalogError.NETWORK)
            assertEquals(ProgressSaveResult.QUEUED, save(absoluteSeconds = 100.0, totalSeconds = 300.0))
            assertEquals(ProgressSaveResult.QUEUED, save(absoluteSeconds = 115.0, totalSeconds = 300.0))
            assertEquals(ProgressSaveResult.QUEUED, save(absoluteSeconds = 130.0, totalSeconds = 300.0))
            // the minute's one try went with the first save; the next ones waited in the queue, the newest kept
            assertEquals(listOf(100.0), repository.savedProgress.map { it.currentTimeSeconds })
            assertTrue(repository.fetchedProgressBooks.isEmpty())
            assertEquals(
                130.0,
                store.queued
                    .single()
                    .progress.currentTimeSeconds,
                0.001,
            )
            assertTrue(scheduler.scheduleCount > 0)
            // the server is in reach again: the next save goes, through the queue
            reachability.unreachable = false
            repository.saveProgressResult = DomainResult.Success(Unit)
            repository.fetchProgressResult = DomainResult.Success(null)
            assertEquals(ProgressSaveResult.SAVED, save(absoluteSeconds = 145.0, totalSeconds = 300.0))
            assertEquals(listOf(100.0, 145.0), repository.savedProgress.map { it.currentTimeSeconds })
            assertTrue(store.queued.isEmpty())
        }

    @Test
    fun `with the server hung, progress tries are a minute apart, the one that put it out of reach included`() =
        runTest {
            val hung = HungServer()
            val gate = ProgressSendGate(hung) { hung.now }
            val sync = syncUseCase(hung.repository, gate)
            val save = useCase(hung.repository, sync, gate)
            // playing, a save every 15 s, and the queue's worker every 30 s, for five minutes
            var played = 0L
            while (played < 300_000L) {
                save(BASE_URL, TOKEN, "lib-1", "book-1", 100.0 + played / 1_000.0, 3_600.0, hung.now, ++reads)
                if (played % 30_000L == 0L) sync()
                played += 15_000L
                hung.now = maxOf(hung.now, START + played)
            }
            assertTrue("tried at ${hung.tries}", hung.tries.size >= 4)
            assertTrue("tried at ${hung.tries}", hung.tries.zipWithNext { a, b -> b - a }.all { it >= 60_000L })
            assertEquals(1, store.queued.size)
        }

    /**
     * A server that takes each request and never answers, as the app's clients see it: a request fails after the read
     * limit, 10 s, and puts the server out of reach for a minute from then.
     */
    private inner class HungServer : ServerReachability {
        var now = START
        val tries = mutableListOf<Long>()
        private var unreachableUntil = 0L

        override fun isUnreachable(): Boolean = now < unreachableUntil

        val repository =
            object : AudiobookRepository by this@SavePlaybackProgressUseCaseTest.repository {
                override suspend fun saveProgress(
                    baseUrl: String,
                    accessToken: String,
                    audiobookId: String,
                    progress: PlaybackProgress,
                ): DomainResult<Unit> = hang()

                override suspend fun fetchProgress(
                    baseUrl: String,
                    accessToken: String,
                    audiobookId: String,
                ): DomainResult<PlaybackProgress?> = hang()
            }

        private fun <T> hang(): DomainResult<T> {
            tries += now
            now += 10_000L
            unreachableUntil = now + 60_000L
            return DomainResult.Failure(CatalogError.NETWORK)
        }
    }

    @Test
    fun `the sign-out's flush tries the server though it's out of reach and its minute's try went`() =
        runTest {
            reachability.unreachable = true
            repository.saveProgressResult = DomainResult.Failure(CatalogError.NETWORK)
            save(absoluteSeconds = 100.0, totalSeconds = 300.0, audiobookId = "book-2")
            repository.saveProgressResult = DomainResult.Success(Unit)
            assertEquals(ProgressSaveResult.SAVED, SignOutFlush.run { save(absoluteSeconds = 160.0, totalSeconds = 300.0) })
            assertEquals(listOf("book-2", "book-1"), repository.savedProgressBooks)
        }

    private var reads = 0L

    private suspend fun save(
        absoluteSeconds: Double,
        totalSeconds: Double?,
        audiobookId: String = "book-1",
    ): ProgressSaveResult = useCase()(BASE_URL, TOKEN, "lib-1", audiobookId, absoluteSeconds, totalSeconds, SAVED_AT, ++reads)

    private val coordinator by lazy {
        SessionRefreshCoordinator(sessionStore, FakeAuthRepository(LoginResult.Success(LoginData("new-access", "refresh-2", "user-1"))))
    }

    private fun syncUseCase(
        audiobookRepository: AudiobookRepository = repository,
        sendGate: ProgressSendGate = gate,
    ) = SyncPendingProgressUseCase(
        pendingProgressStore = store,
        audiobookRepository = audiobookRepository,
        getValidSessionUseCase = GetValidSessionUseCase(sessionStore, coordinator),
        sessionOwnership = coordinator,
        accountDataLock = lock,
        lastBookStore = lastBook,
        sendGate = sendGate,
    )

    private fun useCase(
        audiobookRepository: AudiobookRepository = repository,
        sync: SyncPendingProgressUseCase = syncUseCase(),
        sendGate: ProgressSendGate = gate,
    ): SavePlaybackProgressUseCase =
        SavePlaybackProgressUseCase(
            audiobookRepository = audiobookRepository,
            pendingProgressStore = store,
            syncPendingProgress = sync,
            progressSyncScheduler = scheduler,
            calculator = PlaybackPositionCalculator(),
            sessionOwnership = coordinator,
            accountDataLock = lock,
            lastBookStore = lastBook,
            sendGate = sendGate,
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

        /** When the hung server's test starts, on its clock. */
        const val START = 1_000_000L
    }
}
