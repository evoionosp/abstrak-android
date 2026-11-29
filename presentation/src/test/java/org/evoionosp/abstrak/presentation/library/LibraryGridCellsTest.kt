package org.evoionosp.abstrak.presentation.library

import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryGridCellsTest {
    /** A window [windowWidth] wide, less the grid's 16dp padding either side, tiles 12dp apart. */
    private fun columnsIn(windowWidth: Dp) = libraryTileColumns(availableWidth = windowWidth - 32.dp, spacing = 12.dp)

    @Test
    fun `a phone in portrait keeps three tiles a row`() {
        listOf(320.dp, 360.dp, 393.dp, 411.dp, 448.dp).forEach { width ->
            assertEquals("at $width", 3, columnsIn(width))
        }
    }

    @Test
    fun `wider windows add tiles, each at least the minimum tile width`() {
        // phones in landscape, an unfolded phone, a small tablet, tablets either way
        val expected =
            mapOf(780.dp to 6, 891.dp to 7, 915.dp to 7, 673.dp to 5, 600.dp to 4, 800.dp to 6, 1280.dp to 10)
        expected.forEach { (width, columns) ->
            assertEquals("at $width", columns, columnsIn(width))
            val tileWidth = (width - 32.dp - 12.dp * (columns - 1)) / columns
            assertTrue("$tileWidth at $width", tileWidth >= LibraryGridDefaults.MinTileWidth)
        }
    }

    @Test
    fun `a window too narrow for three readable tiles shows fewer`() {
        assertEquals(2, columnsIn(250.dp))
        assertEquals(1, columnsIn(120.dp))
        assertEquals(1, libraryTileColumns(availableWidth = 0.dp, spacing = 12.dp))
    }

    @Test
    fun `the columns share the grid's width, the first taking the odd pixels`() {
        val sizes = with(LibraryGridCells) { Density(1f).calculateCrossAxisCellSizes(availableSize = 379, spacing = 12) }
        assertEquals(listOf(119, 118, 118), sizes)
        assertEquals(379, sizes.sum() + 12 * (sizes.size - 1))
    }

    @Test
    fun `the columns follow the grid's width in pixels at any density`() {
        // 859dp at 2.625x, a phone in landscape less the grid's padding
        val sizes = with(LibraryGridCells) { Density(2.625f).calculateCrossAxisCellSizes(availableSize = 2255, spacing = 32) }
        assertEquals(7, sizes.size)
        assertEquals(2255, sizes.sum() + 32 * 6)
    }
}
