package org.evoionosp.abstrak.data.download.work
import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.first
import org.evoionosp.abstrak.data.connectivity.OfflineModeState
import org.evoionosp.abstrak.data.diagnostics.causeClasses
import org.evoionosp.abstrak.data.diagnostics.loggingUnexpectedFailures
import org.evoionosp.abstrak.domain.download.repository.DownloadRepository
import org.evoionosp.abstrak.domain.server.localnetwork.LocalNetworkAccess
import org.evoionosp.abstrak.domain.session.SessionStore
import org.evoionosp.abstrak.domain.session.usecase.GetValidSessionUseCase
import timber.log.Timber

@EntryPoint
@InstallIn(SingletonComponent::class)
interface DownloadWorkerEntryPoint {
    fun batchDownloader(): TrackBatchDownloader

    fun downloadRepository(): DownloadRepository

    fun downloadRecovery(): DownloadRecovery

    fun offlineModeState(): OfflineModeState

    fun getValidSession(): GetValidSessionUseCase

    fun sessionStore(): SessionStore

    fun localNetworkAccess(): LocalNetworkAccess
}

class TrackDownloadWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    private val notification = DownloadNotification(appContext)
    private var foregroundDenied = false

    override suspend fun doWork(): Result = loggingUnexpectedFailures(logCauseClassesOnly = true) { download() }

    private suspend fun download(): Result {
        val audiobookId = inputData.getString(KEY_BOOK) ?: return Result.failure()
        val trackIndexes = inputData.getIntArray(KEY_TRACKS)?.toList().orEmpty()
        if (trackIndexes.isEmpty()) return Result.failure()
        val entryPoint =
            EntryPointAccessors.fromApplication(
                applicationContext,
                DownloadWorkerEntryPoint::class.java,
            )
        // Offline mode keeps the tracks queued until it resumes them; trying would spend their retries for nothing.
        if (entryPoint.offlineModeState().isEnabled.first()) return Result.success()
        val sessions = entryPoint.sessionStore()
        val owner = sessions.dataOwner() ?: return Result.success()
        val account = inputData.getString(KEY_ACCOUNT) ?: owner
        if (account != owner) return Result.success()

        suspend fun ownsWork(): Boolean =
            sessions.dataOwner() == account && sessions.session.first()?.accountKey == account

        suspend fun leaveQueued(
            indexes: List<Int>,
            canResume: suspend () -> Boolean,
        ) {
            // Published before the check, so a sign-in or a grant right now can't miss them, nor this one miss it.
            setProgress(workDataOf(KEY_UNCOVERED_TRACKS to indexes.toIntArray()))
            if (canResume() && !entryPoint.offlineModeState().isEnabled.first()) {
                entryPoint.downloadRecovery().resumeBook(audiobookId, account, indexes)
            }
        }
        if (!ownsWork()) {
            if (sessions.session.first() == null && sessions.dataOwner() == account) {
                leaveQueued(trackIndexes, ::ownsWork)
            }
            return Result.success()
        }
        val getValidSession = entryPoint.getValidSession()
        showProgress(audiobookId, doneCount = 0, totalCount = trackIndexes.size)
        val result =
            entryPoint.batchDownloader().downloadBatch(
                audiobookId = audiobookId,
                trackIndexes = trackIndexes,
                tokenProvider = { getValidSession()?.takeIf { it.accountKey == account }?.accessToken },
                wifiOnly = inputData.getBoolean(KEY_WIFI_ONLY, false),
                ownsWork = ::ownsWork,
                runAttemptCount = runAttemptCount,
            ) { done, total ->
                showProgress(audiobookId, done, total)
            }
        if (result.aborted || !ownsWork()) {
            if (sessions.dataOwner() == account) leaveQueued(trackIndexes, ::ownsWork)
            return Result.success()
        }
        if (result.deniedTrackIndexes.isNotEmpty()) {
            leaveQueued(result.deniedTrackIndexes) { entryPoint.localNetworkAccess().granted.value }
        }
        return if (result.retryNeeded) Result.retry() else Result.success()
    }

    private suspend fun showProgress(
        audiobookId: String,
        doneCount: Int,
        totalCount: Int,
    ) {
        if (foregroundDenied) return
        try {
            setForeground(notification.foregroundInfo(audiobookId, doneCount, totalCount))
        } catch (denied: IllegalStateException) {
            Timber.d("Downloading without a foreground notification (%s)", denied.causeClasses())
            foregroundDenied = true
        }
    }

    companion object {
        const val KEY_BOOK = "audiobookId"
        const val KEY_TRACKS = "trackIndexes"
        const val KEY_WIFI_ONLY = "wifiOnly"
        internal const val KEY_ACCOUNT = "downloadAccount"
        internal const val KEY_UNCOVERED_TRACKS = "localNetworkDenied"
    }
}
