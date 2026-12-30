package org.evoionosp.abstrak.domain.stats.model

import java.time.LocalDate
import org.evoionosp.abstrak.domain.audiobook.playback.ProgressSyncPolicy

/** One stretch of listening to a book on one day, on this device. */
data class ListeningSession(
    /** The server keeps one session per id, so one sent twice counts once. */
    val id: String,
    val libraryId: String,
    val audiobookId: String,
    /** The day it counts for, where the device was. */
    val date: LocalDate,
    val startedAtMillis: Long,
    val updatedAtMillis: Long,
    val startSeconds: Double,
    val currentSeconds: Double,
    /** Time spent listening, whatever the speed. */
    val listenedMillis: Long,
) {
    /** Shorter ones are dropped, as the book's place isn't saved for them either. */
    internal val counts: Boolean get() = listenedMillis >= LEAST_MILLIS

    /**
     * Dated before the server's place of the book, [placeUpdatedAtMillis]: Audiobookshelf moves the book to a session's place, and
     * un-finishes it, unless its own is newer.
     */
    internal fun datedBefore(placeUpdatedAtMillis: Long): ListeningSession =
        copy(updatedAtMillis = minOf(updatedAtMillis, placeUpdatedAtMillis - 1L))

    /** For a book the server has no place of: its place was removed there, and a session's would bring it back. */
    internal fun withoutPlace(): ListeningSession = copy(currentSeconds = 0.0)

    private companion object {
        const val LEAST_MILLIS = ProgressSyncPolicy.INTERVAL_SECONDS * 1000L
    }
}

/** What was heard of a book since the last time it was recorded. */
data class Heard(
    /** Whose listening it is: it's dropped once the device's data is another account's. */
    val accountKey: String,
    val libraryId: String,
    val audiobookId: String,
    val millis: Long,
    val fromSeconds: Double,
    val toSeconds: Double,
    val atMillis: Long,
    val then: Then,
) {
    enum class Then {
        PLAYING,
        PAUSED,

        /** The book left the player. */
        ENDED,
    }
}
