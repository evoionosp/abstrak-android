package org.evoionosp.abstrak.domain.audiobook.usecase
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.evoionosp.abstrak.domain.audiobook.model.PendingProgress
import org.evoionosp.abstrak.domain.audiobook.playback.ProgressMerge
import org.evoionosp.abstrak.domain.audiobook.repository.AudiobookRepository
import org.evoionosp.abstrak.domain.audiobook.repository.LastBookStore
import org.evoionosp.abstrak.domain.audiobook.repository.PendingProgressStore
import org.evoionosp.abstrak.domain.audiobook.sync.ProgressSendGate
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
 * Sends each book's queued save if it's newer than the server's; otherwise the server's place replaces it here.
 * The queue is read once the session is in hand, and each row again under the delivery lock ([delivering]).
 */
@Singleton
class SyncPendingProgressUseCase
    @Inject
    constructor(
        private val pendingProgressStore: PendingProgressStore,
        private val audiobookRepository: AudiobookRepository,
        private val getValidSessionUseCase: GetValidSessionUseCase,
        private val sessionOwnership: SessionOwnership,
        private val accountDataLock: AccountDataLock,
        private val lastBookStore: LastBookStore,
        private val sendGate: ProgressSendGate,
    ) {
        private val mutex = Mutex()

        /** Held while one book's progress is on its way to the server, by the queue or a fresh save. */
        private val deliveryLock = Mutex()

        suspend operator fun invoke(audiobookId: String? = null): ProgressSyncResult =
            mutex.withLock {
                // nothing queued: done, without waking the session up
                if (queued(audiobookId).isEmpty()) return@withLock ProgressSyncResult.DONE
                // the server out of reach, and its minute's try made: the queue waits
                if (!sendGate.mayTry()) return@withLock ProgressSyncResult.RETRY
                val session = getValidSessionUseCase() ?: return@withLock ProgressSyncResult.SIGNED_OUT
                for (book in queued(audiobookId).map { it.audiobookId }) {
                    val result = deliveryLock.withLock { sync(session, book) }
                    if (result != ProgressSyncResult.DONE) return@withLock result
                }
                if (queued(audiobookId).isEmpty()) ProgressSyncResult.DONE else ProgressSyncResult.RETRY
            }

        /** Holds the delivery lock around a fresh save's queue-and-send, so the queue can't send that row again. */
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
            // Read again under the delivery lock: a fresh save may have sent the row or queued a newer one.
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
            // the fetch kept the server's newer record as the device's
            if (server != null && !ProgressMerge.isDeviceNewer(pending.progress, server)) {
                val owned =
                    accountDataLock.withLock {
                        if (!sessionOwnership.isCurrent(session.accessToken)) return@withLock false
                        // a save made since owns the book now; the server's older place must not undo it
                        if (pendingProgressStore.remove(pending)) lastBookStore.recordPlace(pending.audiobookId, server)
                        true
                    }
                return if (owned) ProgressSyncResult.DONE else ProgressSyncResult.RETRY
            }
            // Audiobookshelf drops the place sent with an un-finish: one send un-finishes, a second sets the place.
            if (server?.isFinished == true && !pending.progress.isFinished &&
                pending.progress.currentTimeSeconds > 0.0
            ) {
                send(session, pending, unfinishFirst = true)?.let { return it }
            }
            return send(session, pending) ?: accountDataLock.withLock {
                if (!sessionOwnership.isCurrent(session.accessToken)) return@withLock ProgressSyncResult.RETRY
                pendingProgressStore.remove(pending)
                ProgressSyncResult.DONE
            }
        }

        /** Sends [pending]: null once the server has it, else what the sync comes to. */
        private suspend fun send(
            session: LoginSession,
            pending: PendingProgress,
            unfinishFirst: Boolean = false,
        ): ProgressSyncResult? {
            if (!sessionOwnership.isCurrent(session.accessToken)) return ProgressSyncResult.RETRY
            return when (
                val result =
                    audiobookRepository.saveProgress(
                        session.baseUrl,
                        session.accessToken,
                        pending.audiobookId,
                        if (unfinishFirst) {
                            pending.progress.copy(
                                lastUpdateMillis =
                                    pending.progress.lastUpdateMillis - 1L,
                            )
                        } else {
                            pending.progress
                        },
                    )
            ) {
                is DomainResult.Success -> {
                    null
                }

                is DomainResult.Failure -> {
                    if (result.error == CatalogError.NOT_FOUND) {
                        // turned down for good (gone, or no longer the user's): neither queued nor recorded
                        accountDataLock.withLock {
                            if (!sessionOwnership.isCurrent(
                                    session.accessToken,
                                )
                            ) {
                                return@withLock ProgressSyncResult.RETRY
                            }
                            if (pendingProgressStore.remove(pending)) {
                                audiobookRepository.dropProgress(pending.audiobookId)
                            }
                            ProgressSyncResult.DONE
                        }
                    } else {
                        result.error.toSyncResult()
                    }
                }
            }
        }

        /** A 401 means signed out only once the session is gone: a refresh that failed for now leaves it in place. */
        private suspend fun CatalogError.toSyncResult(): ProgressSyncResult =
            when {
                this != CatalogError.AUTH -> ProgressSyncResult.RETRY
                getValidSessionUseCase() != null -> ProgressSyncResult.RETRY
                else -> ProgressSyncResult.SIGNED_OUT
            }
    }
