package org.evoionosp.abstrak.domain.audiobook.usecase
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.evoionosp.abstrak.domain.audiobook.model.PendingProgress
import org.evoionosp.abstrak.domain.audiobook.model.PlaybackProgress
import org.evoionosp.abstrak.domain.audiobook.playback.PlaybackPositionCalculator
import org.evoionosp.abstrak.domain.audiobook.playback.ProgressReadOrder
import org.evoionosp.abstrak.domain.audiobook.repository.AudiobookRepository
import org.evoionosp.abstrak.domain.audiobook.repository.LastBookStore
import org.evoionosp.abstrak.domain.audiobook.repository.PendingProgressStore
import org.evoionosp.abstrak.domain.audiobook.sync.ProgressSendGate
import org.evoionosp.abstrak.domain.audiobook.sync.ProgressSyncScheduler
import org.evoionosp.abstrak.domain.library.model.CatalogError
import org.evoionosp.abstrak.domain.library.model.DomainResult
import org.evoionosp.abstrak.domain.session.AccountDataLock
import org.evoionosp.abstrak.domain.session.SessionOwnership

/**
 * Saves where a book is on the device first, then on the server, one save at a time; what can't be sent stays
 * queued. A save that finds its book already queued is left to the queue, which merges it with the server's.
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
        private val sessionOwnership: SessionOwnership,
        private val accountDataLock: AccountDataLock,
        private val lastBookStore: LastBookStore,
        private val sendGate: ProgressSendGate,
    ) {
        private val mutex = Mutex()

        /** Each book's newest save in this process: its [ProgressReadOrder] number. */
        private val newestRead = HashMap<String, Long>()

        /**
         * [updatedAtMillis] is when [absoluteSeconds] was read (epoch ms), [readOrder] its [ProgressReadOrder.next].
         * [unfinishFirst]: the server has the book finished, and Audiobookshelf drops a place sent with an un-finish.
         */
        suspend operator fun invoke(
            baseUrl: String,
            accessToken: String,
            libraryId: String,
            audiobookId: String,
            absoluteSeconds: Double,
            totalSeconds: Double?,
            updatedAtMillis: Long,
            readOrder: Long,
            finishedAtMillis: Long? = null,
            unfinishFirst: Boolean = false,
        ): ProgressSaveResult =
            mutex.withLock {
                // a newer save of the book already went: this older place must not follow it
                if (readOrder <
                    (newestRead[audiobookId] ?: Long.MIN_VALUE)
                ) {
                    return@withLock ProgressSaveResult.NOT_SAVED
                }
                newestRead[audiobookId] = readOrder
                save(
                    baseUrl,
                    accessToken,
                    libraryId,
                    audiobookId,
                    absoluteSeconds,
                    totalSeconds,
                    updatedAtMillis,
                    finishedAtMillis,
                    unfinishFirst,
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
            unfinishFirst: Boolean,
        ): ProgressSaveResult {
            val isFinished = calculator.isFinished(absoluteSeconds, totalSeconds)
            val progress =
                PlaybackProgress(
                    currentTimeSeconds = absoluteSeconds,
                    durationSeconds = totalSeconds,
                    isFinished = isFinished,
                    lastUpdateMillis = updatedAtMillis,
                    finishedAtMillis = if (isFinished) finishedAtMillis ?: updatedAtMillis else null,
                )
            val queued = PendingProgress(libraryId, audiobookId, progress)
            val sent =
                syncPendingProgress.delivering {
                    val alreadyQueued =
                        accountDataLock.withLock {
                            // signed out, or someone else signed in, while this save waited: it's no one's now
                            if (!sessionOwnership.isCurrent(accessToken)) return@withLock null
                            val queuedBefore = pendingProgressStore.get(audiobookId) != null
                            // Device first: queued before it's sent, so an interrupted send still goes out later.
                            // Queued before it's recorded, so a read of the server's records can't drop the record.
                            pendingProgressStore.put(libraryId, audiobookId, progress)
                            audiobookRepository.recordProgress(audiobookId, progress)
                            lastBookStore.recordPlace(audiobookId, progress)
                            queuedBefore
                        } ?: return@delivering ProgressSaveResult.NOT_SAVED
                    when {
                        alreadyQueued -> {
                            null
                        }

                        // the server out of reach, and its minute's try made: queued, for when it can be reached
                        !sendGate.mayTry() -> {
                            progressSyncScheduler.schedule()
                            ProgressSaveResult.QUEUED
                        }

                        else -> {
                            send(
                                baseUrl,
                                accessToken,
                                queued,
                                unfinishFirst = unfinishFirst && !isFinished && absoluteSeconds > 0.0,
                            )
                        }
                    }
                }
            if (sent != null) return sent
            progressSyncScheduler.schedule()
            return when (syncPendingProgress(audiobookId)) {
                ProgressSyncResult.DONE -> ProgressSaveResult.SAVED

                // kept, for when the server can be reached, or the session comes back
                ProgressSyncResult.RETRY, ProgressSyncResult.SIGNED_OUT -> ProgressSaveResult.QUEUED
            }
        }

        /** Sends [queued], twice when it [unfinishFirst], and settles its row by the answer. */
        private suspend fun send(
            baseUrl: String,
            accessToken: String,
            queued: PendingProgress,
            unfinishFirst: Boolean,
        ): ProgressSaveResult {
            val send =
                suspend { audiobookRepository.saveProgress(baseUrl, accessToken, queued.audiobookId, queued.progress) }
            val result = send().let { first -> if (unfinishFirst && first is DomainResult.Success) send() else first }
            return when {
                result is DomainResult.Success -> {
                    pendingProgressStore.remove(queued)
                    ProgressSaveResult.SAVED
                }

                // Turned down for good (gone, or not the user's): no record kept, unless a newer save took the row.
                (result as DomainResult.Failure).error == CatalogError.NOT_FOUND -> {
                    accountDataLock.withLock {
                        if (pendingProgressStore.remove(queued)) {
                            audiobookRepository.dropProgress(queued.audiobookId)
                        }
                    }
                    ProgressSaveResult.NOT_SAVED
                }

                // Kept for later: offline, a failing server, or a 401 the authenticator couldn't fix now.
                // The session may come back, and the save with it; another account's sign-in removes it.
                else -> {
                    progressSyncScheduler.schedule()
                    ProgressSaveResult.QUEUED
                }
            }
        }
    }
