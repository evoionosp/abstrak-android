package org.evoionosp.abstrak.data.download.work
import java.io.File
import javax.inject.Inject
import javax.inject.Named
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.evoionosp.abstrak.data.audiobook.local.dao.AudiobookDetailDao
import org.evoionosp.abstrak.data.audiobook.local.entity.AudiobookTrackEntity
import org.evoionosp.abstrak.data.diagnostics.causeClasses
import org.evoionosp.abstrak.data.download.file.DownloadFileStore
import org.evoionosp.abstrak.data.download.local.dao.TrackDownloadDao
import org.evoionosp.abstrak.data.download.local.entity.TrackDownloadEntity
import org.evoionosp.abstrak.data.download.remote.DownloadError
import org.evoionosp.abstrak.data.download.remote.DownloadOutcome
import org.evoionosp.abstrak.data.download.remote.RemoteFileDownloader
import org.evoionosp.abstrak.data.download.remote.ResumeValidators
import org.evoionosp.abstrak.domain.download.model.DownloadStatus
import org.evoionosp.abstrak.domain.session.AccountDataLock
import timber.log.Timber

data class BatchResult(
    val retryNeeded: Boolean,
    val aborted: Boolean,
    val deniedTrackIndexes: List<Int> = emptyList(),
)

/** Downloads a book's queued tracks one after another, a batch of the same book at a time. */
class TrackBatchDownloader
    @Inject
    constructor(
        private val trackDownloadDao: TrackDownloadDao,
        private val audiobookDetailDao: AudiobookDetailDao,
        private val fileStore: DownloadFileStore,
        private val downloader: RemoteFileDownloader,
        private val bookLocks: DownloadBookLocks,
        private val accountDataLock: AccountDataLock,
        @Named("io") private val ioDispatcher: CoroutineDispatcher,
    ) {
        suspend fun downloadBatch(
            audiobookId: String,
            trackIndexes: List<Int>,
            tokenProvider: suspend () -> String?,
            runAttemptCount: Int = 0,
            wifiOnly: Boolean? = null,
            ownsWork: suspend () -> Boolean = { true },
            onTrackStarted: suspend (doneCount: Int, totalCount: Int) -> Unit = { _, _ -> },
        ): BatchResult =
            withContext(ioDispatcher) {
                bookLocks.lockFor(audiobookId).withLock {
                    Batch(audiobookId, trackIndexes, tokenProvider, runAttemptCount, wifiOnly, ownsWork)
                        .run(onTrackStarted)
                }
            }

        /** One run over a book's tracks. Once the work isn't its account's any more ([ownsWork]), it writes nothing. */
        private inner class Batch(
            private val audiobookId: String,
            private val trackIndexes: List<Int>,
            private val tokenProvider: suspend () -> String?,
            private val runAttemptCount: Int,
            private val wifiOnly: Boolean?,
            private val ownsWork: suspend () -> Boolean,
        ) {
            private val hasAttemptsLeft = runAttemptCount < MAX_RUN_ATTEMPTS

            suspend fun run(onTrackStarted: suspend (doneCount: Int, totalCount: Int) -> Unit): BatchResult {
                if (!ownsWork()) return BatchResult(retryNeeded = false, aborted = true)
                val catalog = audiobookDetailDao.getTracks(audiobookId).associateBy { it.trackIndex }
                var retryNeeded = false
                val denied = mutableListOf<Int>()
                try {
                    trackIndexes.forEachIndexed { position, trackIndex ->
                        currentCoroutineContext().ensureActive()
                        onTrackStarted(position, trackIndexes.size)
                        val track = claim(trackIndex, catalog[trackIndex]) ?: return@forEachIndexed
                        when (download(track)) {
                            TrackEnd.SETTLED -> Unit
                            TrackEnd.REQUEUED -> retryNeeded = true
                            TrackEnd.DENIED -> denied += trackIndex
                            TrackEnd.ABORTED -> return BatchResult(retryNeeded, aborted = true)
                        }
                    }
                    onTrackStarted(trackIndexes.size, trackIndexes.size)
                    return BatchResult(retryNeeded, aborted = !ownsWork(), denied)
                } catch (cancellation: CancellationException) {
                    withContext(NonCancellable) {
                        whileOwned { trackDownloadDao.requeueDownloading(audiobookId, now()) }
                    }
                    throw cancellation
                }
            }

            /** Runs [block] under the account's lock; null, and nothing runs, once the work isn't the account's. */
            private suspend fun <T> whileOwned(block: suspend () -> T): T? =
                accountDataLock.withLock { if (ownsWork()) block() else null }

            /** Takes the track's row for this batch; null when there is nothing of it for this batch to download. */
            private suspend fun claim(
                trackIndex: Int,
                catalog: AudiobookTrackEntity?,
            ): ClaimedTrack? =
                whileOwned {
                    val row = trackDownloadDao.getTrack(audiobookId, trackIndex)
                    when {
                        row == null || (wifiOnly != null && row.wifiOnly != wifiOnly) -> {
                            null
                        }

                        catalog == null -> {
                            Timber.i(
                                "Download dropped: track %d of %s is no longer in the book",
                                trackIndex,
                                audiobookId,
                            )
                            trackDownloadDao.deleteTrack(audiobookId, trackIndex)
                            null
                        }

                        else -> {
                            if (row.isReplacedAt(catalog.remoteUrl)) {
                                fileStore.deleteTrackFiles(audiobookId, trackIndex)
                                trackDownloadDao.clearBytesDownloaded(audiobookId, trackIndex, now())
                                trackDownloadDao.requeueCompleted(audiobookId, trackIndex, now())
                            }
                            ClaimedTrack(
                                row,
                                catalog,
                                fileStore.tempFile(audiobookId, trackIndex),
                            ).takeIf { claimRow(it) }
                        }
                    }
                }

            /** Only a queued or interrupted row can be claimed, so a finished or failed one is left as it is. */
            private suspend fun claimRow(track: ClaimedTrack): Boolean =
                trackDownloadDao.claimForDownload(audiobookId, track.index, track.ino, now(), wifiOnly) != 0

            private suspend fun download(track: ClaimedTrack): TrackEnd =
                try {
                    val accessToken = tokenProvider()
                    when {
                        accessToken == null -> {
                            Timber.i("Downloads of %s stopped: no one is signed in", audiobookId)
                            whileOwned { trackDownloadDao.releaseClaim(audiobookId, track.index, now()) }
                            TrackEnd.ABORTED
                        }

                        !ownsWork() -> {
                            TrackEnd.ABORTED
                        }

                        else -> {
                            val outcome = fetch(track, accessToken)
                            whileOwned { settle(track, outcome) } ?: TrackEnd.SETTLED
                        }
                    }
                } catch (stale: StaleTrackException) {
                    whileOwned { dropIfOrphaned(track, track.tempFile) }
                    TrackEnd.SETTLED
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (error: Exception) {
                    Timber.e(
                        "Track %d of %s failed unexpectedly (%s)",
                        track.index,
                        audiobookId,
                        error.causeClasses(),
                    )
                    whileOwned { retryOrGiveUp(track, error.javaClass.simpleName) } ?: TrackEnd.SETTLED
                }

            private suspend fun fetch(
                track: ClaimedTrack,
                accessToken: String,
            ): DownloadOutcome =
                downloader.download(
                    url = downloadUrl(track.catalog.remoteUrl),
                    destFile = track.tempFile,
                    accessToken = accessToken,
                    resumeValidators = ResumeValidators(track.row.etag, track.row.lastModified),
                    onProgress = { bytes, total ->
                        record(track) {
                            trackDownloadDao.updateProgress(
                                audiobookId = audiobookId,
                                trackIndex = track.index,
                                bytesDownloaded = bytes,
                                totalBytes = total,
                                updatedAtMillis = now(),
                            )
                        }
                    },
                    onHeaders = { etag, lastModified ->
                        record(track) {
                            trackDownloadDao.updateValidators(
                                audiobookId = audiobookId,
                                trackIndex = track.index,
                                etag = etag,
                                lastModified = lastModified,
                            )
                        }
                    },
                )

            /** Writes to the claimed row, taking it back if it was queued again meanwhile; throws once it's lost. */
            private suspend fun record(
                track: ClaimedTrack,
                write: suspend () -> Int,
            ) {
                val landed = whileOwned { write() != 0 || (isQueuedAgain(track) && claimRow(track) && write() != 0) }
                if (landed != true) throw StaleTrackException()
            }

            /** Back in the queue, a row keeps the file it was claimed for; one queued anew after a cancel has none. */
            private suspend fun isQueuedAgain(track: ClaimedTrack): Boolean {
                val row = trackDownloadDao.getTrack(audiobookId, track.index) ?: return false
                return row.status == DownloadStatus.QUEUED.name && row.trackIno == track.ino
            }

            private suspend fun settle(
                track: ClaimedTrack,
                outcome: DownloadOutcome,
            ): TrackEnd =
                when (outcome) {
                    is DownloadOutcome.Success -> {
                        if (outcome.isCorruptResume(track.row.totalBytes)) {
                            Timber.w(
                                "Track %d of %s failed: the resumed file isn't the size it had",
                                track.index,
                                audiobookId,
                            )
                            fileStore.deleteTempFile(audiobookId, track.index)
                            trackDownloadDao.markFailedAndClearBytes(audiobookId, track.index, now())
                        } else {
                            publish(track, outcome)
                        }
                        TrackEnd.SETTLED
                    }

                    is DownloadOutcome.Failed -> {
                        when (outcome.error) {
                            DownloadError.LocalNetworkBlocked -> {
                                if (requeue(track)) TrackEnd.DENIED else TrackEnd.SETTLED
                            }

                            // the network and a full disk can come back; the storage one logged itself
                            DownloadError.Network, DownloadError.Storage -> {
                                retryOrGiveUp(track, outcome.error)
                            }

                            else -> {
                                Timber.w("Track %d of %s failed: %s", track.index, audiobookId, outcome.error)
                                markFailed(track)
                                TrackEnd.SETTLED
                            }
                        }
                    }
                }

            private suspend fun retryOrGiveUp(
                track: ClaimedTrack,
                lastError: Any,
            ): TrackEnd {
                if (hasAttemptsLeft) return if (requeue(track)) TrackEnd.REQUEUED else TrackEnd.SETTLED
                Timber.w(
                    "Track %d of %s failed after %d attempts: %s",
                    track.index,
                    audiobookId,
                    runAttemptCount + 1,
                    lastError,
                )
                markFailed(track)
                return TrackEnd.SETTLED
            }

            private suspend fun publish(
                track: ClaimedTrack,
                outcome: DownloadOutcome.Success,
            ) {
                val extension = fileStore.extensionFor(track.catalog.mimeType, track.catalog.remoteUrl)
                val file = fileStore.trackFile(audiobookId, track.index, extension)
                fileStore.publishTempFile(track.tempFile, file)
                val published =
                    trackDownloadDao.markComplete(
                        audiobookId = audiobookId,
                        trackIndex = track.index,
                        trackIno = track.ino,
                        bytesDownloaded = outcome.bytesWritten,
                        totalBytes = outcome.totalBytes,
                        localPath = file.absolutePath,
                        updatedAtMillis = now(),
                    )
                if (published == 0) {
                    dropIfOrphaned(track, file)
                } else {
                    Timber.i("Download finished: track %d of %s", track.index, audiobookId)
                }
            }

            /** Puts the row back in the queue with what it has so far; false when it's no longer this download's. */
            private suspend fun requeue(track: ClaimedTrack): Boolean {
                if (trackDownloadDao.releaseClaim(audiobookId, track.index, now()) == 0) {
                    dropIfOrphaned(track, track.tempFile)
                    return false
                }
                if (!track.tempFile.exists()) trackDownloadDao.clearBytesDownloaded(audiobookId, track.index, now())
                return true
            }

            private suspend fun markFailed(track: ClaimedTrack) {
                val marked =
                    if (track.tempFile.exists()) {
                        trackDownloadDao.markFailed(audiobookId, track.index, now())
                    } else {
                        trackDownloadDao.markFailedAndClearBytes(audiobookId, track.index, now())
                    }
                if (marked == 0) dropIfOrphaned(track, track.tempFile)
            }

            private suspend fun dropIfOrphaned(
                track: ClaimedTrack,
                file: File,
            ) {
                if (trackDownloadDao.getTrack(audiobookId, track.index) == null) file.delete()
            }
        }

        private fun now(): Long = System.currentTimeMillis()

        /** A track the batch downloads: its [row] as it was before the claim, and the book's current file for it. */
        private class ClaimedTrack(
            val row: TrackDownloadEntity,
            val catalog: AudiobookTrackEntity,
            val tempFile: File,
        ) {
            val index: Int = row.trackIndex
            val ino: String? = inoFromUrl(catalog.remoteUrl)
        }

        private enum class TrackEnd {
            /** Downloaded, failed for good, or no longer wanted. */
            SETTLED,

            /** Back in the queue, for the work's next attempt. */
            REQUEUED,

            /** Back in the queue until local network access is granted. */
            DENIED,

            /** The batch can't go on: no one is signed in, or someone else is. */
            ABORTED,
        }
    }

/** The row a download claimed is gone, or another download's: this one stops. */
private class StaleTrackException : RuntimeException()

private fun DownloadOutcome.Success.isCorruptResume(storedTotal: Long?): Boolean =
    resumed && totalBytes != null && storedTotal != null && totalBytes != storedTotal

internal fun downloadUrl(remoteUrl: String): String {
    val base = remoteUrl.substringBefore("?")
    val query = remoteUrl.substringAfter("?", "")
    if (base.endsWith(DOWNLOAD_SUFFIX)) return remoteUrl
    return base + DOWNLOAD_SUFFIX + ("?$query".takeIf { query.isNotEmpty() }.orEmpty())
}

private const val DOWNLOAD_SUFFIX = "/download"
private const val MAX_RUN_ATTEMPTS = 5

internal fun inoFromUrl(remoteUrl: String): String? =
    remoteUrl
        .substringBefore("?")
        .substringAfterLast("/file/", "")
        .substringBefore("/")
        .takeIf { it.isNotEmpty() }

/** Whether the server has since replaced the file this download is of: the ino in the track's URL changed. */
internal fun TrackDownloadEntity.isReplacedAt(catalogRemoteUrl: String): Boolean {
    val downloaded = trackIno ?: return false
    val current = inoFromUrl(catalogRemoteUrl) ?: return false
    return downloaded != current
}
