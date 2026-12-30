package org.evoionosp.abstrak.playback

import org.evoionosp.abstrak.domain.audiobook.playback.ProgressSyncPolicy
import org.evoionosp.abstrak.domain.stats.model.Heard

/** Adds up how long the loaded book is heard, and says when that is due to be recorded: once a save's interval. */
internal class ListeningMeter(
    private val accountKey: String,
    private val libraryId: String,
    private val audiobookId: String,
) {
    private var millis = 0.0
    private var fromSeconds = 0.0
    private var toSeconds = 0.0
    private var atMillis = 0L
    private var isGoingOn = false

    /** The book played from [fromSeconds] to [toSeconds] at [speed]: time spent, so half as long at double speed. */
    fun heard(
        fromSeconds: Double,
        toSeconds: Double,
        speed: Float,
        atMillis: Long,
    ) {
        if (speed <= 0f) return
        if (millis < 1.0) this.fromSeconds = fromSeconds
        millis += (toSeconds - fromSeconds) / speed * 1_000
        this.toSeconds = toSeconds
        this.atMillis = atMillis
        isGoingOn = true
    }

    /** What to record now, if anything: the interval is full, or the book has just stopped playing. */
    fun due(isPlaying: Boolean): Heard? =
        when {
            !isGoingOn -> null
            !isPlaying -> take(Heard.Then.PAUSED).also { isGoingOn = false }
            millis >= ProgressSyncPolicy.INTERVAL_SECONDS * 1_000 -> take(Heard.Then.PLAYING)
            else -> null
        }

    /** The last of it: the book leaves the player. */
    fun end(): Heard = take(Heard.Then.ENDED)

    private fun take(then: Heard.Then): Heard {
        val heard = Heard(accountKey, libraryId, audiobookId, millis.toLong(), fromSeconds, toSeconds, atMillis, then)
        // what's under a millisecond counts next time
        millis -= heard.millis
        fromSeconds = toSeconds
        return heard
    }
}
