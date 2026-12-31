package org.evoionosp.abstrak.playback

import org.evoionosp.abstrak.domain.audiobook.model.Audiobook

data class PlaybackState(
    /** The book shown; null with none, and then nothing plays. */
    val audiobook: Audiobook? = null,
    val status: PlaybackStatus = PlaybackStatus.PAUSED,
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
) {
    val isRestored: Boolean get() = status == PlaybackStatus.RESTORED
    val isPreparing: Boolean get() = status == PlaybackStatus.PREPARING
    val isBuffering: Boolean get() = status == PlaybackStatus.BUFFERING
    val isPlaying: Boolean get() = status == PlaybackStatus.PLAYING
}

/** What goes on with the book shown, one thing at a time. */
enum class PlaybackStatus {
    /** The last book, brought back paused where it was left: nothing is loaded for it until it plays. */
    RESTORED,

    /** On its way into the player, which may still hold the last one. */
    PREPARING,

    /** Asked to play, and waiting for its audio, or for the server's place after a long pause. */
    BUFFERING,
    PLAYING,
    PAUSED,
}
