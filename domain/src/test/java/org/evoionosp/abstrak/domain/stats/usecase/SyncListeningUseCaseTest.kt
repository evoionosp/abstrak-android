package org.evoionosp.abstrak.domain.stats.usecase

import java.time.ZoneOffset
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.evoionosp.abstrak.domain.audiobook.model.PlaybackProgress
import org.evoionosp.abstrak.domain.audiobook.repository.AudiobookRepository
import org.evoionosp.abstrak.domain.auth.SessionRefreshCoordinator
import org.evoionosp.abstrak.domain.auth.model.AuthError
import org.evoionosp.abstrak.domain.auth.model.LoginResult
import org.evoionosp.abstrak.domain.library.model.CatalogError
import org.evoionosp.abstrak.domain.library.model.DomainResult
import org.evoionosp.abstrak.domain.session.AccountDataLock
import org.evoionosp.abstrak.domain.session.LoginSession
import org.evoionosp.abstrak.domain.session.usecase.GetValidSessionUseCase
import org.evoionosp.abstrak.domain.stats.model.Heard
import org.evoionosp.abstrak.domain.testing.FakeAudiobookRepository
import org.evoionosp.abstrak.domain.testing.FakeAuthRepository
import org.evoionosp.abstrak.domain.testing.FakeListeningSessionStore
import org.evoionosp.abstrak.domain.testing.FakeListeningStatsRepository
import org.evoionosp.abstrak.domain.testing.FakeListeningSyncScheduler
import org.evoionosp.abstrak.domain.testing.FakePendingProgressStore
import org.evoionosp.abstrak.domain.testing.FakeSessionStore
import org.evoionosp.abstrak.domain.testing.testListeningSession
import org.junit.Assert.assertEquals
import org.junit.Test

class SyncListeningUseCaseTest {
    private val signedIn = LoginSession("access-1", "refresh-1", "user-1", "demo", "https://example.com")
    private val sessions = FakeSessionStore(signedIn)
    private val store = FakeListeningSessionStore()
    private val scheduler = FakeListeningSyncScheduler()
    private val repository = FakeListeningStatsRepository().also { it.sessions = store }
    private val audiobooks = FakeAudiobookRepository().also { it.fetchProgressResult = DomainResult.Success(null) }
    private val pendingProgress = FakePendingProgressStore()
    private val record = RecordListeningUseCase(store, scheduler, sessions, AccountDataLock()) { ZoneOffset.UTC }
    private val sync = syncListening(audiobooks)

    @Test
    fun `sends the sessions that have ended, a book at a time, and leaves the one going on`() =
        runTest {
            store.put(session("old", "book-1", startedAt = 1L))
            store.put(session("other", "book-2", startedAt = 2L))
            record(heard("book-1"))
            assertEquals(ListeningSyncResult.DONE, sync())
            assertEquals(listOf(listOf("old"), listOf("other")), repository.sent.map { batch -> batch.map { it.id } })
            assertEquals(NOW, store.getAll().single().updatedAtMillis)
        }

    @Test
    fun `a session is dated before the server's place of its book, so it never moves the book or un-finishes it`() =
        runTest {
            audiobooks.fetchProgressResult = DomainResult.Success(PlaybackProgress(5_400.0, 5_400.0, true, lastUpdateMillis = 500L))
            store.put(session("newer", "book-1", startedAt = 400L, updatedAt = 900L))
            store.put(session("older", "book-1", startedAt = 100L, updatedAt = 200L))
            sync()
            assertEquals(listOf("older" to 200L, "newer" to 499L), repository.sent.single().map { it.id to it.updatedAtMillis })
            assertEquals(listOf(60.0, 60.0), repository.sent.single().map { it.currentSeconds })
        }

    @Test
    fun `a book whose place was removed on the server isn't put back in progress by its listening`() =
        runTest {
            store.put(session("s-1", "book-1", startedAt = 1L))
            sync()
            assertEquals(listOf(0.0), repository.sent.single().map { it.currentSeconds })
        }

    @Test
    fun `a book whose place is still queued here waits for it, and the others go`() =
        runTest {
            store.put(session("waiting", "book-1", startedAt = 1L))
            store.put(session("ready", "book-2", startedAt = 2L))
            pendingProgress.put("lib-1", "book-1", PlaybackProgress(60.0, 300.0, isFinished = false))
            assertEquals(ListeningSyncResult.RETRY, sync())
            assertEquals(listOf("waiting"), store.getAll().map { it.id })
        }

    @Test
    fun `what can't be sent stays, for another try`() =
        runTest {
            store.put(session("kept", "book-1", startedAt = 1L))
            repository.sendResult = DomainResult.Failure(CatalogError.NETWORK)
            assertEquals(ListeningSyncResult.RETRY, sync())
            audiobooks.fetchProgressResult = DomainResult.Failure(CatalogError.CONNECTIVITY_UNAVAILABLE)
            assertEquals(ListeningSyncResult.RETRY, sync())
            assertEquals(1, repository.sent.size)
            assertEquals(listOf("kept"), store.getAll().map { it.id })
        }

    @Test
    fun `turned down for the sign-in, it's signed out only once the session is gone`() =
        runTest {
            store.put(session("kept", "book-1", startedAt = 1L))
            repository.sendResult = DomainResult.Failure(CatalogError.AUTH)
            assertEquals(ListeningSyncResult.RETRY, sync())
            sessions.clearSession()
            assertEquals(ListeningSyncResult.SIGNED_OUT, sync())
        }

    @Test
    fun `with nothing to send, neither the session nor the server is asked`() =
        runTest {
            sessions.clearSession()
            assertEquals(ListeningSyncResult.DONE, sync())
            assertEquals(emptyList<String>(), audiobooks.fetchedProgressBooks)
        }

    @Test
    fun `signing out sends the session going on too, for a few seconds at most`() =
        runTest {
            record(heard("book-1"))
            SendPendingListeningBeforeSignOut(sync).flush()
            assertEquals(1, repository.sent.single().size)
            record(heard("book-1"))
            val hung =
                object : AudiobookRepository by audiobooks {
                    override suspend fun fetchProgress(
                        baseUrl: String,
                        accessToken: String,
                        audiobookId: String,
                    ): DomainResult<PlaybackProgress?> = CompletableDeferred<DomainResult<PlaybackProgress?>>().await()
                }
            SendPendingListeningBeforeSignOut(syncListening(hung)).flush()
            assertEquals(5_000L, currentTime)
        }

    @Test
    fun `a run is scheduled only for listening that waits, at once when asked`() =
        runTest {
            val schedule = SchedulePendingListeningSyncUseCase(store, scheduler)
            schedule()
            schedule(immediately = true)
            assertEquals(0 to 0, scheduler.scheduled to scheduler.scheduledNow)
            store.put(session("waiting", "book-1", startedAt = 1L))
            schedule()
            schedule(immediately = true)
            assertEquals(1 to 1, scheduler.scheduled to scheduler.scheduledNow)
        }

    private fun syncListening(audiobookRepository: AudiobookRepository): SyncListeningUseCase {
        val auth = FakeAuthRepository(LoginResult.Failure(AuthError.UNEXPECTED))
        return SyncListeningUseCase(
            recordListening = record,
            repository = repository,
            audiobookRepository = audiobookRepository,
            pendingProgressStore = pendingProgress,
            getValidSession = GetValidSessionUseCase(sessions, SessionRefreshCoordinator(sessions, auth)),
            clock = { NOW },
        )
    }

    private fun heard(audiobookId: String) = Heard(signedIn.accountKey, "lib-1", audiobookId, 20_000L, 0.0, 20.0, NOW, Heard.Then.PLAYING)

    private fun session(
        id: String,
        audiobookId: String,
        startedAt: Long,
        updatedAt: Long = startedAt,
    ) = testListeningSession(id, audiobookId, startedAtMillis = startedAt, updatedAtMillis = updatedAt)

    private companion object {
        const val NOW = 1_800_000_000_000L
    }
}
