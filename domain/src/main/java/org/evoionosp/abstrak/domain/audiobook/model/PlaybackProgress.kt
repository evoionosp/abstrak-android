package org.evoionosp.abstrak.domain.audiobook.model

data class PlaybackProgress(
    val currentTimeSeconds: Double,
    val durationSeconds: Double?,
    val isFinished: Boolean,
    /** When this position was recorded (epoch ms), as Audiobookshelf's lastUpdate; zero means unknown. */
    val lastUpdateMillis: Long = 0L,
    /** When the book was finished, in Unix epoch milliseconds, as the server keeps it; null if it isn't, or unknown. */
    val finishedAtMillis: Long? = null,
) {
    val resumeSeconds: Double?
        get() = currentTimeSeconds.takeIf { !isFinished && it > 0 }
}
