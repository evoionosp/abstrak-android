package org.evoionosp.abstrak.presentation.ui.book

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

class BookCoverDefaultsTest {
    @Test
    fun `at rest a phone's cover takes most of its width, held by the height in landscape, capped on big screens`() {
        assertEquals(411.dp * 0.68f, BookCoverDefaults.restingSize(windowWidth = 411.dp, windowHeight = 891.dp))
        assertEquals(411.dp * 0.42f, BookCoverDefaults.restingSize(windowWidth = 891.dp, windowHeight = 411.dp))
        assertEquals(320.dp, BookCoverDefaults.restingSize(windowWidth = 800.dp, windowHeight = 1280.dp))
    }

    @Test
    fun `a paused cover scales down to its resting size, never up`() {
        assertEquals(0.75f, pausedCoverScale(restingPx = 750f, coverPx = 1_000), 0.0001f)
        assertEquals(1f, pausedCoverScale(restingPx = 1_200f, coverPx = 1_000), 0f)
        assertEquals(1f, pausedCoverScale(restingPx = 750f, coverPx = 0), 0f)
    }
}
