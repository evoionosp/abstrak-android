package org.evoionosp.abstrak.domain.audiobook.usecase
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import org.evoionosp.abstrak.domain.audiobook.model.Audiobook
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookDetail
import org.evoionosp.abstrak.domain.audiobook.model.PlaybackProgress
import org.evoionosp.abstrak.domain.audiobook.playback.ProgressMerge
import org.evoionosp.abstrak.domain.audiobook.repository.AudiobookRepository
import org.evoionosp.abstrak.domain.audiobook.repository.LastBookStore
import org.evoionosp.abstrak.domain.session.SessionStore

/** The last book as it comes back, paused where the device last had it. */
data class RestoredBook(
    val audiobook: Audiobook,
    /** Its chapters and tracks as the device keeps them; null when it has none. */
    val detail: AudiobookDetail?,
    val positionSeconds: Double,
    /** When that place was recorded (its lastUpdate), so a newer one from the server can replace it. */
    val placeUpdatedAtMillis: Long,
) {
    /** The device knows its tracks, so it can start without asking the server for them. */
    val canStartAtOnce: Boolean get() = !detail?.tracks.isNullOrEmpty()
}

/**
 * The signed-in account's last book, from what's on the device alone: never the network. Null when there's none to
 * bring back: no one is signed in, it's another account's, it's finished, or it's gone from the catalog. Another
 * account's book and a book gone are forgotten. A new sign-in to the same account keeps it, as the account's other
 * data on the device.
 */
class RestoreLastBookUseCase
    @Inject
    constructor(
        private val lastBookStore: LastBookStore,
        private val sessionStore: SessionStore,
        private val audiobookRepository: AudiobookRepository,
    ) {
        /** [placeOnDevice] reads the shown place after the device reads, so a seek waiting to be written counts. */
        suspend operator fun invoke(
            placeOnDevice: (audiobookId: String) -> PlaybackProgress? = { null },
        ): RestoredBook? {
            val last = lastBookStore.get() ?: return null
            val session = sessionStore.session.first() ?: return null
            if (last.accountKey != session.accountKey) {
                lastBookStore.forget(last.audiobookId)
                return null
            }
            val audiobook =
                audiobookRepository.observeAudiobook(last.libraryId, last.audiobookId).first() ?: run {
                    lastBookStore.forget(last.audiobookId)
                    return null
                }
            val detail = audiobookRepository.observeAudiobookDetail(last.libraryId, last.audiobookId).first()
            // read progress last: another device can finish the book while its details are read
            val recorded = audiobookRepository.observeProgress(last.audiobookId).first()
            val remembered = ProgressMerge.newest(last.place, placeOnDevice(last.audiobookId)) ?: last.place
            val place = recorded?.takeUnless { ProgressMerge.isDeviceNewer(remembered, it) } ?: remembered
            if (place.isFinished) return null
            return RestoredBook(
                audiobook = audiobook,
                detail = detail,
                positionSeconds = place.currentTimeSeconds.coerceAtLeast(0.0),
                placeUpdatedAtMillis = place.lastUpdateMillis,
            )
        }

        /** The device's record of [book] as it changes; a refresh can bring a newer place from another device. */
        fun observeShelfPlace(book: RestoredBook): Flow<PlaybackProgress> =
            audiobookRepository.observeProgress(book.audiobook.id).filterNotNull()

        /** Returns once [book] has left the catalog (a sync removed it, or its library), having forgotten it. */
        suspend fun awaitGone(book: RestoredBook) {
            audiobookRepository.observeAudiobook(book.audiobook.libraryId, book.audiobook.id).first { it == null }
            lastBookStore.forget(book.audiobook.id)
        }
    }
