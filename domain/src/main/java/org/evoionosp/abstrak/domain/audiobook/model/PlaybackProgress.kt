package org.evoionosp.abstrak.domain.audiobook.model

data class PlaybackProgress(
    val currentTimeSeconds: Double,
    val durationSeconds: Double?,
    val isFinished: Boolean,
    /**
     * When this position was recorded, in Unix epoch milliseconds, matching Audiobookshelf media
     * progress lastUpdate: the device's clock for a save made here (which is sent as lastUpdate),
     * the server's lastUpdate for progress fetched from it. Zero means unknown.
     */
    val lastUpdateMillis: Long = 0L,
    /** When the book was finished, in Unix epoch milliseconds, as the server keeps it; null if it isn't, or unknown. */
    val finishedAtMillis: Long? = null,
) {
    val resumeSeconds: Double?
        get() = currentTimeSeconds.takeIf { !isFinished && it > 0 }
}
