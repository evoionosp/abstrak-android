package org.evoionosp.abstrak.playback

import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackStateTest {
    @Test
    fun `the player does one thing at a time, and nothing to begin with`() {
        val told =
            PlaybackStatus.entries.associateWith { status ->
                with(PlaybackState(status = status)) { listOf(isRestored, isPreparing, isBuffering, isPlaying) }
            }
        assertEquals(
            mapOf(
                PlaybackStatus.RESTORED to listOf(true, false, false, false),
                PlaybackStatus.PREPARING to listOf(false, true, false, false),
                PlaybackStatus.BUFFERING to listOf(false, false, true, false),
                PlaybackStatus.PLAYING to listOf(false, false, false, true),
                PlaybackStatus.PAUSED to listOf(false, false, false, false),
            ),
            told,
        )
        assertEquals(PlaybackStatus.PAUSED, PlaybackState().status)
    }
}
