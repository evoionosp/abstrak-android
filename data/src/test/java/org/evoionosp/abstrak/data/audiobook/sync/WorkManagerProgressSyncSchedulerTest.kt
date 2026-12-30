package org.evoionosp.abstrak.data.audiobook.sync

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.BackoffPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.hilt.android.EntryPointAccessors
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkObject
import io.mockk.unmockkStatic
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.evoionosp.abstrak.domain.audiobook.model.PendingProgress
import org.evoionosp.abstrak.domain.audiobook.repository.PendingProgressStore
import org.evoionosp.abstrak.domain.audiobook.usecase.ProgressSyncResult
import org.evoionosp.abstrak.domain.audiobook.usecase.SyncPendingProgressUseCase
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WorkManagerProgressSyncSchedulerTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val testDispatcher = StandardTestDispatcher()
    private val workManager = mockk<WorkManager>()
    private val scheduled = mutableListOf<Pair<ExistingWorkPolicy, OneTimeWorkRequest>>()
    private val queue = mockk<PendingProgressStore>()
    private val sync = mockk<SyncPendingProgressUseCase>()
    private var rows = emptyList<PendingProgress>()
    private lateinit var scheduler: WorkManagerProgressSyncScheduler

    @Before
    fun setUp() {
        ProgressSyncHandoff.start()
        mockkObject(WorkManager.Companion)
        mockkStatic(EntryPointAccessors::class)
        every { WorkManager.getInstance(context) } returns workManager
        every { workManager.enqueueUniqueWork("progress-sync", any(), any<OneTimeWorkRequest>()) } answers {
            scheduled += secondArg<ExistingWorkPolicy>() to thirdArg<OneTimeWorkRequest>()
            mockk(relaxed = true)
        }
        coEvery { queue.getAll() } answers { rows }
        coEvery { sync.invoke(null) } coAnswers {
            rows = emptyList()
            ProgressSyncResult.DONE
        }
        val entryPoint =
            mockk<ProgressSyncWorkerEntryPoint>(relaxed = true) {
                every { pendingProgressStore() } returns queue
                every { syncPendingProgress() } returns sync
                every { pendingProgressDao() } returns mockk { every { count() } answers { rows.size } }
                every { ioDispatcher() } returns testDispatcher
            }
        every { EntryPointAccessors.fromApplication(any(), ProgressSyncWorkerEntryPoint::class.java) } returns entryPoint
        scheduler = WorkManagerProgressSyncScheduler(context)
    }

    @After
    fun tearDown() {
        unmockkObject(WorkManager.Companion)
        unmockkStatic(EntryPointAccessors::class)
    }

    private fun worker() = ProgressSyncWorker(context, mockk<WorkerParameters>(relaxed = true))

    @Test
    fun `repeated saves keep one sync instead of appending a chain`() {
        repeat(240) { scheduler.schedule() }
        assertEquals(240, scheduled.size)
        assertEquals(setOf(ExistingWorkPolicy.KEEP), scheduled.map { it.first }.toSet())
        scheduled.forEach { (_, request) ->
            assertEquals(NetworkType.CONNECTED, request.workSpec.constraints.requiredNetworkType)
            assertEquals(BackoffPolicy.EXPONENTIAL, request.workSpec.backoffPolicy)
            assertEquals(15_000L, request.workSpec.backoffDelayDuration)
        }
    }

    @Test
    fun `a save after the final empty check replaces the still running work and gets another run`() =
        runTest(testDispatcher) {
            scheduler.schedule()
            assertEquals(ListenableWorker.Result.success(), worker().doWork())
            // WorkManager has not yet recorded the worker's success.
            rows = listOf(mockk())
            scheduler.schedule()
            assertEquals(listOf(ExistingWorkPolicy.KEEP, ExistingWorkPolicy.REPLACE), scheduled.map { it.first })
            assertEquals(ListenableWorker.Result.success(), worker().doWork())
            assertEquals(emptyList<PendingProgress>(), rows)
            coVerify(exactly = 2) { sync.invoke(null) }
        }

    @Test
    fun `two deferred enqueues cannot replace the successor after it starts sending`() =
        runTest(testDispatcher) {
            assertEquals(ListenableWorker.Result.success(), worker().doWork())
            rows = listOf(mockk())
            scheduler.schedule()
            scheduler.schedule()
            assertEquals(ExistingWorkPolicy.REPLACE, scheduled.first().first)
            val sending = CompletableDeferred<Unit>()
            val reply = CompletableDeferred<Unit>()
            coEvery { sync.invoke(null) } coAnswers {
                sending.complete(Unit)
                reply.await()
                rows = emptyList()
                ProgressSyncResult.DONE
            }
            // Apply the first enqueue, then the second while its successor sends.
            val successor = async { worker().doWork() }
            sending.await()
            if (scheduled[1].first == ExistingWorkPolicy.REPLACE) successor.cancel()
            assertEquals(false, successor.isCancelled)
            assertEquals(ExistingWorkPolicy.KEEP, scheduled[1].first)
            reply.complete(Unit)
            assertEquals(ListenableWorker.Result.success(), successor.await())
        }

    @Test
    fun `a save scheduled while progress is being sent never replaces that run`() =
        runTest(testDispatcher) {
            val sending = CompletableDeferred<Unit>()
            val reply = CompletableDeferred<Unit>()
            coEvery { sync.invoke(null) } coAnswers {
                sending.complete(Unit)
                reply.await()
                rows = emptyList()
                ProgressSyncResult.DONE
            }
            val running = async { worker().doWork() }
            sending.await()
            rows = listOf(mockk())
            scheduler.schedule()
            assertEquals(ExistingWorkPolicy.KEEP, scheduled.single().first)
            reply.complete(Unit)
            assertEquals(ListenableWorker.Result.success(), running.await())
        }

    @Test
    fun `a replaced older run cannot mark a newer sending run as finishing`() {
        val oldRun = ProgressSyncHandoff.start()
        ProgressSyncHandoff.start()
        assertEquals(false, ProgressSyncHandoff.finish(oldRun) { 0 }.finished)
        scheduler.schedule()
        assertEquals(ExistingWorkPolicy.KEEP, scheduled.single().first)
    }

    @Test
    fun `resuming delivery replaces a backed off chain to try now`() {
        scheduler.scheduleNow()
        assertEquals(ExistingWorkPolicy.REPLACE, scheduled.single().first)
    }
}
