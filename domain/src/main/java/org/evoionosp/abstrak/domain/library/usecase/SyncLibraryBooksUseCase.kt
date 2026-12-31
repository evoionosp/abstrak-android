package org.evoionosp.abstrak.domain.library.usecase
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.evoionosp.abstrak.domain.audiobook.repository.AudiobookRepository
import org.evoionosp.abstrak.domain.library.model.DomainResult
import org.evoionosp.abstrak.domain.library.sync.LibrarySyncPolicy
import org.evoionosp.abstrak.domain.server.AskedByUser
import org.evoionosp.abstrak.domain.server.ServerReachability
import org.evoionosp.abstrak.domain.server.SingleFlight
import org.evoionosp.abstrak.domain.time.WallClock

/**
 * The one way a library's books sync from the server, a library's first sync included. Syncs run one at a time, and
 * a library's sync on its way is joined, forced or not: triggers firing together, or a pull to refresh during an
 * automatic sync, sync a library once. A user waiting while the server is out of reach gets a short try of their own.
 * Whether it's due is checked once its turn comes.
 */
@Singleton
class SyncLibraryBooksUseCase
    @Inject
    constructor(
        private val audiobookRepository: AudiobookRepository,
        private val reachability: ServerReachability = ServerReachability { false },
        private val clock: WallClock,
    ) {
        private val turn = Mutex()
        private val syncs = SingleFlight<Pair<String, String>, DomainResult<Unit>?>()

        /** Refreshes [libraryId]'s books when due by [LibrarySyncPolicy] or [force]d; null when not due. */
        suspend operator fun invoke(
            baseUrl: String,
            accessToken: String,
            libraryId: String,
            force: Boolean,
        ): DomainResult<Unit>? {
            if (AskedByUser.needsShortTry(reachability)) return syncWhenDue(baseUrl, accessToken, libraryId, force)
            val key = libraryId to accessToken
            val joined = syncs.run(key) { turn.withLock { syncWhenDue(baseUrl, accessToken, libraryId, force) } }
            if (!force || joined != null) return joined
            // the sync joined found the library not due: a forced one still syncs it
            return syncs.run(key) { turn.withLock { syncWhenDue(baseUrl, accessToken, libraryId, force = true) } }
        }

        suspend fun isDue(libraryId: String): Boolean {
            val status = audiobookRepository.observeLibrarySyncStatus(libraryId).first()
            return LibrarySyncPolicy.isDue(status.lastSyncedAtMillis, clock.nowMillis())
        }

        private suspend fun syncWhenDue(
            baseUrl: String,
            accessToken: String,
            libraryId: String,
            force: Boolean,
        ): DomainResult<Unit>? {
            if (!force && !isDue(libraryId)) return null
            return audiobookRepository.refreshAudiobooks(baseUrl, accessToken, libraryId)
        }
    }
