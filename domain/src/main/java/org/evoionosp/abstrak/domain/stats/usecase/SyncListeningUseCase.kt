package org.evoionosp.abstrak.domain.stats.usecase

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import org.evoionosp.abstrak.domain.audiobook.repository.AudiobookRepository
import org.evoionosp.abstrak.domain.audiobook.repository.PendingProgressStore
import org.evoionosp.abstrak.domain.library.model.CatalogError
import org.evoionosp.abstrak.domain.library.model.DomainResult
import org.evoionosp.abstrak.domain.session.LoginSession
import org.evoionosp.abstrak.domain.session.usecase.GetValidSessionUseCase
import org.evoionosp.abstrak.domain.stats.model.ListeningSession
import org.evoionosp.abstrak.domain.stats.repository.ListeningSessionStore
import org.evoionosp.abstrak.domain.stats.repository.ListeningStatsRepository
import org.evoionosp.abstrak.domain.stats.sync.ListeningSyncScheduler
import org.evoionosp.abstrak.domain.stats.sync.PendingListeningFlusher
import org.evoionosp.abstrak.domain.time.WallClock

enum class ListeningSyncResult {
    DONE,
    RETRY,
    SIGNED_OUT,
}

/**
 * Sends the sessions that have ended, a book at a time, each dated before the server's place of its book so it never
 * moves the book. One whose book still has a place queued here waits until the server has that place.
 */
@Singleton
class SyncListeningUseCase
    @Inject
    constructor(
        private val recordListening: RecordListeningUseCase,
        private val repository: ListeningStatsRepository,
        private val audiobookRepository: AudiobookRepository,
        private val pendingProgressStore: PendingProgressStore,
        private val getValidSession: GetValidSessionUseCase,
        private val clock: WallClock,
    ) {
        private val mutex = Mutex()

        /** [endCurrent] sends the session going on too: the user is signing out. */
        suspend operator fun invoke(endCurrent: Boolean = false): ListeningSyncResult =
            mutex.withLock {
                if (recordListening.ended(clock.nowMillis(), endCurrent).isEmpty()) return ListeningSyncResult.DONE
                val session = getValidSession() ?: return ListeningSyncResult.SIGNED_OUT
                // read again with the session in hand: a sign-in since has listening of its own
                val byBook = recordListening.ended(clock.nowMillis()).groupBy { it.audiobookId }
                var waits = false
                for ((audiobookId, sessions) in byBook) {
                    if (pendingProgressStore.get(audiobookId) != null) {
                        waits = true
                    } else {
                        send(session, audiobookId, sessions)?.let { error -> return error.toSyncResult() }
                    }
                }
                if (waits) ListeningSyncResult.RETRY else ListeningSyncResult.DONE
            }

        /** Null once the server has [sessions], else what went wrong. */
        private suspend fun send(
            signIn: LoginSession,
            audiobookId: String,
            sessions: List<ListeningSession>,
        ): CatalogError? {
            val place =
                when (
                    val read = audiobookRepository.fetchProgress(signIn.baseUrl, signIn.accessToken, audiobookId)
                ) {
                    is DomainResult.Success -> read.data
                    is DomainResult.Failure -> return read.error
                }
            val harmless =
                sessions.map { if (place == null) it.withoutPlace() else it.datedBefore(place.lastUpdateMillis) }
            for (batch in harmless.chunked(BATCH)) {
                val sent = repository.sendSessions(signIn.baseUrl, signIn.accessToken, batch)
                if (sent is DomainResult.Failure) return sent.error
            }
            return null
        }

        /** A 401 means signed out only once the session is gone: a refresh that failed for now leaves it in place. */
        private suspend fun CatalogError.toSyncResult(): ListeningSyncResult =
            if (this == CatalogError.AUTH && getValidSession() == null) {
                ListeningSyncResult.SIGNED_OUT
            } else {
                ListeningSyncResult.RETRY
            }

        private companion object {
            const val BATCH = 50
        }
    }

class SchedulePendingListeningSyncUseCase
    @Inject
    constructor(
        private val store: ListeningSessionStore,
        private val scheduler: ListeningSyncScheduler,
    ) {
        /** Schedules sending the listening kept on the device, if any; [immediately] skips a retry's backoff. */
        suspend operator fun invoke(immediately: Boolean = false) {
            if (store.getAll().isEmpty()) return
            if (immediately) scheduler.scheduleNow() else scheduler.schedule()
        }
    }

/** Gives the listening still waiting a few seconds to reach the server before signing out wipes it. */
class SendPendingListeningBeforeSignOut
    @Inject
    constructor(
        private val syncListening: SyncListeningUseCase,
    ) : PendingListeningFlusher {
        override suspend fun flush() {
            withTimeoutOrNull(FLUSH_TIMEOUT_MILLIS) { syncListening(endCurrent = true) }
        }

        private companion object {
            const val FLUSH_TIMEOUT_MILLIS = 5_000L
        }
    }
