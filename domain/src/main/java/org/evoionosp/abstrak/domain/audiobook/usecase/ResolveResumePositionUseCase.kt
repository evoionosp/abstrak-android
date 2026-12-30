package org.evoionosp.abstrak.domain.audiobook.usecase
import javax.inject.Inject
import kotlinx.coroutines.flow.first
import org.evoionosp.abstrak.domain.audiobook.model.Audiobook
import org.evoionosp.abstrak.domain.audiobook.model.PlaybackProgress
import org.evoionosp.abstrak.domain.audiobook.playback.ProgressMerge
import org.evoionosp.abstrak.domain.audiobook.repository.AudiobookRepository
import org.evoionosp.abstrak.domain.audiobook.repository.PendingProgressStore
import org.evoionosp.abstrak.domain.library.model.DomainResult
import org.evoionosp.abstrak.domain.server.ServerReachability

/**
 * Where a book resumes. The device's own record is at hand at once ([onDevice]). The server's ([fromServer]) can be
 * newer, when another device listened since: it wins by [ProgressMerge]'s rule when it comes within
 * [serverWaitMillis], and Play never waits for it longer.
 */
class ResolveResumePositionUseCase
    @Inject
    constructor(
        private val audiobookRepository: AudiobookRepository,
        private val pendingProgressStore: PendingProgressStore,
        private val serverReachability: ServerReachability,
    ) {
        /** How long Play waits for the server's place: [SERVER_WAIT_MILLIS], and not at all while it's out of reach. */
        fun serverWaitMillis(): Long = if (serverReachability.isUnreachable()) 0L else SERVER_WAIT_MILLIS

        /**
         * The device's latest record of where [audiobook] is, from what it keeps alone, never the network: the newer
         * of its queued save and its progress record, else the catalog's, undated.
         */
        suspend fun onDevice(audiobook: Audiobook): PlaybackProgress {
            val queued = pendingProgressStore.get(audiobook.id)?.progress
            val recorded = audiobookRepository.observeProgress(audiobook.id).first()
            return ProgressMerge.newest(queued, recorded)
                ?: PlaybackProgress(
                    currentTimeSeconds = audiobook.progressSeconds ?: 0.0,
                    durationSeconds = audiobook.durationInSeconds?.toDouble(),
                    isFinished = false,
                )
        }

        /** The server's record of the book; null when it has none, or can't be asked now. */
        suspend fun fromServer(
            baseUrl: String,
            accessToken: String,
            audiobookId: String,
        ): PlaybackProgress? =
            when (val result = audiobookRepository.fetchProgress(baseUrl, accessToken, audiobookId)) {
                is DomainResult.Success -> result.data
                is DomainResult.Failure -> null
            }

        companion object {
            /** How long Play waits for the server's place before it starts from the device's. */
            const val SERVER_WAIT_MILLIS = 1_500L

            /** A pause longer than this leaves time to listen elsewhere: Play asks the server first, as a load does. */
            const val LONG_PAUSE_MILLIS = 60_000L

            /** Where a book at [place] starts: there, or at its start when it's finished or never started. */
            fun startSeconds(place: PlaybackProgress): Double = place.resumeSeconds ?: 0.0
        }
    }
