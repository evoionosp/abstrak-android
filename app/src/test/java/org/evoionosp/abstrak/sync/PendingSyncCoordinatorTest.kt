package org.evoionosp.abstrak.sync

import java.time.LocalDate
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.evoionosp.abstrak.di.CoroutineModule
import org.evoionosp.abstrak.domain.audiobook.model.PendingProgress
import org.evoionosp.abstrak.domain.audiobook.model.PlaybackProgress
import org.evoionosp.abstrak.domain.audiobook.repository.PendingProgressStore
import org.evoionosp.abstrak.domain.audiobook.usecase.ResumeProgressDeliveryUseCase
import org.evoionosp.abstrak.domain.audiobook.usecase.SchedulePendingProgressSyncUseCase
import org.evoionosp.abstrak.domain.bookmark.usecase.SchedulePendingBookmarkSyncUseCase
import org.evoionosp.abstrak.domain.connectivity.usecase.FollowOfflineModeUseCase
import org.evoionosp.abstrak.domain.server.ServerReachability
import org.evoionosp.abstrak.domain.session.LoginSession
import org.evoionosp.abstrak.domain.session.usecase.ObserveSessionUseCase
import org.evoionosp.abstrak.domain.settings.AppSettings
import org.evoionosp.abstrak.domain.stats.model.ListeningSession
import org.evoionosp.abstrak.domain.stats.usecase.SchedulePendingListeningSyncUseCase
import org.evoionosp.abstrak.domain.testing.FakeAppSettingsStore
import org.evoionosp.abstrak.domain.testing.FakeBookmarkRepository
import org.evoionosp.abstrak.domain.testing.FakeBookmarkSyncScheduler
import org.evoionosp.abstrak.domain.testing.FakeDownloadRepository
import org.evoionosp.abstrak.domain.testing.FakeListeningSessionStore
import org.evoionosp.abstrak.domain.testing.FakeListeningSyncScheduler
import org.evoionosp.abstrak.domain.testing.FakePendingProgressStore
import org.evoionosp.abstrak.domain.testing.FakeProgressSyncScheduler
import org.evoionosp.abstrak.domain.testing.FakeSessionStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PendingSyncCoordinatorTest {
    private val scope = CoroutineModule.provideApplicationScope(UnconfinedTestDispatcher())
    private val settings = FakeAppSettingsStore(AppSettings(useOfflineMode = true))
    private val downloads = FakeDownloadRepository()
    private val progressStore = FakePendingProgressStore()
    private val progressScheduler = FakeProgressSyncScheduler()
    private val bookmarkScheduler = FakeBookmarkSyncScheduler()
    private val listeningStore = FakeListeningSessionStore()
    private val listeningScheduler = FakeListeningSyncScheduler()
    private val backInReach = MutableSharedFlow<Unit>()

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun `what waits for the server is scheduled as the app starts`() =
        runTest {
            queueOneOfEach()
            start()
            assertEquals(1, progressScheduler.scheduleCount)
            assertEquals(1, bookmarkScheduler.scheduled)
            assertEquals(1, listeningScheduler.scheduled)
        }

    @Test
    fun `a queue that can't be read holds none of the others back`() =
        runTest {
            queueOneOfEach()
            start(
                object : PendingProgressStore by progressStore {
                    override suspend fun getAll(): List<PendingProgress> = throw IllegalStateException("no such table")
                },
            )
            assertEquals(0, progressScheduler.scheduleCount)
            assertEquals(1, bookmarkScheduler.scheduled)
            assertEquals(1, listeningScheduler.scheduled)
            assertEquals(1, downloads.pauseCount)
        }

    @Test
    fun `the server coming back, and offline mode turning off, send what waits at once`() =
        runTest {
            queueOneOfEach()
            start()
            backInReach.emit(Unit)
            assertEquals(1, progressScheduler.scheduleNowCount)
            settings.setOfflineMode(false)
            assertEquals(2, progressScheduler.scheduleNowCount)
            assertEquals(1, bookmarkScheduler.scheduledNow)
            assertEquals(1, listeningScheduler.scheduledNow)
        }

    private suspend fun queueOneOfEach() {
        progressStore.put("lib-1", "book-1", PlaybackProgress(10.0, 100.0, isFinished = false))
        listeningStore.put(
            ListeningSession(
                id = "session-1",
                libraryId = "lib-1",
                audiobookId = "book-1",
                date = LocalDate.of(2026, 7, 1),
                startedAtMillis = 0L,
                updatedAtMillis = 60_000L,
                startSeconds = 0.0,
                currentSeconds = 60.0,
                listenedMillis = 60_000L,
            ),
        )
    }

    private fun start(progressStore: PendingProgressStore = this.progressStore) {
        val scheduleProgress = SchedulePendingProgressSyncUseCase(progressStore, progressScheduler)
        val scheduleBookmarks =
            SchedulePendingBookmarkSyncUseCase(FakeBookmarkRepository().apply { pendingChanges = true }, bookmarkScheduler)
        val scheduleListening = SchedulePendingListeningSyncUseCase(listeningStore, listeningScheduler)
        val reachability =
            object : ServerReachability {
                override fun isUnreachable(): Boolean = false

                override val backInReach: Flow<Unit> = this@PendingSyncCoordinatorTest.backInReach
            }
        PendingSyncCoordinator(
            schedulePendingProgressSync = scheduleProgress,
            schedulePendingBookmarkSync = scheduleBookmarks,
            schedulePendingListeningSync = scheduleListening,
            resumeProgressDelivery = ResumeProgressDeliveryUseCase(reachability, scheduleProgress),
            followOfflineMode =
                FollowOfflineModeUseCase(
                    settings,
                    ObserveSessionUseCase(FakeSessionStore(LoginSession("token", null, "user-1", "demo", "https://example.com"))),
                    downloads,
                    scheduleProgress,
                    scheduleBookmarks,
                    scheduleListening,
                ),
            scope = scope,
        ).start()
    }
}
