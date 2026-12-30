package org.evoionosp.abstrak.playback

import org.evoionosp.abstrak.domain.stats.model.Heard
import org.evoionosp.abstrak.domain.stats.model.Heard.Then
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ListeningMeterTest {
    private val meter = ListeningMeter("account", "lib-1", "book-1")
    private var nowMillis = 0L
    private var place = 100.0

    @Test
    fun `it's due every fifteen seconds while the book plays, and as it stops`() {
        val due = (1..40).mapNotNull { second -> play(1.0).let { meter.due(isPlaying = second < 40) } }
        assertEquals(listOf(Then.PLAYING, Then.PLAYING, Then.PAUSED), due.map { it.then })
        assertEquals(listOf(15_000L, 15_000L, 10_000L), due.map { it.millis })
        assertEquals(listOf(100.0 to 115.0, 115.0 to 130.0, 130.0 to 140.0), due.map { it.fromSeconds to it.toSeconds })
        assertEquals(listOf(15_000L, 30_000L, 40_000L), due.map { it.atMillis })
        // still paused: said once
        assertNull(meter.due(isPlaying = false))
    }

    @Test
    fun `it counts the time spent, not how far the book went`() {
        repeat(20) { play(2.0, speed = 2f) }
        repeat(20) { play(0.75, speed = 0.75f) }
        val heard = meter.end()
        assertEquals(Heard("account", "lib-1", "book-1", 40_000L, 100.0, 155.0, 40_000L, Then.ENDED), heard)
    }

    @Test
    fun `what's under a millisecond counts the next time`() {
        repeat(3) { play(0.0004) }
        assertEquals(1L, meter.due(isPlaying = false)?.millis)
        repeat(3) { play(0.0004) }
        assertEquals(1L, meter.end().millis)
    }

    @Test
    fun `a book that never played has nothing to record, and still ends`() {
        assertNull(meter.due(isPlaying = true))
        assertNull(meter.due(isPlaying = false))
        assertEquals(0L, meter.end().millis)
    }

    /** A second of the clock, over which the book went on by [seconds]. */
    private fun play(
        seconds: Double,
        speed: Float = 1f,
    ) {
        nowMillis += 1_000L
        meter.heard(place, place + seconds, speed, nowMillis)
        place += seconds
    }
}
