package org.evoionosp.abstrak.domain.audiobook.usecase
import app.cash.turbine.test
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.evoionosp.abstrak.domain.audiobook.model.PlaybackProgress
import org.evoionosp.abstrak.domain.audiobook.playback.PlaybackPositionCalculator
import org.evoionosp.abstrak.domain.audiobook.repository.AudiobookRepository
import org.evoionosp.abstrak.domain.audiobook.sync.PulledProgress
import org.evoionosp.abstrak.domain.audiobook.sync.PulledProgressEvents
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
import org.evoionosp.abstrak.domain.testing.FakePendingProgressStore
import org.evoionosp.abstrak.domain.testing.FakeProgressSyncScheduler
import org.evoionosp.abstrak.domain.testing.FakeSessionStore
import org.evoionosp.abstrak.domain.testing.RecordedListeningProgress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncPendingProgressUseCaseTest {
    private val store = FakePendingProgressStore()
    private val repository = FakeAudiobookRepository()
    private val events = PulledProgressEvents()
    private val lock = AccountDataLock()

    @Test
    fun `sends queued progress updated more recently than the server's, dated when it was saved`() =
        runTest {
            store.put("lib-1", "book-1", at(600.0, lastUpdateMillis = 5L))
            repository.fetchProgressResult = DomainResult.Success(at(300.0, lastUpdateMillis = 4L))
            val result = sync()()
            assertEquals(ProgressSyncResult.DONE, result)
            assertEquals(listOf(at(600.0, lastUpdateMillis = 5L)), repository.savedProgress)
            assertTrue(store.queued.isEmpty())
            assertTrue(repository.recordedProgress.isEmpty())
        }

    @Test
    fun `never sends an older device position when the server's is more recent`() =
        runTest {
            store.put("lib-1", "book-1", at(600.0, lastUpdateMillis = 5L))
            repository.fetchProgressResult = DomainResult.Success(at(200.0, lastUpdateMillis = 6L))
            events.pulled.test {
                val result = sync()()
                assertEquals(ProgressSyncResult.DONE, result)
                assertTrue(repository.savedProgress.isEmpty())
                assertTrue(store.queued.isEmpty())
                assertEquals(
                    listOf(RecordedListeningProgress("lib-1", "book-1", 200.0, isFinished = false)),
                    repository.recordedProgress,
                )
                assertEquals(PulledProgress("book-1", at(200.0, lastUpdateMillis = 6L)), awaitItem())
            }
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
            events.pulled.test {
                val result = sync()()
                assertEquals(ProgressSyncResult.DONE, result)
                assertTrue(repository.savedProgress.isEmpty())
                assertTrue(store.queued.isEmpty())
                assertEquals(
                    listOf(RecordedListeningProgress("lib-1", "book-1", 600.0, isFinished = false)),
                    repository.recordedProgress,
                )
                assertEquals(PulledProgress("book-1", at(600.0, lastUpdateMillis = 6L)), awaitItem())
            }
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
            assertTrue(repository.recordedProgress.single().isFinished)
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
            assertEquals(ProgressSyncResult.DONE, sync(audiobookRepository = server.over(repository))())
            // the first send un-finishes it (the server drops its position), the second puts it at 2:00
            assertEquals(listOf(120.0, 120.0), repository.savedProgress.map { it.currentTimeSeconds })
            assertEquals(listOf(0.0, 120.0), server.history)
            assertFalse(server.isFinished)
            assertEquals(5L, server.lastUpdateMillis)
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
                object : AudiobookRepository by repository {
                    override suspend fun fetchProgress(
                        baseUrl: String,
                        accessToken: String,
                        audiobookId: String,
                    ): DomainResult<PlaybackProgress?> {
                        sessionStore.clearSession()
                        return DomainResult.Failure(CatalogError.AUTH)
                    }
                }
            assertEquals(ProgressSyncResult.SIGNED_OUT, sync(sessionStore = sessionStore, audiobookRepository = endsTheSession)())
            assertEquals(1, store.queued.size)
        }

    @Test
    fun `drops progress of a book gone from the server, off the shelf too`() =
        runTest {
            store.put("lib-1", "book-1", at(600.0))
            repository.shelf["book-1"] = 600.0
            repository.saveProgressResult = DomainResult.Failure(CatalogError.NOT_FOUND)
            assertEquals(ProgressSyncResult.DONE, sync()())
            assertTrue(store.queued.isEmpty())
            assertTrue(repository.shelf.isEmpty())
        }

    @Test
    fun `a book turned down for good doesn't hold up the books behind it`() =
        runTest {
            // a 403 now reads as NOT_FOUND: no retry would ever get it through
            store.put("lib-1", "book-1", at(600.0, lastUpdateMillis = 5L))
            store.put("lib-1", "book-2", at(100.0, lastUpdateMillis = 6L))
            repository.saveProgressByBook = mapOf("book-1" to DomainResult.Failure(CatalogError.NOT_FOUND))
            assertEquals(ProgressSyncResult.DONE, sync()())
            assertEquals(listOf("book-1", "book-2"), repository.savedProgressBooks)
            assertTrue(store.queued.isEmpty())
            assertEquals(listOf("book-1"), repository.droppedFromShelf)
        }

    @Test
    fun `reads the queue once the session that sends it is in hand`() =
        runTest {
            store.put("lib-1", "book-a", at(600.0, lastUpdateMillis = 5L))
            val expired = testSession().copy(accessTokenExpiresAtEpochSeconds = 1L)
            // while the session is refreshed, the queue changes (another account's sign-in emptied
            // it and queued its own): the list sent is the one there once the session is ready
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
                    audiobookRepository = repository,
                    getValidSessionUseCase = GetValidSessionUseCase(sessionStore, coordinator),
                    pulledProgressEvents = events,
                    sessionOwnership = replacedMidway,
                    accountDataLock = lock,
                )
            assertEquals(ProgressSyncResult.RETRY, sync())
            assertTrue(repository.fetchedProgressBooks.isEmpty())
            assertTrue(repository.savedProgress.isEmpty())
        }

    @Test
    fun `a Reset made while the sync takes the server's place ends with the shelf at 0 and the queue holding the Reset`() =
        runTest {
            store.put("lib-1", "book-1", at(300.0, lastUpdateMillis = 5L))
            repository.shelf["book-1"] = 300.0
            repository.fetchProgressResult = DomainResult.Success(at(600.0, lastUpdateMillis = 6L))
            // the Reset can't reach the server, so it stays queued
            repository.saveProgressResult = DomainResult.Failure(CatalogError.CONNECTIVITY_UNAVAILABLE)
            val applying = CompletableDeferred<Unit>()
            val gate = CompletableDeferred<Unit>()
            repository.beforeRecord = { recording ->
                if (recording.positionSeconds == 600.0) {
                    applying.complete(Unit)
                    gate.await()
                }
            }
            val sessionStore = FakeSessionStore(testSession())
            val coordinator = SessionRefreshCoordinator(sessionStore, FakeAuthRepository(LoginResult.Failure(AuthError.UNEXPECTED)))
            val sync = sync(sessionStore = sessionStore)
            val save =
                SavePlaybackProgressUseCase(
                    audiobookRepository = repository,
                    pendingProgressStore = store,
                    syncPendingProgress = sync,
                    progressSyncScheduler = FakeProgressSyncScheduler(),
                    calculator = PlaybackPositionCalculator(),
                    sessionOwnership = coordinator,
                    accountDataLock = lock,
                )
            val syncing = launch { sync() }
            applying.await()
            // the sync has taken the queued row off and is putting the server's place on the shelf
            val reset =
                launch { save("https://example.com", "access-1", "lib-1", "book-1", 0.0, 7_200.0, updatedAtMillis = 10L, readOrder = 1) }
            advanceUntilIdle()
            gate.complete(Unit)
            syncing.join()
            reset.join()
            assertFalse("book-1" in repository.shelf)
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
    fun `a save made while the server's progress was being pulled is not overwritten`() =
        runTest {
            store.put("lib-1", "book-1", at(300.0, lastUpdateMillis = 5L))
            repository.fetchProgressResult = DomainResult.Success(at(600.0, lastUpdateMillis = 6L))
            store.beforeRemove = { store.put("lib-1", "book-1", at(900.0, lastUpdateMillis = 7L)) }
            sync()()
            assertTrue(repository.recordedProgress.isEmpty())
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
            assertEquals(listOf("book-2"), repository.recordedProgress.map { it.audiobookId })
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
    fun `nothing queued is done without asking the server`() =
        runTest {
            assertEquals(ProgressSyncResult.DONE, sync()())
            assertTrue(repository.fetchedProgressBooks.isEmpty())
        }

    private fun sync(
        session: LoginSession? = testSession(),
        sessionStore: FakeSessionStore = FakeSessionStore(session),
        audiobookRepository: AudiobookRepository = repository,
        auth: AuthRepository = FakeAuthRepository(LoginResult.Success(LoginData("new-access", "refresh-2", "user-1"))),
    ): SyncPendingProgressUseCase {
        val coordinator = SessionRefreshCoordinator(sessionStore, auth)
        return SyncPendingProgressUseCase(
            pendingProgressStore = store,
            audiobookRepository = audiobookRepository,
            getValidSessionUseCase = GetValidSessionUseCase(sessionStore, coordinator),
            pulledProgressEvents = events,
            sessionOwnership = coordinator,
            accountDataLock = lock,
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
