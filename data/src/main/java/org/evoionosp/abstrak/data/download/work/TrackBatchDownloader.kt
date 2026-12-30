package org.evoionosp.abstrak.data.download.work
import java.io.File
import javax.inject.Inject
import javax.inject.Named
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.evoionosp.abstrak.data.audiobook.local.dao.AudiobookDetailDao
import org.evoionosp.abstrak.data.diagnostics.causeClasses
import org.evoionosp.abstrak.data.download.file.DownloadFileStore
import org.evoionosp.abstrak.data.download.file.isPlayableDownload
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
                    runBatch(
                        audiobookId,
                        trackIndexes,
                        tokenProvider,
                        runAttemptCount,
                        wifiOnly,
                        ownsWork,
                        onTrackStarted,
                    )
                }
            }

        private suspend fun runBatch(
            audiobookId: String,
            trackIndexes: List<Int>,
            tokenProvider: suspend () -> String?,
            runAttemptCount: Int,
            wifiOnly: Boolean?,
            ownsWork: suspend () -> Boolean,
            onTrackStarted: suspend (doneCount: Int, totalCount: Int) -> Unit,
        ): BatchResult =
            coroutineScope {
                if (!ownsWork()) return@coroutineScope BatchResult(false, aborted = true)
                val catalogTracks =
                    audiobookDetailDao.getTracks(audiobookId).associateBy { it.trackIndex }
                var retryNeeded = false
                val deniedTrackIndexes = mutableListOf<Int>()
                try {
                    trackIndexes.forEachIndexed { position, trackIndex ->
                        ensureActive()
                        onTrackStarted(position, trackIndexes.size)
                        val catalog = catalogTracks[trackIndex]
                        val ino = catalog?.let { inoFromUrl(it.remoteUrl) }
                        val existing =
                            accountDataLock.withLock {
                                if (!ownsWork()) return@withLock null
                                val row = trackDownloadDao.getTrack(audiobookId, trackIndex) ?: return@withLock null
                                if (wifiOnly != null && row.wifiOnly != wifiOnly) return@withLock null
                                if (catalog == null) {
                                    Timber.i(
                                        "Download dropped: track %d of %s is no longer in the book",
                                        trackIndex,
                                        audiobookId,
                                    )
                                    trackDownloadDao.deleteTrack(audiobookId, trackIndex)
                                    return@withLock null
                                }
                                if (isStaleFile(row, ino)) {
                                    fileStore.deleteTrackFiles(audiobookId, trackIndex)
                                    trackDownloadDao.clearBytesDownloaded(audiobookId, trackIndex, now())
                                    when (row.status) {
                                        DownloadStatus.COMPLETED.name -> {
                                            if (trackDownloadDao.requeueCompleted(audiobookId, trackIndex, now()) ==
                                                0
                                            ) {
                                                return@withLock null
                                            }
                                        }

                                        DownloadStatus.QUEUED.name, DownloadStatus.DOWNLOADING.name -> {
                                            Unit
                                        }

                                        else -> {
                                            return@withLock null
                                        }
                                    }
                                } else if (isAlreadyComplete(row)) {
                                    return@withLock null
                                }
                                row.takeIf {
                                    trackDownloadDao.claimForDownload(audiobookId, trackIndex, ino, now(), wifiOnly) !=
                                        0
                                }
                            } ?: return@forEachIndexed
                        if (catalog == null) return@forEachIndexed
                        val tempFile = fileStore.tempFile(audiobookId, trackIndex)
                        try {
                            val accessToken =
                                tokenProvider() ?: run {
                                    Timber.i("Downloads of %s stopped: no one is signed in", audiobookId)
                                    accountDataLock.withLock {
                                        if (ownsWork()) trackDownloadDao.releaseClaim(audiobookId, trackIndex, now())
                                    }
                                    return@coroutineScope BatchResult(retryNeeded, aborted = true)
                                }
                            if (!ownsWork()) return@coroutineScope BatchResult(retryNeeded, aborted = true)
                            val extension = fileStore.extensionFor(catalog.mimeType, catalog.remoteUrl)
                            val storedTotal = existing.totalBytes
                            val outcome =
                                downloader.download(
                                    url = downloadUrl(catalog.remoteUrl),
                                    destFile = tempFile,
                                    accessToken = accessToken,
                                    resumeValidators =
                                        ResumeValidators(
                                            existing.etag,
                                            existing.lastModified,
                                        ),
                                    onProgress = { bytes, total ->
                                        val landed =
                                            recordWhileMine(audiobookId, trackIndex, ino, wifiOnly, ownsWork) {
                                                trackDownloadDao.updateProgress(
                                                    audiobookId = audiobookId,
                                                    trackIndex = trackIndex,
                                                    bytesDownloaded = bytes,
                                                    totalBytes = total,
                                                    updatedAtMillis = now(),
                                                )
                                            }
                                        if (!landed) throw StaleTrackException()
                                    },
                                    onHeaders = { etag, lastModified ->
                                        val landed =
                                            recordWhileMine(audiobookId, trackIndex, ino, wifiOnly, ownsWork) {
                                                trackDownloadDao.updateValidators(
                                                    audiobookId = audiobookId,
                                                    trackIndex = trackIndex,
                                                    etag = etag,
                                                    lastModified = lastModified,
                                                )
                                            }
                                        if (!landed) throw StaleTrackException()
                                    },
                                )
                            accountDataLock.withLock {
                                if (!ownsWork()) return@withLock
                                when (outcome) {
                                    is DownloadOutcome.Success -> {
                                        if (isCorruptResume(outcome, storedTotal)) {
                                            Timber.w(
                                                "Track %d of %s failed: the resumed file isn't the size it had",
                                                trackIndex,
                                                audiobookId,
                                            )
                                            fileStore.deleteTempFile(audiobookId, trackIndex)
                                            trackDownloadDao.markFailedAndClearBytes(audiobookId, trackIndex, now())
                                        } else {
                                            publish(
                                                audiobookId = audiobookId,
                                                trackIndex = trackIndex,
                                                ino = ino,
                                                tempFile = tempFile,
                                                extension = extension,
                                                bytesWritten = outcome.bytesWritten,
                                                totalBytes = outcome.totalBytes,
                                            )
                                        }
                                    }

                                    is DownloadOutcome.Failed -> {
                                        if (outcome.error == DownloadError.LocalNetworkBlocked) {
                                            if (settleFailure(audiobookId, trackIndex, tempFile, retryable = true)) {
                                                deniedTrackIndexes += trackIndex
                                            }
                                            return@withLock
                                        }
                                        // the network and a full disk can come back; the storage one logged itself
                                        val transient =
                                            outcome.error == DownloadError.Network ||
                                                outcome.error == DownloadError.Storage
                                        if (!transient) {
                                            Timber.w(
                                                "Track %d of %s failed: %s",
                                                trackIndex,
                                                audiobookId,
                                                outcome.error,
                                            )
                                        }
                                        val retryable = transient && runAttemptCount < MAX_RUN_ATTEMPTS
                                        if (transient &&
                                            !retryable
                                        ) {
                                            logGaveUp(audiobookId, trackIndex, runAttemptCount, outcome.error)
                                        }
                                        if (settleFailure(audiobookId, trackIndex, tempFile, retryable)) {
                                            retryNeeded = true
                                        }
                                    }
                                }
                            }
                        } catch (stale: StaleTrackException) {
                            accountDataLock.withLock {
                                if (ownsWork()) dropIfOrphaned(audiobookId, trackIndex, tempFile)
                            }
                            return@forEachIndexed
                        } catch (cancellation: CancellationException) {
                            throw cancellation
                        } catch (error: Exception) {
                            Timber.e(
                                "Track %d of %s failed unexpectedly (%s)",
                                trackIndex,
                                audiobookId,
                                error.causeClasses(),
                            )
                            val retryable = runAttemptCount < MAX_RUN_ATTEMPTS
                            if (!retryable) {
                                logGaveUp(
                                    audiobookId,
                                    trackIndex,
                                    runAttemptCount,
                                    error.javaClass.simpleName,
                                )
                            }
                            accountDataLock.withLock {
                                if (ownsWork() &&
                                    settleFailure(audiobookId, trackIndex, tempFile, retryable)
                                ) {
                                    retryNeeded = true
                                }
                            }
                        }
                    }
                    onTrackStarted(trackIndexes.size, trackIndexes.size)
                    BatchResult(retryNeeded, aborted = !ownsWork(), deniedTrackIndexes)
                } catch (cancellation: CancellationException) {
                    withContext(NonCancellable) {
                        accountDataLock.withLock {
                            if (ownsWork()) trackDownloadDao.requeueDownloading(audiobookId, now())
                        }
                    }
                    throw cancellation
                }
            }

        private fun logGaveUp(
            audiobookId: String,
            trackIndex: Int,
            runAttemptCount: Int,
            lastError: Any,
        ) {
            Timber.w(
                "Track %d of %s failed after %d attempts: %s",
                trackIndex,
                audiobookId,
                runAttemptCount + 1,
                lastError,
            )
        }

        private fun isAlreadyComplete(row: TrackDownloadEntity?): Boolean {
            if (row?.status != DownloadStatus.COMPLETED.name) return false
            return isPlayableDownload(row.localPath)
        }

        private fun isStaleFile(
            row: TrackDownloadEntity?,
            ino: String?,
        ): Boolean {
            val stored = row?.trackIno ?: return false
            return ino != null && stored != ino
        }

        private fun isCorruptResume(
            outcome: DownloadOutcome.Success,
            storedTotal: Long?,
        ): Boolean =
            outcome.resumed &&
                outcome.totalBytes != null &&
                storedTotal != null &&
                outcome.totalBytes != storedTotal

        private suspend fun publish(
            audiobookId: String,
            trackIndex: Int,
            ino: String?,
            tempFile: File,
            extension: String,
            bytesWritten: Long,
            totalBytes: Long?,
        ) {
            val finalFile = fileStore.trackFile(audiobookId, trackIndex, extension)
            fileStore.publishTempFile(tempFile, finalFile)
            val published =
                trackDownloadDao.markComplete(
                    audiobookId = audiobookId,
                    trackIndex = trackIndex,
                    trackIno = ino,
                    bytesDownloaded = bytesWritten,
                    totalBytes = totalBytes,
                    localPath = finalFile.absolutePath,
                    updatedAtMillis = now(),
                )
            if (published == 0) {
                dropIfOrphaned(audiobookId, trackIndex, finalFile)
            } else {
                Timber.i("Download finished: track %d of %s", trackIndex, audiobookId)
            }
        }

        private suspend fun recordWhileMine(
            audiobookId: String,
            trackIndex: Int,
            ino: String?,
            wifiOnly: Boolean?,
            ownsWork: suspend () -> Boolean,
            write: suspend () -> Int,
        ): Boolean =
            accountDataLock.withLock {
                if (!ownsWork()) return@withLock false
                if (write() != 0) return@withLock true
                val row = trackDownloadDao.getTrack(audiobookId, trackIndex) ?: return@withLock false
                // back in the queue, a row keeps the file it was claimed for; one queued anew after a cancel has none
                if (row.status != DownloadStatus.QUEUED.name || row.trackIno != ino) return@withLock false
                if (trackDownloadDao.claimForDownload(audiobookId, trackIndex, ino, now(), wifiOnly) == 0) {
                    return@withLock false
                }
                write() != 0
            }

        private suspend fun settleFailure(
            audiobookId: String,
            trackIndex: Int,
            tempFile: File,
            retryable: Boolean,
        ): Boolean {
            val partGone = !tempFile.exists()
            if (!retryable) {
                settleTrack(audiobookId, trackIndex, tempFile) {
                    if (partGone) {
                        trackDownloadDao.markFailedAndClearBytes(audiobookId, trackIndex, now())
                    } else {
                        trackDownloadDao.markFailed(audiobookId, trackIndex, now())
                    }
                }
                return false
            }
            val released =
                settleTrack(audiobookId, trackIndex, tempFile) {
                    trackDownloadDao.releaseClaim(audiobookId, trackIndex, now())
                }
            if (released && partGone) {
                trackDownloadDao.clearBytesDownloaded(audiobookId, trackIndex, now())
            }
            return released
        }

        private suspend fun settleTrack(
            audiobookId: String,
            trackIndex: Int,
            tempFile: File,
            write: suspend () -> Int,
        ): Boolean {
            if (write() != 0) return true
            dropIfOrphaned(audiobookId, trackIndex, tempFile)
            return false
        }

        private suspend fun dropIfOrphaned(
            audiobookId: String,
            trackIndex: Int,
            file: File,
        ) {
            if (trackDownloadDao.getTrack(audiobookId, trackIndex) == null) file.delete()
        }

        private fun now(): Long = System.currentTimeMillis()
    }

private class StaleTrackException : RuntimeException()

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
