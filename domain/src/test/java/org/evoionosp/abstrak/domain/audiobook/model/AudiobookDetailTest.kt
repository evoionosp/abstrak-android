package org.evoionosp.abstrak.domain.audiobook.model

import org.evoionosp.abstrak.domain.testing.testAudiobook
import org.evoionosp.abstrak.domain.testing.testDetail
import org.evoionosp.abstrak.domain.testing.testTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AudiobookDetailTest {
    @Test
    fun `the length is the declared one, whatever the tracks add up to`() {
        assertEquals(600.0, detail(declaredSeconds = 600, testTrack(durationInSeconds = 300)).totalSeconds)
    }

    @Test
    fun `with no declared length, or a zero one, it's where the last track ends`() {
        val tracks =
            arrayOf(
                testTrack(index = 0, startOffsetInSeconds = 0, durationInSeconds = 300),
                testTrack(index = 1, startOffsetInSeconds = 300, durationInSeconds = 100),
            )
        assertEquals(400.0, detail(declaredSeconds = null, *tracks).totalSeconds)
        assertEquals(400.0, detail(declaredSeconds = 0, *tracks).totalSeconds)
    }

    @Test
    fun `the length is unknown with neither`() {
        assertNull(detail(declaredSeconds = null).totalSeconds)
    }

    private fun detail(
        declaredSeconds: Long?,
        vararg tracks: AudiobookTrack,
    ) = testDetail().copy(audiobook = testAudiobook().copy(durationInSeconds = declaredSeconds), tracks = tracks.toList())
}
