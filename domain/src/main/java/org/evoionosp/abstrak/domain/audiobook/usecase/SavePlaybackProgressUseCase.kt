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
import org.evoionosp.abstrak.domain.audiobook.repository.PendingProgressStore
import org.evoionosp.abstrak.domain.audiobook.sync.ProgressSyncScheduler
import org.evoionosp.abstrak.domain.library.model.CatalogError
import org.evoionosp.abstrak.domain.library.model.DomainResult
import org.evoionosp.abstrak.domain.session.AccountDataLock
import org.evoionosp.abstrak.domain.session.SessionOwnership

/**
 * Saves where a book is, on the device first and to the server, queued when it can't be reached.
 * One save runs at a time, and a save read before the newest one already made for its book (a
 * playback save that was still waiting when the book was reset or marked finished) is dropped, so
 * an older place can never overwrite a newer one, here or on the server. Which was read first is
 * told by [ProgressReadOrder], not the wall clock, and a dropped save reports it was not saved.
 *
 * The device's writes (the Continue Listening shelf, then the queued row) happen together under
 * [AccountDataLock], and only while the save's session still speaks for the signed-in account: a
 * save still waiting when its account signed out, or another signed in, writes nothing.
 *
 * A save with nothing queued before it goes straight to the server, queued and sent under the
 * queue's delivery lock ([SyncPendingProgressUseCase.delivering]): a sync running meanwhile can't
 * pick its row up and send it again, maybe after a newer save. One that finds progress queued for
 * the book is delivered by the queue, merged with the server's.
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
    ) {
        private val mutex = Mutex()

        /** Each book's newest save in this process: its [ProgressReadOrder] number. */
        private val newestRead = HashMap<String, Long>()

        /**
         * [updatedAtMillis] is when [absoluteSeconds] was read, in Unix epoch milliseconds on this
         * device's clock. It goes to the server as the progress lastUpdate and stays on a queued
         * row, so later merges compare when the listening happened rather than when it was sent.
         * [readOrder] is that read's [ProgressReadOrder.next], taken with it: a save read before the
         * newest one made for its book is dropped, however the clock moved between them.
         * [finishedAtMillis] says when a finishing save finished the book, if not then (an Undo
         * putting back an earlier finish). [unfinishFirst] says the server has the book finished and
         * this save takes it back to a place in it: Audiobookshelf drops the place sent with an
         * un-finish, so it's sent twice, the first un-finishing it (the queue does the same when it
         * finds the server's record finished).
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
                            audiobookRepository.recordListeningProgress(
                                libraryId = libraryId,
                                audiobookId = audiobookId,
                                positionSeconds = absoluteSeconds,
                                isFinished = isFinished,
                            )
                            val queuedBefore = pendingProgressStore.get(audiobookId) != null
                            // Device first: the save is queued before it's sent, so a send that's cancelled or a
                            // process that dies mid-request still goes out later. A delivered save leaves the queue.
                            pendingProgressStore.put(libraryId, audiobookId, progress)
                            queuedBefore
                        } ?: return@delivering ProgressSaveResult.NOT_SAVED
                    if (alreadyQueued) {
                        null
                    } else {
                        send(
                            baseUrl,
                            accessToken,
                            queued,
                            unfinishFirst =
                                unfinishFirst && !isFinished && absoluteSeconds > 0.0,
                        )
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

                // Turned down for good: the book is gone, or the user may no longer have it. It leaves
                // the shelf too, as it will the server's, unless a newer save took the row meanwhile.
                (result as DomainResult.Failure).error == CatalogError.NOT_FOUND -> {
                    accountDataLock.withLock {
                        if (pendingProgressStore.remove(queued)) {
                            audiobookRepository.dropFromContinueListening(queued.audiobookId)
                        }
                    }
                    ProgressSaveResult.NOT_SAVED
                }

                // Kept for later: offline, a failing server, or a 401 the authenticator couldn't fix
                // now. The session may come back (a refresh that failed for now, the same account
                // signing in again), and the save with it; another account's sign-in removes it.
                else -> {
                    progressSyncScheduler.schedule()
                    ProgressSaveResult.QUEUED
                }
            }
        }
    }
