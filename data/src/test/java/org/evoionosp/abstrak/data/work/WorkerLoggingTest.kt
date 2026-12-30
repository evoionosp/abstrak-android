package org.evoionosp.abstrak.data.work
import android.content.Context
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dagger.hilt.android.EntryPointAccessors
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import kotlinx.coroutines.test.runTest
import org.evoionosp.abstrak.data.audiobook.sync.ProgressSyncWorker
import org.evoionosp.abstrak.data.audiobook.sync.ProgressSyncWorkerEntryPoint
import org.evoionosp.abstrak.data.bookmark.sync.BookmarkSyncWorker
import org.evoionosp.abstrak.data.bookmark.sync.BookmarkSyncWorkerEntryPoint
import org.evoionosp.abstrak.data.download.work.DownloadWorkerEntryPoint
import org.evoionosp.abstrak.data.download.work.TrackDownloadWorker
import org.evoionosp.abstrak.data.test.CapturingTree
import org.evoionosp.abstrak.domain.audiobook.model.PendingProgress
import org.evoionosp.abstrak.domain.audiobook.repository.PendingProgressStore
import org.evoionosp.abstrak.domain.audiobook.usecase.ProgressSyncResult
import org.evoionosp.abstrak.domain.audiobook.usecase.SyncPendingProgressUseCase
import org.evoionosp.abstrak.domain.bookmark.usecase.SyncBookmarksUseCase
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import timber.log.Timber

/** What WorkManager would catch and log only to logcat reaches the diagnostics file, with the attempt. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WorkerLoggingTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val logged = CapturingTree()

    @Before
    fun setUp() {
        Timber.plant(logged)
        mockkStatic(EntryPointAccessors::class)
    }

    @After
    fun tearDown() {
        unmockkStatic(EntryPointAccessors::class)
        Timber.uproot(logged)
    }

    private fun params(attemptsBefore: Int) =
        mockk<WorkerParameters>(relaxed = true) {
            every { runAttemptCount } returns attemptsBefore
            every { inputData } returns
                workDataOf(TrackDownloadWorker.KEY_BOOK to "li_1", TrackDownloadWorker.KEY_TRACKS to intArrayOf(0, 1))
        }

    private inline fun <reified T : Any> entryPoint(entryPoint: T) {
        every { EntryPointAccessors.fromApplication(any(), T::class.java) } returns entryPoint
    }

    private fun assertLoggedUnexpected(
        worker: String,
        attempt: Int,
        error: Throwable,
    ) {
        val warning = logged.entries.single { it.priority == Log.WARN }
        assertEquals("$worker failed unexpectedly on attempt $attempt", warning.message.lines().first())
        assertSame(error, warning.throwable)
    }

    @Test
    fun `progress sync that throws fails the run and logs the attempt`() =
        runTest {
            val error = IllegalStateException("database closed")
            entryPoint(
                mockk<ProgressSyncWorkerEntryPoint> {
                    every { pendingProgressStore() } returns mockk { coEvery { getAll() } throws error }
                    every { syncPendingProgress() } returns mockk()
                },
            )
            val result = ProgressSyncWorker(context, params(attemptsBefore = 2)).doWork()
            assertEquals(ListenableWorker.Result.failure(), result)
            assertLoggedUnexpected("ProgressSyncWorker", attempt = 3, error)
        }

    @Test
    fun `progress sync leaves a breadcrumb of what it sent and what is still queued`() =
        runTest {
            val queue = mockk<PendingProgressStore>()
            val pending = mockk<PendingProgress>()
            coEvery { queue.getAll() } returnsMany listOf(listOf(pending, pending, pending), listOf(pending))
            val sync = mockk<SyncPendingProgressUseCase> { coEvery { this@mockk.invoke(null) } returns ProgressSyncResult.RETRY }
            entryPoint(
                mockk<ProgressSyncWorkerEntryPoint> {
                    every { pendingProgressStore() } returns queue
                    every { syncPendingProgress() } returns sync
                },
            )
            assertEquals(ListenableWorker.Result.retry(), ProgressSyncWorker(context, params(attemptsBefore = 0)).doWork())
            val breadcrumb = logged.entries.single()
            assertEquals(Log.INFO, breadcrumb.priority)
            assertEquals("Progress sync RETRY on attempt 1: 2 sent or settled, 1 still queued", breadcrumb.message)
        }

    @Test
    fun `bookmark sync that throws fails the run and logs the attempt`() =
        runTest {
            val error = IllegalStateException("no such table")
            entryPoint(
                mockk<BookmarkSyncWorkerEntryPoint> {
                    every { syncBookmarks() } returns mockk<SyncBookmarksUseCase> { coEvery { this@mockk.invoke(false) } throws error }
                },
            )
            val result = BookmarkSyncWorker(context, params(attemptsBefore = 4)).doWork()
            assertEquals(ListenableWorker.Result.failure(), result)
            assertLoggedUnexpected("BookmarkSyncWorker", attempt = 5, error)
        }

    @Test
    fun `a download that throws outside its tracks fails the run and logs the attempt`() =
        runTest {
            val error = IllegalStateException("settings unreadable")
            entryPoint(mockk<DownloadWorkerEntryPoint> { every { offlineModeState() } returns mockk { every { isEnabled } throws error } })
            val result = TrackDownloadWorker(context, params(attemptsBefore = 0)).doWork()
            assertEquals(ListenableWorker.Result.failure(), result)
            assertLoggedUnexpected("TrackDownloadWorker", attempt = 1, error)
        }
}
