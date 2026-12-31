package org.evoionosp.abstrak.data.bookmark.sync

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.BackoffPolicy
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
import org.evoionosp.abstrak.domain.bookmark.repository.BookmarkSyncResult
import org.evoionosp.abstrak.domain.bookmark.usecase.SyncBookmarksUseCase
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WorkManagerBookmarkSyncSchedulerTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val workManager = mockk<WorkManager>()
    private val enqueued = mutableListOf<Pair<String, ExistingWorkPolicy>>()

    @Before
    fun setUp() {
        mockkObject(WorkManager.Companion)
        mockkStatic(EntryPointAccessors::class)
        every { WorkManager.getInstance(context) } returns workManager
        every { workManager.enqueueUniqueWork(any(), any(), any<OneTimeWorkRequest>()) } answers {
            val work = thirdArg<OneTimeWorkRequest>().workSpec
            assertEquals(NetworkType.CONNECTED, work.constraints.requiredNetworkType)
            assertEquals(BackoffPolicy.EXPONENTIAL, work.backoffPolicy)
            enqueued += firstArg<String>() to secondArg()
            mockk(relaxed = true)
        }
    }

    @After
    fun tearDown() {
        unmockkObject(WorkManager.Companion)
        unmockkStatic(EntryPointAccessors::class)
    }

    @Test
    fun `a change runs after a send on its way, which may have missed it, and a send now takes that one's place`() {
        val scheduler = WorkManagerBookmarkSyncScheduler(context)
        scheduler.schedule()
        scheduler.scheduleNow()
        assertEquals(
            listOf("bookmark-sync" to ExistingWorkPolicy.APPEND_OR_REPLACE, "bookmark-sync" to ExistingWorkPolicy.REPLACE),
            enqueued,
        )
    }

    @Test
    fun `the worker only sends, and tries again only while there's something it could still send`() =
        runTest {
            val sync = mockk<SyncBookmarksUseCase>()
            every { EntryPointAccessors.fromApplication(any(), BookmarkSyncWorkerEntryPoint::class.java) } returns
                mockk { every { syncBookmarks() } returns sync }
            val outcomes =
                BookmarkSyncResult.entries.associateWith { result ->
                    coEvery { sync.invoke(pull = false) } returns result
                    BookmarkSyncWorker(context, mockk(relaxed = true)).doWork()
                }
            assertEquals(
                mapOf(
                    BookmarkSyncResult.DONE to ListenableWorker.Result.success(),
                    BookmarkSyncResult.SIGNED_OUT to ListenableWorker.Result.success(),
                    BookmarkSyncResult.RETRY to ListenableWorker.Result.retry(),
                ),
                outcomes,
            )
        }
}
