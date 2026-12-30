package org.evoionosp.abstrak.domain.audiobook.usecase
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.evoionosp.abstrak.domain.audiobook.model.PlaybackProgress
import org.evoionosp.abstrak.domain.server.ServerReachability
import org.evoionosp.abstrak.domain.testing.FakePendingProgressStore
import org.evoionosp.abstrak.domain.testing.FakeProgressSyncScheduler
import org.junit.Assert.assertEquals
import org.junit.Test

class ResumeProgressDeliveryUseCaseTest {
    @Test
    fun `queued progress is delivered at once each time the server is back in reach`() =
        runTest {
            val store = FakePendingProgressStore()
            val scheduler = FakeProgressSyncScheduler()
            val back = MutableSharedFlow<Unit>()
            val reachability =
                object : ServerReachability {
                    override fun isUnreachable(): Boolean = false

                    override val backInReach = back
                }
            val useCase = ResumeProgressDeliveryUseCase(reachability, SchedulePendingProgressSyncUseCase(store, scheduler))
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { useCase() }
            back.emit(Unit)
            assertEquals("nothing queued, nothing to deliver", 0, scheduler.scheduleNowCount)
            store.put("lib-1", "book-1", PlaybackProgress(60.0, durationSeconds = 300.0, isFinished = false))
            back.emit(Unit)
            assertEquals(1, scheduler.scheduleNowCount)
        }
}
