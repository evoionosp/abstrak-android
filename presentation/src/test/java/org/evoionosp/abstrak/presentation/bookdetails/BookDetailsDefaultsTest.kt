package org.evoionosp.abstrak.presentation.bookdetails

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

class BookDetailsDefaultsTest {
    @Test
    fun `a phone's cover takes most of its width, held by the height in landscape, capped on big screens`() {
        assertEquals(411.dp * 0.68f, BookDetailsDefaults.coverSize(windowWidth = 411.dp, windowHeight = 891.dp))
        assertEquals(411.dp * 0.42f, BookDetailsDefaults.coverSize(windowWidth = 891.dp, windowHeight = 411.dp))
        assertEquals(320.dp, BookDetailsDefaults.coverSize(windowWidth = 800.dp, windowHeight = 1280.dp))
    }
}
