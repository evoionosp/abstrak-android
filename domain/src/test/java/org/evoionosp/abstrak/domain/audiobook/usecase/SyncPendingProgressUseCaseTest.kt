package org.evoionosp.abstrak.domain.audiobook.usecase
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.evoionosp.abstrak.domain.audiobook.model.LastBook
import org.evoionosp.abstrak.domain.audiobook.model.PlaybackProgress
import org.evoionosp.abstrak.domain.audiobook.playback.PlaybackPositionCalculator
import org.evoionosp.abstrak.domain.audiobook.repository.ProgressRepository
import org.evoionosp.abstrak.domain.audiobook.sync.ProgressSendGate
import org.evoionosp.abstrak.domain.audiobook.sync.SignOutFlush
import org.evoionosp.abstrak.domain.auth.SessionRefreshCoordinator
import org.evoionosp.abstrak.domain.auth.model.AuthError
import org.evoionosp.abstrak.domain.auth.model.LoginData
import org.evoionosp.abstrak.domain.auth.model.LoginResult
import org.evoionosp.abstrak.domain.auth.repository.AuthRepository
import org.evoionosp.abstrak.domain.library.model.CatalogError
import org.evoionosp.abstrak.domain.library.model.DomainResult
import org.evoionosp.abstrak.domain.session.AccountDataLock
import org.evoionosp.abstrak.domain.session.LoginSession
import org.evoionosp.abstrak.domain.session.SessionOwnership
import org.evoionosp.abstrak.domain.session.usecase.GetValidSessionUseCase
import org.evoionosp.abstrak.domain.testing.AudiobookshelfProgressServer
import org.evoionosp.abstrak.domain.testing.FakeAudiobookRepository
import org.evoionosp.abstrak.domain.testing.FakeAuthRepository
import org.evoionosp.abstrak.domain.testing.FakeLastBookStore
import org.evoionosp.abstrak.domain.testing.FakePendingProgressStore
import org.evoionosp.abstrak.domain.testing.FakeProgressSyncScheduler
import org.evoionosp.abstrak.domain.testing.FakeServerReachability
import org.evoionosp.abstrak.domain.testing.FakeSessionStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncPendingProgressUseCaseTest {
    private val store = FakePendingProgressStore()
    private val repository = FakeAudiobookRepository()
    private val lock = AccountDataLock()
    private val lastBook = FakeLastBookStore()
    private val reachability = FakeServerReachability()
    private val sendGate = ProgressSendGate(reachability)

    @Test
    fun `sends queued progress updated more recently than the server's, dated when it was saved`() =
        runTest {
            store.put("lib-1", "book-1", at(600.0, lastUpdateMillis = 5L))
            repository.deviceProgress.value = mapOf("book-1" to at(600.0, lastUpdateMillis = 5L))
            repository.fetchProgressResult = DomainResult.Success(at(300.0, lastUpdateMillis = 4L))
            val result = sync()()
            assertEquals(ProgressSyncResult.DONE, result)
            assertEquals(listOf(at(600.0, lastUpdateMillis = 5L)), repository.savedProgress)
            assertTrue(store.queued.isEmpty())
            // the server's older record doesn't replace the device's
            assertEquals(at(600.0, lastUpdateMillis = 5L), repository.deviceProgress.value["book-1"])
        }

    @Test
    fun `never sends an older device position when the server's is more recent`() =
        runTest {
            store.put("lib-1", "book-1", at(600.0, lastUpdateMillis = 5L))
            repository.fetchProgressResult = DomainResult.Success(at(200.0, lastUpdateMillis = 6L))
            val result = sync()()
            assertEquals(ProgressSyncResult.DONE, result)
            assertTrue(repository.savedProgress.isEmpty())
            assertTrue(store.queued.isEmpty())
            // the device's record is the server's now, which a book in the player follows
            assertEquals(at(200.0, lastUpdateMillis = 6L), repository.deviceProgress.value["book-1"])
        }

    @Test
    fun `sends queued progress the server has none of`() =
        runTest {
            store.put("lib-1", "book-1", at(600.0, lastUpdateMillis = 5L))
            repository.fetchProgressResult = DomainResult.Success(null)
            sync()()
            assertEquals(listOf(at(600.0, lastUpdateMillis = 5L)), repository.savedProgress)
            assertTrue(store.queued.isEmpty())
        }

    @Test
    fun `pulls server progress updated more recently than the queued instead of sending it`() =
        runTest {
            store.put("lib-1", "book-1", at(300.0, lastUpdateMillis = 5L))
            repository.fetchProgressResult = DomainResult.Success(at(600.0, lastUpdateMillis = 6L))
            val result = sync()()
            assertEquals(ProgressSyncResult.DONE, result)
            assertTrue(repository.savedProgress.isEmpty())
            assertTrue(store.queued.isEmpty())
            assertEquals(at(600.0, lastUpdateMillis = 6L), repository.deviceProgress.value["book-1"])
        }

    @Test
    fun `the server's newer place pulled for the last book is its place now, a finish included`() =
        runTest {
            lastBook.lastBook = LastBook("account", "lib-1", "book-1", at(300.0, lastUpdateMillis = 5L))
            store.put("lib-1", "book-1", at(300.0, lastUpdateMillis = 5L))
            repository.fetchProgressResult = DomainResult.Success(finished(lastUpdateMillis = 6L))
            sync()()
            assertEquals(finished(lastUpdateMillis = 6L), lastBook.lastBook!!.place)
        }

    @Test
    fun `a tie with the server's update keeps the server's progress`() =
        runTest {
            store.put("lib-1", "book-1", at(300.0, lastUpdateMillis = 5L))
            repository.fetchProgressResult = DomainResult.Success(at(300.0, lastUpdateMillis = 5L))
            sync()()
            assertTrue(repository.savedProgress.isEmpty())
            assertTrue(store.queued.isEmpty())
        }

    @Test
    fun `pulls a book finished on another device`() =
        runTest {
            store.put("lib-1", "book-1", at(300.0, lastUpdateMillis = 5L))
            repository.fetchProgressResult = DomainResult.Success(finished(lastUpdateMillis = 6L))
            sync()()
            assertTrue(repository.savedProgress.isEmpty())
            assertTrue(
                repository.deviceProgress.value
                    .getValue("book-1")
                    .isFinished,
            )
        }

    @Test
    fun `sends a book finished on this device more recently`() =
        runTest {
            store.put("lib-1", "book-1", finished(lastUpdateMillis = 5L))
            repository.fetchProgressResult = DomainResult.Success(at(600.0, lastUpdateMillis = 4L))
            sync()()
            assertEquals(listOf(finished(lastUpdateMillis = 5L)), repository.savedProgress)
        }

    @Test
    fun `listening again to a book finished on the server un-finishes it first, so the place sticks`() =
        runTest {
            store.put("lib-1", "book-1", at(120.0, lastUpdateMillis = 5L))
            val server = AudiobookshelfProgressServer(currentTimeSeconds = 7_200.0, isFinished = true, lastUpdateMillis = 4L)
            assertEquals(ProgressSyncResult.DONE, sync(progressRepository = server.over(repository))())
            // the first send un-finishes it (the server drops its position), the second puts it at 2:00
            assertEquals(listOf(120.0, 120.0), repository.savedProgress.map { it.currentTimeSeconds })
            assertEquals(listOf(0.0, 120.0), server.history)
            assertFalse(server.isFinished)
            assertEquals(5L, server.lastUpdateMillis)
            assertTrue(store.queued.isEmpty())
        }

    @Test
    fun `a book finished on the server goes back to its start, or finishes again, in one send`() =
        runTest {
            repository.fetchProgressResult = DomainResult.Success(finished(lastUpdateMillis = 4L))
            for (place in listOf(at(0.0, lastUpdateMillis = 5L), finished(lastUpdateMillis = 6L))) {
                repository.savedProgress.clear()
                store.put("lib-1", "book-1", place)
                assertEquals(ProgressSyncResult.DONE, sync()())
                assertEquals(listOf(place), repository.savedProgress)
            }
        }

    @Test
    fun `a queued un-finish whose second send fails resends the place on the next run`() =
        runTest {
            val place = at(120.0, lastUpdateMillis = 5L)
            store.put("lib-1", "book-1", place)
            lastBook.lastBook = LastBook("account", "lib-1", "book-1", place)
            val server = AudiobookshelfProgressServer(currentTimeSeconds = 7_200.0, isFinished = true, lastUpdateMillis = 4L)
            val network =
                object : ProgressRepository by server.over(repository) {
                    override suspend fun saveProgress(
                        baseUrl: String,
                        accessToken: String,
                        audiobookId: String,
                        progress: PlaybackProgress,
                    ): DomainResult<Unit> {
                        repository.saveProgressResult =
                            if (repository.savedProgress.size ==
                                1
                            ) {
                                DomainResult.Failure(CatalogError.NETWORK)
                            } else {
                                DomainResult.Success(Unit)
                            }
                        return server.over(repository).saveProgress(baseUrl, accessToken, audiobookId, progress)
                    }
                }
            assertEquals(ProgressSyncResult.RETRY, sync(progressRepository = network)())
            assertEquals(0.0, server.currentTimeSeconds, 0.0)
            assertEquals(4L, server.lastUpdateMillis)
            assertEquals(place, store.queued.single().progress)
            // A new run has no memory of the first step, only the queue and the server's echo.
            assertEquals(ProgressSyncResult.DONE, sync(progressRepository = network)())
            assertEquals(listOf(0.0, 120.0), server.history)
            assertEquals(place, lastBook.lastBook!!.place)
            assertTrue(store.queued.isEmpty())
        }

    @Test
    fun `an equal-dated reset on the server wins over a queued place`() =
        runTest {
            val reset = at(0.0, lastUpdateMillis = 5L)
            store.put("lib-1", "book-1", at(120.0, lastUpdateMillis = 5L))
            lastBook.lastBook = LastBook("account", "lib-1", "book-1", at(120.0, lastUpdateMillis = 5L))
            repository.fetchProgressResult = DomainResult.Success(reset)
            assertEquals(ProgressSyncResult.DONE, sync()())
            assertTrue(repository.savedProgress.isEmpty())
            assertTrue(store.queued.isEmpty())
            assertEquals(reset, lastBook.lastBook!!.place)
        }

    @Test
    fun `a newer server reset still wins over a queued place`() =
        runTest {
            store.put("lib-1", "book-1", at(120.0, lastUpdateMillis = 5L))
            repository.fetchProgressResult = DomainResult.Success(at(0.0, lastUpdateMillis = 6L))
            assertEquals(ProgressSyncResult.DONE, sync()())
            assertTrue(repository.savedProgress.isEmpty())
            assertTrue(store.queued.isEmpty())
        }

    @Test
    fun `keeps the queue while the server can't be reached`() =
        runTest {
            store.put("lib-1", "book-1", at(600.0))
            repository.fetchProgressResult = DomainResult.Failure(CatalogError.CONNECTIVITY_UNAVAILABLE)
            val result = sync()()
            assertEquals(ProgressSyncResult.RETRY, result)
            assertEquals(1, store.queued.size)
            assertTrue(repository.savedProgress.isEmpty())
        }

    @Test
    fun `keeps the queue when the server fails the save`() =
        runTest {
            store.put("lib-1", "book-1", at(600.0))
            repository.saveProgressResult = DomainResult.Failure(CatalogError.UNKNOWN)
            assertEquals(ProgressSyncResult.RETRY, sync()())
            assertEquals(1, store.queued.size)
        }

    @Test
    fun `stops without a session, keeping the queue`() =
        runTest {
            store.put("lib-1", "book-1", at(600.0))
            val result = sync(session = null)()
            assertEquals(ProgressSyncResult.SIGNED_OUT, result)
            assertEquals(1, store.queued.size)
            assertTrue(repository.fetchedProgressBooks.isEmpty())
        }

    @Test
    fun `a 401 while still signed in tries again, keeping the queue`() =
        runTest {
            // the authenticator leaves the 401 when the refresh itself failed for now
            store.put("lib-1", "book-1", at(600.0))
            repository.fetchProgressResult = DomainResult.Failure(CatalogError.AUTH)
            assertEquals(ProgressSyncResult.RETRY, sync()())
            assertEquals(1, store.queued.size)
        }

    @Test
    fun `a 401 once the session is gone stops, keeping the queue for when it comes back`() =
        runTest {
            store.put("lib-1", "book-1", at(600.0))
            val sessionStore = FakeSessionStore(testSession())
            val endsTheSession =
                object : ProgressRepository by repository {
                    override suspend fun fetchProgress(
                        baseUrl: String,
                        accessToken: String,
                        audiobookId: String,
                    ): DomainResult<PlaybackProgress?> {
                        sessionStore.clearSession()
                        return DomainResult.Failure(CatalogError.AUTH)
                    }
                }
            assertEquals(ProgressSyncResult.SIGNED_OUT, sync(sessionStore = sessionStore, progressRepository = endsTheSession)())
            assertEquals(1, store.queued.size)
        }

    @Test
    fun `drops progress of a book gone from the server, the device's record too`() =
        runTest {
            store.put("lib-1", "book-1", at(600.0))
            repository.deviceProgress.value = mapOf("book-1" to at(600.0))
            repository.saveProgressResult = DomainResult.Failure(CatalogError.NOT_FOUND)
            assertEquals(ProgressSyncResult.DONE, sync()())
            assertTrue(store.queued.isEmpty())
            assertTrue(repository.deviceProgress.value.isEmpty())
        }

    @Test
    fun `a book turned down for good doesn't hold up the books behind it`() =
        runTest {
            // a 403 reads as NOT_FOUND: no retry would ever get it through
            store.put("lib-1", "book-1", at(600.0, lastUpdateMillis = 5L))
            store.put("lib-1", "book-2", at(100.0, lastUpdateMillis = 6L))
            repository.saveProgressByBook = mapOf("book-1" to DomainResult.Failure(CatalogError.NOT_FOUND))
            assertEquals(ProgressSyncResult.DONE, sync()())
            assertEquals(listOf("book-1", "book-2"), repository.savedProgressBooks)
            assertTrue(store.queued.isEmpty())
            assertEquals(listOf("book-1"), repository.droppedProgress)
        }

    @Test
    fun `reads the queue once the session that sends it is in hand`() =
        runTest {
            store.put("lib-1", "book-a", at(600.0, lastUpdateMillis = 5L))
            val expired = testSession().copy(accessTokenExpiresAtEpochSeconds = 1L)
            // while the session refreshes, another account's sign-in empties the queue and queues its own
            val refreshing =
                object : AuthRepository by FakeAuthRepository(LoginResult.Failure(AuthError.UNEXPECTED)) {
                    override suspend fun refreshSession(
                        baseUrl: String,
                        refreshToken: String,
                    ): LoginResult {
                        store.remove(store.queued.single())
                        store.put("lib-1", "book-b", at(100.0, lastUpdateMillis = 6L))
                        return LoginResult.Success(LoginData("new-access", "refresh-2", "user-1"))
                    }
                }
            assertEquals(ProgressSyncResult.DONE, sync(session = expired, auth = refreshing)())
            assertEquals(listOf("book-b"), repository.fetchedProgressBooks)
        }

    @Test
    fun `sends nothing once another sign-in replaced the session it read`() =
        runTest {
            store.put("lib-1", "book-1", at(600.0))
            val sessionStore = FakeSessionStore(testSession())
            val coordinator = SessionRefreshCoordinator(sessionStore, FakeAuthRepository(LoginResult.Failure(AuthError.UNEXPECTED)))
            val replacedMidway =
                object : SessionOwnership {
                    override suspend fun isCurrent(accessToken: String): Boolean {
                        sessionStore.saveSession(testSession().copy(accessToken = "someone-else", userId = "user-9"))
                        return coordinator.isCurrent(accessToken)
                    }
                }
            val sync =
                SyncPendingProgressUseCase(
                    pendingProgressStore = store,
                    progressRepository = repository,
                    getValidSessionUseCase = GetValidSessionUseCase(sessionStore, coordinator),
                    sessionOwnership = replacedMidway,
                    accountDataLock = lock,
                    lastBookStore = lastBook,
                    sendGate = sendGate,
                )
            assertEquals(ProgressSyncResult.RETRY, sync())
            assertTrue(repository.fetchedProgressBooks.isEmpty())
            assertTrue(repository.savedProgress.isEmpty())
        }

    @Test
    fun `a successful queued send answered across a same-account sign-in leaves the queue alone`() =
        runTest { assertLateReplyDoesNotSettle(DomainResult.Success(Unit)) }

    @Test
    fun `a rejected queued send answered across a same-account sign-in leaves the queue and record alone`() =
        runTest { assertLateReplyDoesNotSettle(DomainResult.Failure(CatalogError.NOT_FOUND)) }

    @Test
    fun `a pulled place answered across a same-account sign-in leaves the queue and last book alone`() =
        runTest { assertLateReplyDoesNotSettle(pulled = true) }

    private suspend fun TestScope.assertLateReplyDoesNotSettle(
        answer: DomainResult<Unit> = DomainResult.Success(Unit),
        pulled: Boolean = false,
    ) {
        val place = at(300.0, lastUpdateMillis = 5L)
        store.put("lib-1", "book-1", place)
        repository.deviceProgress.value = mapOf("book-1" to place)
        lastBook.lastBook = LastBook("account", "lib-1", "book-1", place)
        val sessionStore = FakeSessionStore(testSession())
        val requested = CompletableDeferred<Unit>()
        val reply = CompletableDeferred<Unit>()
        val network =
            object : ProgressRepository by repository {
                override suspend fun fetchProgress(
                    baseUrl: String,
                    accessToken: String,
                    audiobookId: String,
                ): DomainResult<PlaybackProgress?> {
                    if (!pulled) return DomainResult.Success(null)
                    requested.complete(Unit)
                    reply.await()
                    return DomainResult.Success(at(600.0, lastUpdateMillis = 6L))
                }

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
        val syncing = async { sync(sessionStore = sessionStore, progressRepository = network)() }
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
        assertEquals(ProgressSyncResult.RETRY, syncing.await())
        assertEquals(place, store.queued.single().progress)
        assertEquals(place, lastBook.lastBook!!.place)
        assertEquals(place, repository.deviceProgress.value["book-1"])
        assertTrue(repository.droppedProgress.isEmpty())
    }

    @Test
    fun `a queued un-finish stops before its second send when another sign-in takes over`() =
        runTest {
            store.put("lib-1", "book-1", at(120.0, lastUpdateMillis = 5L))
            val sessionStore = FakeSessionStore(testSession())
            var sends = 0
            val network =
                object : ProgressRepository by repository {
                    override suspend fun fetchProgress(
                        baseUrl: String,
                        accessToken: String,
                        audiobookId: String,
                    ): DomainResult<PlaybackProgress?> = DomainResult.Success(finished(lastUpdateMillis = 4L))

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
            assertEquals(ProgressSyncResult.RETRY, sync(sessionStore = sessionStore, progressRepository = network)())
            assertEquals(1, sends)
            assertEquals(1, store.queued.size)
        }

    @Test
    fun `a Reset made while the sync takes the server's place ends with the device at 0 and the queue holding the Reset`() =
        runTest {
            store.put("lib-1", "book-1", at(300.0, lastUpdateMillis = 5L))
            repository.deviceProgress.value = mapOf("book-1" to at(300.0, lastUpdateMillis = 5L))
            repository.fetchProgressResult = DomainResult.Success(at(600.0, lastUpdateMillis = 6L))
            // the Reset can't reach the server, so it stays queued
            repository.saveProgressResult = DomainResult.Failure(CatalogError.CONNECTIVITY_UNAVAILABLE)
            val applying = CompletableDeferred<Unit>()
            val gate = CompletableDeferred<Unit>()
            store.beforeRemove = { pending ->
                if (pending.progress.currentTimeSeconds == 300.0) {
                    applying.complete(Unit)
                    gate.await()
                }
            }
            val sessionStore = FakeSessionStore(testSession())
            val coordinator = SessionRefreshCoordinator(sessionStore, FakeAuthRepository(LoginResult.Failure(AuthError.UNEXPECTED)))
            val sync = sync(sessionStore = sessionStore)
            val save =
                SavePlaybackProgressUseCase(
                    progressRepository = repository,
                    pendingProgressStore = store,
                    syncPendingProgress = sync,
                    progressSyncScheduler = FakeProgressSyncScheduler(),
                    calculator = PlaybackPositionCalculator(),
                    sessionOwnership = coordinator,
                    accountDataLock = lock,
                    lastBookStore = lastBook,
                    sendGate = sendGate,
                )
            val syncing = launch { sync() }
            applying.await()
            // the sync, holding the server's place, is taking the queued row off
            val reset =
                launch { save("https://example.com", "access-1", "lib-1", "book-1", 0.0, 7_200.0, updatedAtMillis = 10L, readOrder = 1) }
            advanceUntilIdle()
            gate.complete(Unit)
            syncing.join()
            reset.join()
            assertEquals(
                0.0,
                repository.deviceProgress.value
                    .getValue("book-1")
                    .currentTimeSeconds,
                0.0,
            )
            assertFalse(repository.isOnShelf("book-1"))
            val queued = store.queued.single().progress
            assertEquals(0.0, queued.currentTimeSeconds, 0.0)
            assertEquals(10L, queued.lastUpdateMillis)
        }

    @Test
    fun `a save made while the progress was being sent stays queued`() =
        runTest {
            store.put("lib-1", "book-1", at(600.0, lastUpdateMillis = 5L))
            store.beforeRemove = { store.put("lib-1", "book-1", at(615.0, lastUpdateMillis = 7L)) }
            val result = sync()()
            assertEquals(ProgressSyncResult.RETRY, result)
            assertEquals(at(615.0, lastUpdateMillis = 7L), store.queued.single().progress)
        }

    @Test
    fun `a save made while the server turned the last one down keeps its place in the queue and its record`() =
        runTest {
            val newer = at(615.0, lastUpdateMillis = 7L)
            store.put("lib-1", "book-1", at(600.0, lastUpdateMillis = 5L))
            repository.saveProgressResult = DomainResult.Failure(CatalogError.NOT_FOUND)
            store.beforeRemove = {
                store.put("lib-1", "book-1", newer)
                repository.deviceProgress.value = mapOf("book-1" to newer)
            }
            assertEquals(ProgressSyncResult.RETRY, sync()())
            assertEquals(newer, store.queued.single().progress)
            assertEquals(newer, repository.deviceProgress.value["book-1"])
        }

    @Test
    fun `a save made while the server's progress was being pulled is not overwritten`() =
        runTest {
            store.put("lib-1", "book-1", at(300.0, lastUpdateMillis = 5L))
            repository.fetchProgressResult = DomainResult.Success(at(600.0, lastUpdateMillis = 6L))
            store.beforeRemove = { store.put("lib-1", "book-1", at(900.0, lastUpdateMillis = 7L)) }
            sync()()
            assertNull(lastBook.lastBook)
            assertEquals(at(900.0, lastUpdateMillis = 7L), store.queued.single().progress)
        }

    @Test
    fun `syncs every queued book`() =
        runTest {
            store.put("lib-1", "book-1", at(600.0))
            store.put("lib-1", "book-2", at(100.0))
            repository.fetchProgressByBook = mapOf("book-2" to DomainResult.Success(at(500.0, lastUpdateMillis = 3L)))
            assertEquals(ProgressSyncResult.DONE, sync()())
            assertEquals(listOf("book-1"), repository.savedProgressBooks)
            assertEquals(at(500.0, lastUpdateMillis = 3L), repository.deviceProgress.value["book-2"])
            assertTrue(store.queued.isEmpty())
        }

    @Test
    fun `syncs only the book asked for`() =
        runTest {
            store.put("lib-1", "book-1", at(600.0))
            store.put("lib-1", "book-2", at(100.0))
            assertEquals(ProgressSyncResult.DONE, sync()("book-2"))
            assertEquals(listOf("book-2"), repository.fetchedProgressBooks)
            assertEquals(listOf("book-1"), store.queued.map { it.audiobookId })
        }

    @Test
    fun `while the server is out of reach, the queue tries once a minute, and again once it's in reach`() =
        runTest {
            store.put("lib-1", "book-1", at(600.0, lastUpdateMillis = 5L))
            repository.fetchProgressResult = DomainResult.Failure(CatalogError.NETWORK)
            reachability.unreachable = true
            assertEquals(ProgressSyncResult.RETRY, sync()())
            assertEquals(ProgressSyncResult.RETRY, sync()())
            assertEquals(ProgressSyncResult.RETRY, sync()())
            assertEquals("one try a minute", listOf("book-1"), repository.fetchedProgressBooks)
            // the server answered again, the network came back or the minute was up
            reachability.unreachable = false
            repository.fetchProgressResult = DomainResult.Success(at(300.0, lastUpdateMillis = 4L))
            assertEquals(ProgressSyncResult.DONE, sync()())
            assertEquals(listOf(at(600.0, lastUpdateMillis = 5L)), repository.savedProgress)
            assertTrue(store.queued.isEmpty())
        }

    @Test
    fun `the sign-out's flush tries even when the minute's try went`() =
        runTest {
            store.put("lib-1", "book-1", at(600.0, lastUpdateMillis = 5L))
            reachability.unreachable = true
            repository.fetchProgressResult = DomainResult.Failure(CatalogError.NETWORK)
            sync()()
            repository.fetchProgressResult = DomainResult.Success(null)
            assertEquals(ProgressSyncResult.DONE, SignOutFlush.run { sync()() })
            assertTrue(store.queued.isEmpty())
        }

    @Test
    fun `nothing queued is done without asking the server`() =
        runTest {
            assertEquals(ProgressSyncResult.DONE, sync()())
            assertTrue(repository.fetchedProgressBooks.isEmpty())
        }

    private fun sync(
        session: LoginSession? = testSession(),
        sessionStore: FakeSessionStore = FakeSessionStore(session),
        progressRepository: ProgressRepository = repository,
        auth: AuthRepository = FakeAuthRepository(LoginResult.Success(LoginData("new-access", "refresh-2", "user-1"))),
    ): SyncPendingProgressUseCase {
        val coordinator = SessionRefreshCoordinator(sessionStore, auth)
        return SyncPendingProgressUseCase(
            pendingProgressStore = store,
            progressRepository = progressRepository,
            getValidSessionUseCase = GetValidSessionUseCase(sessionStore, coordinator),
            sessionOwnership = coordinator,
            accountDataLock = lock,
            lastBookStore = lastBook,
            sendGate = sendGate,
        )
    }

    private fun testSession() =
        LoginSession(
            accessToken = "access-1",
            refreshToken = "refresh-1",
            userId = "user-1",
            username = "demo",
            baseUrl = "https://example.com",
        )

    private fun at(
        seconds: Double,
        lastUpdateMillis: Long = 0L,
    ) = PlaybackProgress(seconds, durationSeconds = 7_200.0, isFinished = false, lastUpdateMillis = lastUpdateMillis)

    private fun finished(lastUpdateMillis: Long = 0L) =
        PlaybackProgress(7_190.0, durationSeconds = 7_200.0, isFinished = true, lastUpdateMillis = lastUpdateMillis)
}
