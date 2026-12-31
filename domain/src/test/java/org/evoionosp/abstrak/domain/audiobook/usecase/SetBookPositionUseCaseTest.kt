package org.evoionosp.abstrak.domain.audiobook.usecase

import kotlinx.coroutines.test.runTest
import org.evoionosp.abstrak.domain.audiobook.model.LastBook
import org.evoionosp.abstrak.domain.audiobook.model.PlaybackProgress
import org.evoionosp.abstrak.domain.audiobook.playback.PlaybackPositionCalculator
import org.evoionosp.abstrak.domain.audiobook.playback.ProgressReadOrder
import org.evoionosp.abstrak.domain.audiobook.sync.ProgressSendGate
import org.evoionosp.abstrak.domain.auth.SessionRefreshCoordinator
import org.evoionosp.abstrak.domain.auth.model.AuthError
import org.evoionosp.abstrak.domain.auth.model.LoginData
import org.evoionosp.abstrak.domain.auth.model.LoginResult
import org.evoionosp.abstrak.domain.auth.repository.AuthRepository
import org.evoionosp.abstrak.domain.library.model.CatalogError
import org.evoionosp.abstrak.domain.library.model.DomainResult
import org.evoionosp.abstrak.domain.session.AccountDataLock
import org.evoionosp.abstrak.domain.session.LoginSession
import org.evoionosp.abstrak.domain.session.usecase.GetValidSessionUseCase
import org.evoionosp.abstrak.domain.testing.FakeAudiobookRepository
import org.evoionosp.abstrak.domain.testing.FakeAuthRepository
import org.evoionosp.abstrak.domain.testing.FakeLastBookStore
import org.evoionosp.abstrak.domain.testing.FakePendingProgressStore
import org.evoionosp.abstrak.domain.testing.FakeProgressSyncScheduler
import org.evoionosp.abstrak.domain.testing.FakeServerReachability
import org.evoionosp.abstrak.domain.testing.FakeSessionStore
import org.evoionosp.abstrak.domain.testing.RecordedProgress
import org.evoionosp.abstrak.domain.testing.testAudiobook
import org.evoionosp.abstrak.domain.time.WallClock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SetBookPositionUseCaseTest {
    private val repository = FakeAudiobookRepository()
    private val store = FakePendingProgressStore()
    private val scheduler = FakeProgressSyncScheduler()
    private val lock = AccountDataLock()
    private val lastBook = FakeLastBookStore()

    @Test
    fun `marking finished saves the book at its end, finished, stamped now, and takes it off the shelf`() =
        runTest {
            assertEquals(ProgressSaveResult.SAVED, useCase()("lib-1", "book-1", positionSeconds = 300.0, totalSeconds = 300.0))
            val saved = repository.savedProgress.single()
            assertTrue(saved.isFinished)
            assertEquals(300.0, saved.currentTimeSeconds, 0.0)
            assertEquals(NOW, saved.lastUpdateMillis)
            assertEquals(NOW, saved.finishedAtMillis)
            assertEquals(RecordedProgress("book-1", 300.0, true), repository.recordedProgress.single())
        }

    @Test
    fun `finishing it again can keep when it was first finished`() =
        runTest {
            useCase()("lib-1", "book-1", positionSeconds = 300.0, totalSeconds = 300.0, finishedAtMillis = 42L)
            val saved = repository.savedProgress.single()
            assertEquals(NOW, saved.lastUpdateMillis)
            assertEquals(42L, saved.finishedAtMillis)
        }

    @Test
    fun `resetting saves the book at its start, not finished`() =
        runTest {
            useCase()("lib-1", "book-1", positionSeconds = 0.0, totalSeconds = 300.0)
            val saved = repository.savedProgress.single()
            assertFalse(saved.isFinished)
            assertEquals(0.0, saved.currentTimeSeconds, 0.0)
            assertEquals(null, saved.finishedAtMillis)
        }

    @Test
    fun `offline, the change waits in the queue for the server`() =
        runTest {
            repository.saveProgressResult = DomainResult.Failure(CatalogError.CONNECTIVITY_UNAVAILABLE)
            assertEquals(ProgressSaveResult.QUEUED, useCase()("lib-1", "book-1", positionSeconds = 300.0, totalSeconds = 300.0))
            assertTrue(store.get("book-1")!!.progress.isFinished)
            assertEquals(1, scheduler.scheduleCount)
        }

    @Test
    fun `a change the server turns down for good isn't kept`() =
        runTest {
            repository.saveProgressResult = DomainResult.Failure(CatalogError.NOT_FOUND)
            assertEquals(ProgressSaveResult.NOT_SAVED, useCase()("lib-1", "book-1", positionSeconds = 0.0, totalSeconds = 300.0))
            assertEquals(null, store.get("book-1"))
        }

    @Test
    fun `a saved change leaves nothing queued`() =
        runTest {
            useCase()("lib-1", "book-1", positionSeconds = 0.0, totalSeconds = 300.0)
            assertEquals(null, store.get("book-1"))
        }

    @Test
    fun `an Undo for a sign-in since replaced saves nothing, while one for the same sign-in does`() =
        runTest {
            val stale = useCase()("lib-1", "book-1", 120.0, 300.0, expectedSignInKey = "an-earlier-sign-in")
            assertEquals(ProgressSaveResult.NOT_SAVED, stale)
            assertTrue(repository.savedProgress.isEmpty())
            assertTrue(store.queued.isEmpty())
            val current = useCase()("lib-1", "book-1", 120.0, 300.0, expectedSignInKey = session().signInKey)
            assertEquals(ProgressSaveResult.SAVED, current)
        }

    @Test
    fun `a change a playback save read after it overtook says it wasn't kept`() =
        runTest {
            val order = ProgressReadOrder()
            lateinit var save: SavePlaybackProgressUseCase
            // the change waits for its token's refresh, and meanwhile the player saves where it is
            val refreshing =
                object : AuthRepository by FakeAuthRepository(LoginResult.Failure(AuthError.UNEXPECTED)) {
                    override suspend fun refreshSession(
                        baseUrl: String,
                        refreshToken: String,
                    ): LoginResult {
                        save("https://example.com", "access", "lib-1", "book-1", 150.0, 300.0, NOW + 1, order.next())
                        return LoginResult.Success(LoginData("new-access", "refresh-2", "user-1"))
                    }
                }
            val change =
                useCase(stored = session().copy(accessTokenExpiresAtEpochSeconds = 1L), auth = refreshing, readOrder = order) {
                    save = it
                }
            assertEquals(ProgressSaveResult.NOT_SAVED, change("lib-1", "book-1", positionSeconds = 300.0, totalSeconds = 300.0))
            assertEquals(listOf(150.0), repository.savedProgress.map { it.currentTimeSeconds })
        }

    @Test
    fun `the last book marked finished doesn't come back after a restart, and one reset comes back at its start`() =
        runTest {
            repository.setAudiobooks("lib-1", listOf(testAudiobook()))
            val restore = RestoreLastBookUseCase(lastBook, FakeSessionStore(session()), repository, repository)
            lastBook.lastBook = LastBook(session().accountKey, "lib-1", "book-1", PlaybackProgress(150.0, 300.0, false, 1L))
            useCase()("lib-1", "book-1", positionSeconds = 300.0, totalSeconds = 300.0)
            assertNull(restore())
            useCase()("lib-1", "book-1", positionSeconds = 0.0, totalSeconds = 300.0)
            assertEquals(0.0, restore()!!.positionSeconds, 0.0)
        }

    @Test
    fun `signed out, nothing is saved`() =
        runTest {
            assertEquals(
                ProgressSaveResult.NOT_SAVED,
                useCase(signedIn = false)("lib-1", "book-1", positionSeconds = 0.0, totalSeconds = 300.0),
            )
            assertTrue(repository.savedProgress.isEmpty())
        }

    private val gate = ProgressSendGate(FakeServerReachability())

    private fun useCase(
        signedIn: Boolean = true,
        stored: LoginSession? = if (signedIn) session() else null,
        auth: AuthRepository = FakeAuthRepository(LoginResult.Success(LoginData("new-access", "refresh-2", "user-1"))),
        readOrder: ProgressReadOrder = ProgressReadOrder(),
        onSave: (SavePlaybackProgressUseCase) -> Unit = {},
    ): SetBookPositionUseCase {
        val sessionStore = FakeSessionStore(stored)
        val coordinator = SessionRefreshCoordinator(sessionStore, auth)
        val getValidSession = GetValidSessionUseCase(sessionStore, coordinator)
        val save =
            SavePlaybackProgressUseCase(
                progressRepository = repository,
                pendingProgressStore = store,
                syncPendingProgress =
                    SyncPendingProgressUseCase(
                        pendingProgressStore = store,
                        progressRepository = repository,
                        getValidSessionUseCase = getValidSession,
                        sessionOwnership = coordinator,
                        accountDataLock = lock,
                        lastBookStore = lastBook,
                        sendGate = gate,
                    ),
                progressSyncScheduler = scheduler,
                calculator = PlaybackPositionCalculator(),
                sessionOwnership = coordinator,
                accountDataLock = lock,
                lastBookStore = lastBook,
                sendGate = gate,
            )
        onSave(save)
        return SetBookPositionUseCase(
            savePlaybackProgress = save,
            getValidSessionUseCase = getValidSession,
            readOrder = readOrder,
            clock = WallClock { NOW },
        )
    }

    private fun session() =
        LoginSession(
            accessToken = "access",
            refreshToken = "refresh",
            userId = "user-1",
            username = "demo",
            baseUrl = "https://example.com",
            accessTokenExpiresAtEpochSeconds = Long.MAX_VALUE / 1_000,
        )

    private companion object {
        const val NOW = 1_700_000_000_000L
    }
}
