package org.evoionosp.abstrak.playback
import org.evoionosp.abstrak.domain.audiobook.model.Audiobook

data class PlaybackState(
    val audiobook: Audiobook? = null,
    /** [audiobook] is the last book, brought back paused where it was left: nothing is loaded for it until it plays. */
    val isRestored: Boolean = false,
    val isPlaying: Boolean = false,
    val isPreparing: Boolean = false,
    val isBuffering: Boolean = false,
    val currentPositionMs: Long = 0,
    val durationMs: Long = 0,
    val playbackSpeed: Float = 1.0f,
    val currentBookPositionSeconds: Double = 0.0,
    /**
     * When the place shown is from, on the clock of the saves' lastUpdate: a record of the book dated after it, as
     * when it was finished on another device, is newer than the player's place.
     */
    val placeUpdatedAtMillis: Long = 0L,
    val sleepTimer: SleepTimerState = SleepTimerState.Off,
    val sleepRemainingMs: Long? = null,
)
