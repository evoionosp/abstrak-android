package org.evoionosp.abstrak.data.download.work
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.first
import org.evoionosp.abstrak.data.R
import org.evoionosp.abstrak.data.connectivity.OfflineModeState
import org.evoionosp.abstrak.data.diagnostics.causeClasses
import org.evoionosp.abstrak.data.diagnostics.loggingUnexpectedFailures
import org.evoionosp.abstrak.data.download.repository.DownloadRepositoryImpl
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

    fun downloadRecovery(): DownloadRepositoryImpl

    fun offlineModeState(): OfflineModeState

    fun getValidSession(): GetValidSessionUseCase

    fun sessionStore(): SessionStore

    fun localNetworkAccess(): LocalNetworkAccess
}

class TrackDownloadWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    private var foregroundDenied = false
    private val notificationId = nextNotificationId.getAndIncrement()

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

        suspend fun leaveQueued(indexes: List<Int>) {
            // Publish before checking the session or grant so its observer and this fallback cannot miss each other.
            setProgress(workDataOf(KEY_UNCOVERED_TRACKS to indexes.toIntArray()))
            if (ownsWork() && !entryPoint.offlineModeState().isEnabled.first()) {
                entryPoint.downloadRecovery().resumeDownloads(audiobookId, indexes, account)
            }
        }
        if (!ownsWork()) {
            if (sessions.session.first() == null && sessions.dataOwner() == account) leaveQueued(trackIndexes)
            return Result.success()
        }
        val wifiOnly = inputData.getBoolean(KEY_WIFI_ONLY, false)
        val getValidSession = entryPoint.getValidSession()
        trySetForeground(foregroundInfo(audiobookId, doneCount = 0, totalCount = trackIndexes.size))
        val result =
            entryPoint.batchDownloader().downloadBatch(
                audiobookId = audiobookId,
                trackIndexes = trackIndexes,
                tokenProvider = { getValidSession()?.takeIf { it.accountKey == account }?.accessToken },
                wifiOnly = wifiOnly,
                ownsWork = ::ownsWork,
                runAttemptCount = runAttemptCount,
            ) { done, total ->
                trySetForeground(foregroundInfo(audiobookId, done, total))
            }
        if (result.aborted || !ownsWork()) {
            if (sessions.dataOwner() == account) leaveQueued(trackIndexes)
            return Result.success()
        }
        if (result.deniedTrackIndexes.isNotEmpty()) {
            setProgress(workDataOf(KEY_UNCOVERED_TRACKS to result.deniedTrackIndexes.toIntArray()))
            if (entryPoint.localNetworkAccess().granted.value && !entryPoint.offlineModeState().isEnabled.first()) {
                entryPoint.downloadRecovery().resumeDownloads(audiobookId, result.deniedTrackIndexes, account)
            }
        }
        return if (result.retryNeeded) Result.retry() else Result.success()
    }

    private suspend fun trySetForeground(info: ForegroundInfo) {
        if (foregroundDenied) return
        try {
            setForeground(info)
        } catch (denied: IllegalStateException) {
            Timber.d("Downloading without a foreground notification (%s)", denied.causeClasses())
            foregroundDenied = true
        }
    }

    private fun foregroundInfo(
        audiobookId: String,
        doneCount: Int,
        totalCount: Int,
    ): ForegroundInfo {
        ensureChannel()
        val context = applicationContext
        val contentIntent =
            appLaunchIntent(context)?.let { launch ->
                PendingIntent.getActivity(
                    context,
                    audiobookId.hashCode(),
                    launch,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
            }
        val cancelIntent =
            PendingIntent.getBroadcast(
                context,
                CANCEL_REQUEST_CODE_BASE + audiobookId.hashCode(),
                Intent(context, DownloadCancelReceiver::class.java).apply {
                    action = DownloadCancelReceiver.ACTION_CANCEL_DOWNLOAD
                    putExtra(DownloadCancelReceiver.EXTRA_BOOK, audiobookId)
                },
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        val notification =
            NotificationCompat
                .Builder(context, CHANNEL_ID)
                .setContentTitle(context.getString(R.string.download_notification_title))
                .setContentText(
                    context.getString(R.string.download_notification_progress, doneCount, totalCount),
                ).setSmallIcon(android.R.drawable.stat_sys_download)
                .setOngoing(true)
                .setProgress(totalCount, doneCount, false)
                .setContentIntent(contentIntent)
                .addAction(
                    android.R.drawable.ic_menu_close_clear_cancel,
                    context.getString(R.string.download_notification_cancel),
                    cancelIntent,
                ).build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(notificationId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(notificationId, notification)
        }
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = applicationContext.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    applicationContext.getString(R.string.download_notification_channel),
                    NotificationManager.IMPORTANCE_LOW,
                ),
            )
        }
    }

    /** Targets the activity, not its launcher entry: entries change with the app icon and may be switched off. */
    private fun appLaunchIntent(context: Context): Intent? {
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return null
        val activity =
            context.packageManager
                .resolveActivity(launch, 0)
                ?.activityInfo
                ?.targetActivity ?: return launch
        return launch.setClassName(context, activity)
    }

    companion object {
        const val KEY_BOOK = "audiobookId"
        const val KEY_TRACKS = "trackIndexes"
        const val KEY_WIFI_ONLY = "wifiOnly"
        internal const val KEY_ACCOUNT = "downloadAccount"
        internal const val KEY_UNCOVERED_TRACKS = "localNetworkDenied"
        private const val CHANNEL_ID = "abstrak-downloads"
        private val nextNotificationId = AtomicInteger(41_000)
        private const val CANCEL_REQUEST_CODE_BASE = 43_000
    }
}
