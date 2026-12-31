package org.evoionosp.abstrak.domain.audiobook.usecase
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.evoionosp.abstrak.domain.audiobook.model.PendingProgress
import org.evoionosp.abstrak.domain.audiobook.playback.ProgressMerge
import org.evoionosp.abstrak.domain.audiobook.repository.LastBookStore
import org.evoionosp.abstrak.domain.audiobook.repository.PendingProgressStore
import org.evoionosp.abstrak.domain.audiobook.repository.ProgressRepository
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

/** What came of sending a queued save to the server. */
internal sealed interface ProgressDelivery {
    data object Sent : ProgressDelivery

    /** For good: the book is gone from the server, or no longer the user's. */
    data object TurnedDown : ProgressDelivery

    /** Another sign-in owns the queue now: the save stays in it, for that one's own run. */
    data object NotOwned : ProgressDelivery

    data class Failed(
        val error: CatalogError,
    ) : ProgressDelivery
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
        private val progressRepository: ProgressRepository,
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
                        progressRepository.fetchProgress(session.baseUrl, session.accessToken, pending.audiobookId)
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
            val delivery =
                deliver(session.baseUrl, session.accessToken, pending, unfinishFirst = server?.isFinished == true)
            return when (delivery) {
                ProgressDelivery.Sent, ProgressDelivery.TurnedDown -> ProgressSyncResult.DONE
                ProgressDelivery.NotOwned -> ProgressSyncResult.RETRY
                is ProgressDelivery.Failed -> delivery.error.toSyncResult()
            }
        }

        /**
         * Sends [pending], and settles its row by the answer; called under the delivery lock ([delivering]).
         * [unfinishFirst]: the server has the book finished, and Audiobookshelf drops a place sent with an un-finish.
         * So one send un-finishes and a second sets the place, and only that one settles the row.
         */
        internal suspend fun deliver(
            baseUrl: String,
            accessToken: String,
            pending: PendingProgress,
            unfinishFirst: Boolean,
        ): ProgressDelivery {
            val place = pending.progress
            val needsUnfinish = unfinishFirst && !place.isFinished && place.currentTimeSeconds > 0.0
            for (step in if (needsUnfinish) listOf(place.asUnfinish(), place) else listOf(place)) {
                if (!sessionOwnership.isCurrent(accessToken)) return ProgressDelivery.NotOwned
                val sent = progressRepository.saveProgress(baseUrl, accessToken, pending.audiobookId, step)
                if (sent is DomainResult.Failure) {
                    if (sent.error != CatalogError.NOT_FOUND) return ProgressDelivery.Failed(sent.error)
                    return settle(accessToken, pending, ProgressDelivery.TurnedDown)
                }
            }
            return settle(accessToken, pending, ProgressDelivery.Sent)
        }

        /** The row goes, unless a save made since replaced it; turned down, the device's record goes with it. */
        private suspend fun settle(
            accessToken: String,
            pending: PendingProgress,
            delivery: ProgressDelivery,
        ): ProgressDelivery =
            accountDataLock.withLock {
                if (!sessionOwnership.isCurrent(accessToken)) return@withLock ProgressDelivery.NotOwned
                val removed = pendingProgressStore.remove(pending)
                if (removed && delivery == ProgressDelivery.TurnedDown) {
                    progressRepository.dropProgress(pending.audiobookId)
                }
                delivery
            }

        /** A 401 means signed out only once the session is gone: a refresh that failed for now leaves it in place. */
        private suspend fun CatalogError.toSyncResult(): ProgressSyncResult =
            when {
                this != CatalogError.AUTH -> ProgressSyncResult.RETRY
                getValidSessionUseCase() != null -> ProgressSyncResult.RETRY
                else -> ProgressSyncResult.SIGNED_OUT
            }
    }
