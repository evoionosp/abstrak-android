package org.evoionosp.abstrak.domain.audiobook.usecase
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.evoionosp.abstrak.domain.audiobook.model.PendingProgress
import org.evoionosp.abstrak.domain.audiobook.model.PlaybackProgress
import org.evoionosp.abstrak.domain.audiobook.playback.PlaybackPositionCalculator
import org.evoionosp.abstrak.domain.audiobook.repository.AudiobookRepository
import org.evoionosp.abstrak.domain.audiobook.repository.PendingProgressStore
import org.evoionosp.abstrak.domain.audiobook.sync.ProgressSyncScheduler
import org.evoionosp.abstrak.domain.library.model.CatalogError
import org.evoionosp.abstrak.domain.library.model.DomainResult

/**
 * Saves where a book is, on the device first and to the server, queued when it can't be reached.
 * One save runs at a time, and a save read before the newest one already made for its book (a
 * playback save that was still waiting when the book was reset or marked finished) is dropped, so
 * an older place can never overwrite a newer one, here or on the server.
 */
@Singleton
class SavePlaybackProgressUseCase
    @Inject
    constructor(
        private val audiobookRepository: AudiobookRepository,
        private val pendingProgressStore: PendingProgressStore,
        private val syncPendingProgress: SyncPendingProgressUseCase,
        private val progressSyncScheduler: ProgressSyncScheduler,
        private val calculator: PlaybackPositionCalculator,
    ) {
        private val mutex = Mutex()

        /** When each book's newest save in this process was read. */
        private val newestSaveAt = HashMap<String, Long>()

        /**
         * [updatedAtMillis] is when [absoluteSeconds] was read, in Unix epoch milliseconds on this
         * device's clock. It goes to the server as the progress lastUpdate and stays on a queued
         * row, so later merges compare when the listening happened rather than when it was sent.
         * [finishedAtMillis] says when a finishing save finished the book, if not then (an Undo
         * putting back an earlier finish).
         */
        suspend operator fun invoke(
            baseUrl: String,
            accessToken: String,
            libraryId: String,
            audiobookId: String,
            absoluteSeconds: Double,
            totalSeconds: Double?,
            updatedAtMillis: Long,
            finishedAtMillis: Long? = null,
        ): DomainResult<Unit> =
            mutex.withLock {
                if (updatedAtMillis <
                    (newestSaveAt[audiobookId] ?: Long.MIN_VALUE)
                ) {
                    return@withLock DomainResult.Success(Unit)
                }
                newestSaveAt[audiobookId] = updatedAtMillis
                save(
                    baseUrl,
                    accessToken,
                    libraryId,
                    audiobookId,
                    absoluteSeconds,
                    totalSeconds,
                    updatedAtMillis,
                    finishedAtMillis,
                )
            }

        private suspend fun save(
            baseUrl: String,
            accessToken: String,
            libraryId: String,
            audiobookId: String,
            absoluteSeconds: Double,
            totalSeconds: Double?,
            updatedAtMillis: Long,
            finishedAtMillis: Long?,
        ): DomainResult<Unit> {
            val isFinished = calculator.isFinished(absoluteSeconds, totalSeconds)
            audiobookRepository.recordListeningProgress(
                libraryId = libraryId,
                audiobookId = audiobookId,
                positionSeconds = absoluteSeconds,
                isFinished = isFinished,
            )
            val progress =
                PlaybackProgress(
                    currentTimeSeconds = absoluteSeconds,
                    durationSeconds = totalSeconds,
                    isFinished = isFinished,
                    lastUpdateMillis = updatedAtMillis,
                    finishedAtMillis = if (isFinished) finishedAtMillis ?: updatedAtMillis else null,
                )
            val alreadyQueued = pendingProgressStore.get(audiobookId) != null
            // Device first: the save is queued before it's sent, so a send that's cancelled or a
            // process that dies mid-request still goes out later. A delivered save leaves the queue.
            pendingProgressStore.put(libraryId, audiobookId, progress)
            if (alreadyQueued) {
                progressSyncScheduler.schedule()
                return when (syncPendingProgress(audiobookId)) {
                    ProgressSyncResult.DONE -> DomainResult.Success(Unit)
                    ProgressSyncResult.RETRY -> DomainResult.Failure(CatalogError.NETWORK)
                    ProgressSyncResult.SIGNED_OUT -> DomainResult.Failure(CatalogError.AUTH)
                }
            }
            val result =
                audiobookRepository.saveProgress(
                    baseUrl = baseUrl,
                    accessToken = accessToken,
                    audiobookId = audiobookId,
                    progress = progress,
                )
            val queued = PendingProgress(libraryId, audiobookId, progress)
            when {
                result is DomainResult.Failure && result.error.isWorthRetrying() -> progressSyncScheduler.schedule()

                // sent, or turned down for good (no access, the book is gone): nothing left to send
                else -> pendingProgressStore.remove(queued)
            }
            return result
        }

        private fun CatalogError.isWorthRetrying(): Boolean =
            this == CatalogError.CONNECTIVITY_UNAVAILABLE ||
                this == CatalogError.NETWORK ||
                this == CatalogError.UNKNOWN
    }
