package org.evoionosp.abstrak.data.audiobook.sync
import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import javax.inject.Named
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import org.evoionosp.abstrak.data.audiobook.local.dao.PendingProgressDao
import org.evoionosp.abstrak.data.diagnostics.loggingUnexpectedFailures
import org.evoionosp.abstrak.domain.audiobook.repository.PendingProgressStore
import org.evoionosp.abstrak.domain.audiobook.usecase.ProgressSyncResult
import org.evoionosp.abstrak.domain.audiobook.usecase.SyncPendingProgressUseCase
import timber.log.Timber

@EntryPoint
@InstallIn(SingletonComponent::class)
interface ProgressSyncWorkerEntryPoint {
    fun syncPendingProgress(): SyncPendingProgressUseCase

    fun pendingProgressStore(): PendingProgressStore

    fun pendingProgressDao(): PendingProgressDao

    @Named("io")
    fun ioDispatcher(): CoroutineDispatcher
}

class ProgressSyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result =
        loggingUnexpectedFailures {
            val run = ProgressSyncHandoff.start()
            val entryPoint =
                EntryPointAccessors.fromApplication(applicationContext, ProgressSyncWorkerEntryPoint::class.java)
            val queue = entryPoint.pendingProgressStore()
            val queuedBefore = queue.getAll().size
            val result = entryPoint.syncPendingProgress()()
            val completion =
                if (result == ProgressSyncResult.DONE) {
                    withContext(entryPoint.ioDispatcher()) {
                        ProgressSyncHandoff.finish(run) { entryPoint.pendingProgressDao().count() }
                    }
                } else {
                    null
                }
            val queuedAfter = completion?.queued ?: queue.getAll().size
            if (queuedBefore > 0 || queuedAfter > 0) {
                Timber.i(
                    "Progress sync %s on attempt %d: %d sent or settled, %d still queued",
                    result,
                    runAttemptCount + 1,
                    (queuedBefore - queuedAfter).coerceAtLeast(0),
                    queuedAfter,
                )
            }
            when (result) {
                ProgressSyncResult.DONE -> if (completion?.finished == true) Result.success() else Result.retry()
                ProgressSyncResult.SIGNED_OUT -> Result.success()
                ProgressSyncResult.RETRY -> Result.retry()
            }
        }
}
