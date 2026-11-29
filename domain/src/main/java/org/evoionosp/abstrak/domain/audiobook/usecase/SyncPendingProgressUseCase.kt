package org.evoionosp.abstrak.domain.audiobook.usecase
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.evoionosp.abstrak.domain.audiobook.model.PendingProgress
import org.evoionosp.abstrak.domain.audiobook.playback.ProgressMerge
import org.evoionosp.abstrak.domain.audiobook.repository.AudiobookRepository
import org.evoionosp.abstrak.domain.audiobook.repository.PendingProgressStore
import org.evoionosp.abstrak.domain.audiobook.sync.PulledProgress
import org.evoionosp.abstrak.domain.audiobook.sync.PulledProgressEvents
import org.evoionosp.abstrak.domain.library.model.CatalogError
import org.evoionosp.abstrak.domain.library.model.DomainResult
import org.evoionosp.abstrak.domain.session.AccountDataLock
import org.evoionosp.abstrak.domain.session.LoginSession
import org.evoionosp.abstrak.domain.session.SessionOwnership
import org.evoionosp.abstrak.domain.session.usecase.GetValidSessionUseCase

enum class ProgressSyncResult {
    DONE,
    RETRY,
    SIGNED_OUT,
}

/**
 * Delivers queued progress: each book's queued save goes to the server if it's newer than the
 * server's, and otherwise the server's place replaces it on the device. The queue is read once the
 * session that sends it is in hand (a sign-in to another account empties it before its session is
 * stored), and each book is sent only while that session still speaks for the signed-in account.
 * Settling a row on the device runs under [AccountDataLock], so a save made meanwhile either comes
 * first, and keeps its row, or after.
 *
 * One book is delivered at a time, under a lock a fresh save also holds from queueing its row to
 * sending it ([delivering], [SavePlaybackProgressUseCase]): each row is read again under it, so the
 * queue never sends a save already on its way, which could land after a newer one.
 */
@Singleton
class SyncPendingProgressUseCase
    @Inject
    constructor(
        private val pendingProgressStore: PendingProgressStore,
        private val audiobookRepository: AudiobookRepository,
        private val getValidSessionUseCase: GetValidSessionUseCase,
        private val pulledProgressEvents: PulledProgressEvents,
        private val sessionOwnership: SessionOwnership,
        private val accountDataLock: AccountDataLock,
    ) {
        private val mutex = Mutex()

        /** Held while one book's progress is on its way to the server, by the queue or a fresh save. */
        private val deliveryLock = Mutex()

        suspend operator fun invoke(audiobookId: String? = null): ProgressSyncResult =
            mutex.withLock {
                // nothing queued: done, without waking the session up
                if (queued(audiobookId).isEmpty()) return@withLock ProgressSyncResult.DONE
                val session = getValidSessionUseCase() ?: return@withLock ProgressSyncResult.SIGNED_OUT
                for (book in queued(audiobookId).map { it.audiobookId }) {
                    val result = deliveryLock.withLock { sync(session, book) }
                    if (result != ProgressSyncResult.DONE) return@withLock result
                }
                if (queued(audiobookId).isEmpty()) ProgressSyncResult.DONE else ProgressSyncResult.RETRY
            }

        /**
         * Runs [block], a fresh save queueing its row and sending it, while the queue delivers
         * nothing, so the queue can't pick that row up meanwhile and send it a second time.
         */
        internal suspend fun <T> delivering(block: suspend () -> T): T = deliveryLock.withLock { block() }

        private suspend fun queued(audiobookId: String?): List<PendingProgress> =
            if (audiobookId == null) {
                pendingProgressStore.getAll()
            } else {
                listOfNotNull(pendingProgressStore.get(audiobookId))
            }

        private suspend fun sync(
            session: LoginSession,
            audiobookId: String,
        ): ProgressSyncResult {
            // Read again under the delivery lock: since the list was read, a fresh save may have
            // delivered the row itself, or queued a newer one in its place.
            val pending = pendingProgressStore.get(audiobookId) ?: return ProgressSyncResult.DONE
            // another sign-in since the session was read: the queue is its own now, for its own run
            if (!sessionOwnership.isCurrent(session.accessToken)) return ProgressSyncResult.RETRY
            val server =
                when (
                    val result =
                        audiobookRepository.fetchProgress(session.baseUrl, session.accessToken, pending.audiobookId)
                ) {
                    is DomainResult.Success -> result.data
                    is DomainResult.Failure -> return result.error.toSyncResult()
                }
            if (server != null && !ProgressMerge.isDeviceNewer(pending.progress, server)) {
                accountDataLock.withLock {
                    // a save made since owns the book now; the server's older place must not undo it
                    if (pendingProgressStore.remove(pending)) {
                        audiobookRepository.recordListeningProgress(
                            libraryId = pending.libraryId,
                            audiobookId = pending.audiobookId,
                            positionSeconds = server.currentTimeSeconds,
                            isFinished = server.isFinished,
                        )
                        pulledProgressEvents.publish(PulledProgress(pending.audiobookId, server))
                    }
                }
                return ProgressSyncResult.DONE
            }
            // Audiobookshelf puts a finished book back at its start when it's un-finished, dropping the
            // position sent with it: a first send un-finishes it, so the second one's place sticks.
            if (server?.isFinished == true && !pending.progress.isFinished &&
                pending.progress.currentTimeSeconds > 0.0
            ) {
                send(session, pending)?.let { return it }
            }
            return send(session, pending) ?: ProgressSyncResult.DONE.also { pendingProgressStore.remove(pending) }
        }

        /** Sends [pending]: null once the server has it, else what the sync comes to. */
        private suspend fun send(
            session: LoginSession,
            pending: PendingProgress,
        ): ProgressSyncResult? =
            when (
                val result =
                    audiobookRepository.saveProgress(
                        session.baseUrl,
                        session.accessToken,
                        pending.audiobookId,
                        pending.progress,
                    )
            ) {
                is DomainResult.Success -> {
                    null
                }

                is DomainResult.Failure -> {
                    if (result.error == CatalogError.NOT_FOUND) {
                        // turned down for good (gone, or no longer the user's): neither queued nor shelved
                        accountDataLock.withLock {
                            if (pendingProgressStore.remove(pending)) {
                                audiobookRepository.dropFromContinueListening(pending.audiobookId)
                            }
                        }
                        ProgressSyncResult.DONE
                    } else {
                        result.error.toSyncResult()
                    }
                }
            }

        /**
         * A 401 is the session's end only once it's really gone: the authenticator leaves one in
         * place when the refresh itself failed for now, and then the queue tries again.
         */
        private suspend fun CatalogError.toSyncResult(): ProgressSyncResult =
            when {
                this != CatalogError.AUTH -> ProgressSyncResult.RETRY
                getValidSessionUseCase() != null -> ProgressSyncResult.RETRY
                else -> ProgressSyncResult.SIGNED_OUT
            }
    }
