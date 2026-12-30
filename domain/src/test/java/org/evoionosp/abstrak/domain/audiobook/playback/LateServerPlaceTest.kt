package org.evoionosp.abstrak.domain.audiobook.playback
import org.evoionosp.abstrak.domain.audiobook.model.PlaybackProgress
import org.junit.Assert.assertEquals
import org.junit.Test

class LateServerPlaceTest {
    private val startedFrom = place(1_000.0, updatedAt = 100L)

    @Test
    fun `paused, the book moves to a newer place`() {
        assertEquals(LateServerPlace.Move(2_000.0), late(place(2_000.0, 200L), isPlaying = false))
        assertEquals(LateServerPlace.Move(500.0), late(place(500.0, 200L), isPlaying = false))
    }

    @Test
    fun `playing, the book jumps to a newer place ahead of it`() {
        assertEquals(LateServerPlace.JumpAhead(2_000.0), late(place(2_000.0, 200L), hereSeconds = 1_010.0))
    }

    @Test
    fun `playing, a newer place behind it is only offered`() {
        assertEquals(LateServerPlace.OfferBehind(500.0), late(place(500.0, 200L), hereSeconds = 1_010.0))
    }

    @Test
    fun `a newer place from another device counts after the device's own saves too`() {
        val saved = listOf(place(1_015.25, 300L), place(1_030.5, 400L))
        assertEquals(LateServerPlace.JumpAhead(2_000.0), late(place(2_000.0, 200L), saved, hereSeconds = 1_035.0))
        assertEquals(LateServerPlace.OfferBehind(500.0), late(place(500.0, 200L), saved, hereSeconds = 1_035.0))
    }

    @Test
    fun `the device's own save coming back leaves it where it is, by its lastUpdate or by its position`() {
        val saved = listOf(place(1_015.25, 300L), place(1_030.5, 400L))
        // as sent
        assertEquals(LateServerPlace.Ignore, late(place(1_015.25, 300L), saved, hereSeconds = 1_035.0))
        // the book's first record, or a read before the server wrote the lastUpdate: the server's own time
        assertEquals(LateServerPlace.Ignore, late(place(1_030.5, 450L), saved, hereSeconds = 1_035.0))
    }

    @Test
    fun `a tie with the record it started from is the device's own, and leaves it where it is`() {
        assertEquals(LateServerPlace.Ignore, late(place(1_000.0, 100L), hereSeconds = 1_010.0))
        assertEquals(LateServerPlace.Ignore, late(place(2_000.0, 100L), isPlaying = false))
    }

    @Test
    fun `an older record, none, a finished book or the same place leave it where it is`() {
        assertEquals(LateServerPlace.Ignore, late(place(2_000.0, 99L)))
        assertEquals(LateServerPlace.Ignore, late(null))
        val finished = PlaybackProgress(3_000.0, 3_000.0, isFinished = true, lastUpdateMillis = 200L)
        assertEquals(LateServerPlace.Ignore, late(finished))
        assertEquals(LateServerPlace.Ignore, late(place(1_000.5, 200L)))
    }

    private fun late(
        server: PlaybackProgress?,
        savedSinceStart: List<PlaybackProgress> = emptyList(),
        isPlaying: Boolean = true,
        hereSeconds: Double = 1_000.0,
    ) = LateServerPlace.of(startedFrom, server, savedSinceStart, isPlaying, hereSeconds)

    private fun place(
        seconds: Double,
        updatedAt: Long,
    ) = PlaybackProgress(seconds, 3_000.0, isFinished = false, lastUpdateMillis = updatedAt)
}
