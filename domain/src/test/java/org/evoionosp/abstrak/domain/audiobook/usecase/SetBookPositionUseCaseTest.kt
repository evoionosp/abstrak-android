package org.evoionosp.abstrak.domain.audiobook.usecase

import kotlinx.coroutines.test.runTest
import org.evoionosp.abstrak.domain.audiobook.playback.PlaybackPositionCalculator
import org.evoionosp.abstrak.domain.audiobook.sync.PulledProgressEvents
import org.evoionosp.abstrak.domain.auth.SessionRefreshCoordinator
import org.evoionosp.abstrak.domain.auth.model.LoginData
import org.evoionosp.abstrak.domain.auth.model.LoginResult
import org.evoionosp.abstrak.domain.library.model.CatalogError
import org.evoionosp.abstrak.domain.library.model.DomainResult
import org.evoionosp.abstrak.domain.session.AccountDataLock
import org.evoionosp.abstrak.domain.session.LoginSession
import org.evoionosp.abstrak.domain.session.usecase.GetValidSessionUseCase
import org.evoionosp.abstrak.domain.testing.FakeAudiobookRepository
import org.evoionosp.abstrak.domain.testing.FakeAuthRepository
import org.evoionosp.abstrak.domain.testing.FakePendingProgressStore
import org.evoionosp.abstrak.domain.testing.FakeProgressSyncScheduler
import org.evoionosp.abstrak.domain.testing.FakeSessionStore
import org.evoionosp.abstrak.domain.testing.RecordedListeningProgress
import org.evoionosp.abstrak.domain.time.WallClock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SetBookPositionUseCaseTest {
    private val repository = FakeAudiobookRepository()
    private val store = FakePendingProgressStore()
    private val scheduler = FakeProgressSyncScheduler()
    private val lock = AccountDataLock()

    @Test
    fun `marking finished saves the book at its end, finished, stamped now, and takes it off the shelf`() =
        runTest {
            assertEquals(SetBookPositionResult.SAVED, useCase()("lib-1", "book-1", positionSeconds = 300.0, totalSeconds = 300.0))
            val saved = repository.savedProgress.single()
            assertTrue(saved.isFinished)
            assertEquals(300.0, saved.currentTimeSeconds, 0.0)
            assertEquals(NOW, saved.lastUpdateMillis)
            assertEquals(NOW, saved.finishedAtMillis)
            assertEquals(RecordedListeningProgress("lib-1", "book-1", 300.0, true), repository.recordedProgress.single())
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
            assertEquals(SetBookPositionResult.QUEUED, useCase()("lib-1", "book-1", positionSeconds = 300.0, totalSeconds = 300.0))
            assertTrue(store.get("book-1")!!.progress.isFinished)
            assertEquals(1, scheduler.scheduleCount)
        }

    @Test
    fun `a change the server turns down for good isn't kept`() =
        runTest {
            repository.saveProgressResult = DomainResult.Failure(CatalogError.NOT_FOUND)
            assertEquals(SetBookPositionResult.NOT_SAVED, useCase()("lib-1", "book-1", positionSeconds = 0.0, totalSeconds = 300.0))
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
            assertEquals(SetBookPositionResult.NOT_SAVED, stale)
            assertTrue(repository.savedProgress.isEmpty())
            assertTrue(store.queued.isEmpty())
            val current = useCase()("lib-1", "book-1", 120.0, 300.0, expectedSignInKey = session().signInKey)
            assertEquals(SetBookPositionResult.SAVED, current)
        }

    @Test
    fun `signed out, nothing is saved`() =
        runTest {
            assertEquals(
                SetBookPositionResult.NOT_SAVED,
                useCase(signedIn = false)("lib-1", "book-1", positionSeconds = 0.0, totalSeconds = 300.0),
            )
            assertTrue(repository.savedProgress.isEmpty())
        }

    private fun useCase(signedIn: Boolean = true): SetBookPositionUseCase {
        val sessionStore = FakeSessionStore(if (signedIn) session() else null)
        val auth = FakeAuthRepository(LoginResult.Success(LoginData("new-access", "refresh-2", "user-1")))
        val coordinator = SessionRefreshCoordinator(sessionStore, auth)
        val getValidSession = GetValidSessionUseCase(sessionStore, coordinator)
        return SetBookPositionUseCase(
            savePlaybackProgress =
                SavePlaybackProgressUseCase(
                    audiobookRepository = repository,
                    pendingProgressStore = store,
                    syncPendingProgress =
                        SyncPendingProgressUseCase(
                            pendingProgressStore = store,
                            audiobookRepository = repository,
                            getValidSessionUseCase = getValidSession,
                            pulledProgressEvents = PulledProgressEvents(),
                            sessionOwnership = coordinator,
                            accountDataLock = lock,
                        ),
                    progressSyncScheduler = scheduler,
                    calculator = PlaybackPositionCalculator(),
                    sessionOwnership = coordinator,
                    accountDataLock = lock,
                ),
            getValidSessionUseCase = getValidSession,
            pendingProgressStore = store,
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
