package org.evoionosp.abstrak.data.stats.sync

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
import org.evoionosp.abstrak.data.diagnostics.loggingUnexpectedFailures
import org.evoionosp.abstrak.domain.stats.sync.ListeningSyncScheduler
import org.evoionosp.abstrak.domain.stats.usecase.ListeningSyncResult
import org.evoionosp.abstrak.domain.stats.usecase.RecordListeningUseCase
import org.evoionosp.abstrak.domain.stats.usecase.SyncListeningUseCase

@EntryPoint
@InstallIn(SingletonComponent::class)
interface ListeningSyncWorkerEntryPoint {
    fun syncListening(): SyncListeningUseCase
}

class ListeningSyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result =
        loggingUnexpectedFailures {
            val sync =
                EntryPointAccessors
                    .fromApplication(applicationContext, ListeningSyncWorkerEntryPoint::class.java)
                    .syncListening()
            when (sync()) {
                ListeningSyncResult.DONE, ListeningSyncResult.SIGNED_OUT -> Result.success()
                ListeningSyncResult.RETRY -> Result.retry()
            }
        }
}

@Singleton
class WorkManagerListeningSyncScheduler
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) : ListeningSyncScheduler {
        private val workManager: WorkManager by lazy { WorkManager.getInstance(context) }

        override fun schedule() {
            workManager.enqueueUniqueWork(UNIQUE_NAME, ExistingWorkPolicy.APPEND_OR_REPLACE, syncRequest())
        }

        override fun scheduleNow() {
            workManager.enqueueUniqueWork(UNIQUE_NAME, ExistingWorkPolicy.REPLACE, syncRequest())
        }

        /** Under a name of its own: only the next pause replaces it, and it never holds up what's ready to go. */
        override fun scheduleAfterPause() {
            val request = syncRequest(RecordListeningUseCase.PAUSE_MILLIS)
            workManager.enqueueUniqueWork(AFTER_PAUSE_NAME, ExistingWorkPolicy.REPLACE, request)
        }

        companion object {
            internal const val UNIQUE_NAME = "listening-sync"
            internal const val AFTER_PAUSE_NAME = "listening-sync-after-pause"
            private const val BACKOFF_SECONDS = 30L

            internal fun syncRequest(delayMillis: Long = 0L): OneTimeWorkRequest =
                OneTimeWorkRequestBuilder<ListeningSyncWorker>()
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                    .setInitialDelay(delayMillis, TimeUnit.MILLISECONDS)
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_SECONDS, TimeUnit.SECONDS)
                    .build()
        }
    }
