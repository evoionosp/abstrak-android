package org.evoionosp.abstrak.data.stats.sync

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.ExistingWorkPolicy
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.WorkManager
import dagger.hilt.android.EntryPointAccessors
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkObject
import io.mockk.unmockkStatic
import kotlinx.coroutines.test.runTest
import org.evoionosp.abstrak.domain.stats.usecase.ListeningSyncResult
import org.evoionosp.abstrak.domain.stats.usecase.RecordListeningUseCase
import org.evoionosp.abstrak.domain.stats.usecase.SyncListeningUseCase
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WorkManagerListeningSyncSchedulerTest {
    private data class Enqueued(
        val name: String,
        val policy: ExistingWorkPolicy,
        val delayMillis: Long,
    )

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val workManager = mockk<WorkManager>()
    private val enqueued = mutableListOf<Enqueued>()

    @Before
    fun setUp() {
        mockkObject(WorkManager.Companion)
        mockkStatic(EntryPointAccessors::class)
        every { WorkManager.getInstance(context) } returns workManager
        every { workManager.enqueueUniqueWork(any(), any(), any<OneTimeWorkRequest>()) } answers {
            val work = thirdArg<OneTimeWorkRequest>().workSpec
            assertEquals(NetworkType.CONNECTED, work.constraints.requiredNetworkType)
            enqueued += Enqueued(firstArg(), secondArg(), work.initialDelay)
            mockk(relaxed = true)
        }
    }

    @After
    fun tearDown() {
        unmockkObject(WorkManager.Companion)
        unmockkStatic(EntryPointAccessors::class)
    }

    @Test
    fun `a pause's run waits out the pause, apart from the runs with something to send`() {
        val scheduler = WorkManagerListeningSyncScheduler(context)
        scheduler.schedule()
        scheduler.scheduleNow()
        scheduler.scheduleAfterPause()
        assertEquals(
            listOf(
                Enqueued("listening-sync", ExistingWorkPolicy.APPEND_OR_REPLACE, 0L),
                Enqueued("listening-sync", ExistingWorkPolicy.REPLACE, 0L),
                Enqueued("listening-sync-after-pause", ExistingWorkPolicy.REPLACE, RecordListeningUseCase.PAUSE_MILLIS),
            ),
            enqueued,
        )
    }

    @Test
    fun `the worker tries again only while there's something it could still send`() =
        runTest {
            val sync = mockk<SyncListeningUseCase>()
            every { EntryPointAccessors.fromApplication(any(), ListeningSyncWorkerEntryPoint::class.java) } returns
                mockk { every { syncListening() } returns sync }
            val outcomes =
                ListeningSyncResult.entries.associateWith { result ->
                    coEvery { sync.invoke(any()) } returns result
                    ListeningSyncWorker(context, mockk(relaxed = true)).doWork()
                }
            assertEquals(
                mapOf(
                    ListeningSyncResult.DONE to ListenableWorker.Result.success(),
                    ListeningSyncResult.RETRY to ListenableWorker.Result.retry(),
                    ListeningSyncResult.SIGNED_OUT to ListenableWorker.Result.success(),
                ),
                outcomes,
            )
        }
}
