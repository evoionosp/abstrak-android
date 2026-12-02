package org.evoionosp.abstrak.domain.audiobook.playback
import kotlin.math.abs
import org.evoionosp.abstrak.domain.audiobook.model.PlaybackProgress

/**
 * What the server's place does to a book that started from the device's before the server answered. Only a record
 * newer than the one the book started from counts, by its own lastUpdate as [ProgressMerge] compares them; a tie is
 * the device's own record. An older one, a finished one, one at the same place, and one of the device's own saves
 * coming back leave the book where it is.
 */
sealed interface LateServerPlace {
    data object Ignore : LateServerPlace

    /** Paused: the book moves there. */
    data class Move(
        val seconds: Double,
    ) : LateServerPlace

    /** Playing, and the server's place is ahead: the book jumps there. */
    data class JumpAhead(
        val seconds: Double,
    ) : LateServerPlace

    /** Playing, and the server's place is behind: the book stays, and going back there is offered. */
    data class OfferBehind(
        val seconds: Double,
    ) : LateServerPlace

    companion object {
        private const val SAME_PLACE_SECONDS = 1.0

        /** How close a record's position is to a save's for it to be that save. */
        private const val SAME_SAVE_SECONDS = 0.001

        /** [savedSinceStart] are the places the device saved since the book started, as it sent them. */
        fun of(
            startedFrom: PlaybackProgress,
            server: PlaybackProgress?,
            savedSinceStart: List<PlaybackProgress>,
            isPlaying: Boolean,
            hereSeconds: Double,
        ): LateServerPlace {
            if (server == null || server.lastUpdateMillis <= startedFrom.lastUpdateMillis) return Ignore
            if (savedSinceStart.any { it.isSentAs(server) }) return Ignore
            val seconds = server.resumeSeconds ?: return Ignore
            return when {
                abs(seconds - hereSeconds) < SAME_PLACE_SECONDS -> Ignore
                !isPlaying -> Move(seconds)
                seconds > hereSeconds -> JumpAhead(seconds)
                else -> OfferBehind(seconds)
            }
        }

        /**
         * Whether [record] is this save as Audiobookshelf keeps it: with the lastUpdate it was sent with, or with its
         * position and the server's own time, as a book's first record and a read in the moment before the server
         * writes the lastUpdate have it.
         */
        private fun PlaybackProgress.isSentAs(record: PlaybackProgress): Boolean =
            record.lastUpdateMillis == lastUpdateMillis ||
                abs(record.currentTimeSeconds - currentTimeSeconds) < SAME_SAVE_SECONDS
    }
}
