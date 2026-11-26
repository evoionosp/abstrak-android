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
}
