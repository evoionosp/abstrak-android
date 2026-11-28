package org.evoionosp.abstrak.data.bookmark.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import org.evoionosp.abstrak.domain.bookmark.repository.BookmarkSyncResult
import org.evoionosp.abstrak.domain.bookmark.sync.BookmarkSyncScheduler
import org.evoionosp.abstrak.domain.bookmark.usecase.SyncBookmarksUseCase

@EntryPoint
@InstallIn(SingletonComponent::class)
interface BookmarkSyncWorkerEntryPoint {
    fun syncBookmarks(): SyncBookmarksUseCase
}

/** Sends the bookmark changes made on the device, retrying with backoff until the server takes them. */
class BookmarkSyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val sync =
            EntryPointAccessors
                .fromApplication(applicationContext, BookmarkSyncWorkerEntryPoint::class.java)
                .syncBookmarks()
        return when (sync(pull = false)) {
            BookmarkSyncResult.DONE, BookmarkSyncResult.SIGNED_OUT -> Result.success()
            BookmarkSyncResult.RETRY -> Result.retry()
        }
    }
}

@Singleton
class WorkManagerBookmarkSyncScheduler
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) : BookmarkSyncScheduler {
        private val workManager: WorkManager by lazy { WorkManager.getInstance(context) }

        override fun schedule() {
            // Appended, not kept: a run already sending won't see a change made after it read the
            // queue, so the change gets a run of its own after it. The extra runs are cheap: the
            // worker only sends, and returns before any request when nothing is pending.
            workManager.enqueueUniqueWork(UNIQUE_NAME, ExistingWorkPolicy.APPEND_OR_REPLACE, syncRequest())
        }

        override fun scheduleNow() {
            workManager.enqueueUniqueWork(UNIQUE_NAME, ExistingWorkPolicy.REPLACE, syncRequest())
        }

        companion object {
            internal const val UNIQUE_NAME = "bookmark-sync"
            private const val BACKOFF_SECONDS = 15L

            internal fun syncRequest(): OneTimeWorkRequest =
                OneTimeWorkRequestBuilder<BookmarkSyncWorker>()
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_SECONDS, TimeUnit.SECONDS)
                    .build()
        }
    }
