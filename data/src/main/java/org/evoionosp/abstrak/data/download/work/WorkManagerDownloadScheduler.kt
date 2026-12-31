package org.evoionosp.abstrak.data.download.work
import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.await
import androidx.work.workDataOf
import dagger.hilt.android.qualifiers.ApplicationContext
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

@Singleton
class WorkManagerDownloadScheduler internal constructor(
    private val workManagerProvider: () -> WorkManager,
) : DownloadWorkScheduler {
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) : this({ WorkManager.getInstance(context) })

    private val workManager by lazy(workManagerProvider)
    private val scheduling = Mutex()

    override suspend fun scheduleBook(
        audiobookId: String,
        trackIndexes: List<Int>,
        wifiOnly: Boolean,
        accountKey: String,
    ) {
        scheduling.withLock { enqueue(audiobookId, trackIndexes, wifiOnly, accountKey) }
    }

    override suspend fun resumeBook(
        audiobookId: String,
        trackIndexes: List<Int>,
        wifiOnly: Boolean,
        accountKey: String,
    ) {
        if (trackIndexes.isEmpty()) return
        scheduling.withLock {
            val covered =
                workManager
                    .getWorkInfosForUniqueWorkFlow(uniqueName(audiobookId, wifiOnly))
                    .first()
                    .filter { !it.state.isFinished && it.constraints.requiredNetworkType == networkType(wifiOnly) }
                    .filter { accountTag(accountKey) in it.tags }
                    .flatMapTo(mutableSetOf()) { work ->
                        val denied =
                            work.progress
                                .getIntArray(TrackDownloadWorker.KEY_UNCOVERED_TRACKS)
                                ?.toSet()
                                .orEmpty()
                        work.tags.mapNotNull { trackIndex(it) }.filterNot { it in denied }
                    }
            enqueue(audiobookId, trackIndexes.filterNot { it in covered }, wifiOnly, accountKey)
        }
    }

    private suspend fun enqueue(
        audiobookId: String,
        trackIndexes: List<Int>,
        wifiOnly: Boolean,
        accountKey: String,
    ) {
        if (trackIndexes.isEmpty()) return
        workManager
            .enqueueUniqueWork(
                uniqueName(audiobookId, wifiOnly),
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                batchRequest(audiobookId, trackIndexes, wifiOnly, accountKey),
            ).await()
    }

    private fun batchRequest(
        audiobookId: String,
        trackIndexes: List<Int>,
        wifiOnly: Boolean,
        accountKey: String,
    ): OneTimeWorkRequest =
        OneTimeWorkRequestBuilder<TrackDownloadWorker>()
            .apply {
                trackIndexes.forEach { addTag("$TRACK_TAG$it") }
            }.addTag(accountTag(accountKey))
            .setInputData(
                workDataOf(
                    TrackDownloadWorker.KEY_BOOK to audiobookId,
                    TrackDownloadWorker.KEY_TRACKS to trackIndexes.toIntArray(),
                    TrackDownloadWorker.KEY_WIFI_ONLY to wifiOnly,
                    TrackDownloadWorker.KEY_ACCOUNT to accountKey,
                ),
            ).setConstraints(
                Constraints
                    .Builder()
                    .setRequiredNetworkType(
                        networkType(wifiOnly),
                    ).setRequiresStorageNotLow(true)
                    .build(),
            ).addTag(TAG_DOWNLOADS)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_SECONDS, TimeUnit.SECONDS)
            .build()

    override fun cancelBook(audiobookId: String) {
        workManager.cancelUniqueWork(legacyName(audiobookId))
        workManager.cancelUniqueWork(uniqueName(audiobookId, wifiOnly = false))
        workManager.cancelUniqueWork(uniqueName(audiobookId, wifiOnly = true))
    }

    override fun cancelAll() {
        workManager.cancelAllWorkByTag(TAG_DOWNLOADS)
    }

    companion object {
        // Different chains let a connected batch run even when its book's Wi-Fi work can't start.
        internal fun uniqueName(
            audiobookId: String,
            wifiOnly: Boolean,
        ): String = "downloads:${if (wifiOnly) "wifi" else "connected"}:$audiobookId"

        private fun legacyName(audiobookId: String): String = "download-$audiobookId"

        private fun networkType(wifiOnly: Boolean): NetworkType =
            if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED

        private fun trackIndex(tag: String): Int? = tag.removePrefix(TRACK_TAG).takeIf { it != tag }?.toIntOrNull()

        internal fun accountTag(accountKey: String): String =
            ACCOUNT_TAG + MessageDigest.getInstance("SHA-256").digest(accountKey.encodeToByteArray()).toHexString()

        private const val ACCOUNT_TAG = "download-account-"
        private const val TAG_DOWNLOADS = "abstrak-downloads"
        private const val TRACK_TAG = "download-track-"
        private const val BACKOFF_SECONDS = 30L
    }
}
